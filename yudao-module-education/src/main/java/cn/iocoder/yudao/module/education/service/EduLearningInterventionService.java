package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningPlanSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningPlanStudentRespVO;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionAttemptSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.invalidParamException;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

@Service
public class EduLearningInterventionService {
    @Resource private EduManagementService managementService;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduExamMapper examMapper;
    @Resource private EduClassMapper classMapper;
    @Resource private EduExamScoreMapper scoreMapper;
    @Resource private EduExamSubjectMapper examSubjectMapper;
    @Resource private EduExamRankSnapshotMapper rankMapper;
    @Resource private EduWrongQuestionMapper wrongQuestionMapper;
    @Resource private EduWrongQuestionAttemptMapper attemptMapper;
    @Resource private EduSubjectBiasReportMapper biasMapper;
    @Resource private EduLearningPlanMapper planMapper;
    @Resource private EduLearningPlanItemMapper planItemMapper;

    public PageResult<EduExamRankSnapshotDO> getRankPage(EduPageReqVO reqVO) {
        reqVO.setSchoolId(managementService.getCurrentSchoolId());
        PageResult<EduExamRankSnapshotDO> page = rankMapper.selectPage(reqVO);
        List<EduExamRankSnapshotDO> rows = page.getList();
        if (rows.isEmpty()) return page;
        // 批量装载排名行引用的考试、学生、学科和班级，避免每行 4 次单条查询。
        Set<Long> examIds = new HashSet<>();
        Set<Long> studentIds = new HashSet<>();
        Set<Long> subjectIds = new HashSet<>();
        Set<Long> classIds = new HashSet<>();
        for (EduExamRankSnapshotDO row : rows) {
            if (row.getExamId() != null) examIds.add(row.getExamId());
            if (row.getStudentId() != null) studentIds.add(row.getStudentId());
            if (row.getSubjectId() != null && row.getSubjectId() != 0) subjectIds.add(row.getSubjectId());
            if (row.getClassId() != null && row.getClassId() != 0) classIds.add(row.getClassId());
        }
        Map<Long, EduExamDO> exams = examIds.isEmpty() ? Collections.emptyMap()
                : examMapper.selectBatchIds(examIds).stream()
                .collect(Collectors.toMap(EduExamDO::getId, item -> item));
        Map<Long, EduStudentDO> students = studentIds.isEmpty() ? Collections.emptyMap()
                : studentMapper.selectBatchIds(studentIds).stream()
                .collect(Collectors.toMap(EduStudentDO::getId, item -> item));
        Map<Long, EduSubjectDO> subjects = subjectIds.isEmpty() ? Collections.emptyMap()
                : subjectMapper.selectBatchIds(subjectIds).stream()
                .collect(Collectors.toMap(EduSubjectDO::getId, item -> item));
        Map<Long, EduClassDO> classes = classIds.isEmpty() ? Collections.emptyMap()
                : classMapper.selectBatchIds(classIds).stream()
                .collect(Collectors.toMap(EduClassDO::getId, item -> item));
        for (EduExamRankSnapshotDO row : rows) {
            EduExamDO exam = exams.get(row.getExamId());
            EduStudentDO student = students.get(row.getStudentId());
            EduSubjectDO subject = subjects.get(row.getSubjectId());
            EduClassDO clazz = classes.get(row.getClassId());
            if (exam != null) row.setExamName(exam.getName());
            if (student != null) row.setStudentName(student.getName()).setStudentNo(student.getStudentNo());
            row.setSubjectName(subject == null ? "总分" : subject.getName());
            if (clazz != null) row.setClassName(clazz.getName());
        }
        return page;
    }

    public List<EduWrongQuestionAttemptDO> getAttempts(Long wrongQuestionId) {
        validateWrongQuestion(wrongQuestionId);
        return attemptMapper.selectByWrongQuestionId(wrongQuestionId);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveAttempt(EduWrongQuestionAttemptSaveReqVO reqVO) {
        EduWrongQuestionDO wrong = validateWrongQuestion(reqVO.getWrongQuestionId());
        EduWrongQuestionAttemptDO entity = new EduWrongQuestionAttemptDO().setSchoolId(wrong.getSchoolId())
                .setWrongQuestionId(wrong.getId()).setStudentId(wrong.getStudentId()).setSourceType(2)
                .setSourceId(wrong.getSourceId()).setAnswerResult(reqVO.getAnswerResult().trim())
                .setCorrectFlag(reqVO.getCorrectFlag()).setAttemptTime(LocalDateTime.now())
                .setDurationSeconds(Optional.ofNullable(reqVO.getDurationSeconds()).orElse(0));
        attemptMapper.insert(entity);
        // 正确标记来自人工录入；一次答对不能自动设置“掌握”或完成复练。
        // 再次出错可重新提醒巩固，但不改写历史考试错题时间和次数。
        if (!Boolean.TRUE.equals(reqVO.getCorrectFlag())) {
            wrongQuestionMapper.updateById(new EduWrongQuestionDO().setId(wrong.getId()).setMasterStatus(0));
        }
        return entity.getId();
    }

    /** 学生本人复练记录；只允许读取自己的错题，不依赖后台数据范围。 */
    public List<EduWrongQuestionAttemptDO> getStudentAttempts(Long studentId, Long wrongQuestionId) {
        requireStudentWrongQuestion(studentId, wrongQuestionId);
        return attemptMapper.selectByWrongQuestionId(wrongQuestionId);
    }

    /** 学生本人提交复练结果；一次答对不会自动标记掌握。 */
    @Transactional(rollbackFor = Exception.class)
    public Long saveStudentAttempt(Long studentId, EduWrongQuestionAttemptSaveReqVO reqVO) {
        EduWrongQuestionDO wrong = requireStudentWrongQuestion(studentId, reqVO.getWrongQuestionId());
        EduWrongQuestionAttemptDO entity = new EduWrongQuestionAttemptDO().setSchoolId(wrong.getSchoolId())
                .setWrongQuestionId(wrong.getId()).setStudentId(studentId).setSourceType(2)
                .setSourceId(wrong.getSourceId()).setAnswerResult(reqVO.getAnswerResult().trim())
                .setCorrectFlag(reqVO.getCorrectFlag()).setAttemptTime(LocalDateTime.now())
                .setDurationSeconds(Optional.ofNullable(reqVO.getDurationSeconds()).orElse(0));
        attemptMapper.insert(entity);
        if (!Boolean.TRUE.equals(reqVO.getCorrectFlag())) {
            wrongQuestionMapper.updateById(new EduWrongQuestionDO().setId(wrong.getId()).setMasterStatus(0));
        }
        return entity.getId();
    }

    /** 学生本人标记复练进度；该标记仅表示自我记录，不能替代掌握度证据。 */
    @Transactional(rollbackFor = Exception.class)
    public void updateStudentWrongQuestionMasterStatus(Long studentId, Long wrongQuestionId, Integer masterStatus) {
        if (masterStatus == null || !Set.of(0, 1).contains(masterStatus)) {
            throw exception(EXAM_QUESTION_SCORE_INVALID, "复练标记不正确");
        }
        EduWrongQuestionDO wrong = requireStudentWrongQuestion(studentId, wrongQuestionId);
        wrongQuestionMapper.updateById(new EduWrongQuestionDO().setId(wrong.getId()).setMasterStatus(masterStatus));
    }

    private EduWrongQuestionDO requireStudentWrongQuestion(Long studentId, Long wrongQuestionId) {
        if (studentId == null || wrongQuestionId == null) throw exception(DATA_SCOPE_DENIED);
        EduWrongQuestionDO wrong = wrongQuestionMapper.selectById(wrongQuestionId);
        if (wrong == null || !Objects.equals(wrong.getStudentId(), studentId)
                || !Objects.equals(wrong.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(DATA_SCOPE_DENIED);
        }
        return wrong;
    }

    private EduWrongQuestionDO validateWrongQuestion(Long id) {
        EduWrongQuestionDO wrong = wrongQuestionMapper.selectById(id);
        if (wrong == null || !Objects.equals(wrong.getSchoolId(), managementService.getCurrentSchoolId())) throw exception(DATA_SCOPE_DENIED);
        EduStudentDO student = studentMapper.selectById(wrong.getStudentId());
        if (student == null) throw exception(STUDENT_NOT_EXISTS);
        dataScopeService.checkLocation(student.getCampusId(), student.getGradeId(), student.getClassId());
        return wrong;
    }

    public PageResult<EduSubjectBiasReportDO> getBiasPage(EduPageReqVO reqVO) {
        reqVO.setReportPeriodValue(reqVO.getReportPeriodValue() == null || reqVO.getReportPeriodValue().isBlank()
                ? null : parseReportMonth(reqVO.getReportPeriodValue()).toString());
        reqVO.setSchoolId(managementService.getCurrentSchoolId());
        PageResult<EduSubjectBiasReportDO> page = biasMapper.selectPage(reqVO);
        enrichBias(page.getList());
        return page;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long refreshBias(Long studentId, String period) {
        YearMonth month = parseReportMonth(period);
        EduStudentDO student = validateStudent(studentId);
        // 周期以考试开始日期为准，不以录分时间或报告生成时间归属月份。
        // 两次查询均保留租户与数据权限插件；空考试范围不能退化成全量成绩查询。
        List<EduExamDO> exams = examMapper.selectList(new LambdaQueryWrapperX<EduExamDO>()
                .eq(EduExamDO::getSchoolId, student.getSchoolId())
                .ge(EduExamDO::getStartDate, month.atDay(1))
                .lt(EduExamDO::getStartDate, month.plusMonths(1).atDay(1)));
        if (exams.isEmpty()) throw exception(LEARNING_ANALYSIS_DATA_INSUFFICIENT);
        List<EduExamScoreDO> scores = scoreMapper.selectList(new LambdaQueryWrapperX<EduExamScoreDO>()
                .eq(EduExamScoreDO::getSchoolId, student.getSchoolId()).eq(EduExamScoreDO::getStudentId, studentId)
                .in(EduExamScoreDO::getExamId, exams.stream().map(EduExamDO::getId).toList())
                .eq(EduExamScoreDO::getAbsentFlag, false));
        Map<Long, List<BigDecimal>> rates = new HashMap<>();
        for (EduExamScoreDO score : scores) {
            EduExamSubjectDO subject = examSubjectMapper.selectByExamAndSubject(score.getExamId(), score.getSubjectId());
            if (Boolean.TRUE.equals(score.getAbsentFlag()) || score.getScore() == null
                    || subject == null || subject.getFullScore() == null || subject.getFullScore().signum() <= 0
                    || score.getScore().signum() < 0 || score.getScore().compareTo(subject.getFullScore()) > 0) continue;
            rates.computeIfAbsent(score.getSubjectId(), key -> new ArrayList<>()).add(score.getScore()
                    .multiply(BigDecimal.valueOf(100)).divide(subject.getFullScore(), 2, RoundingMode.HALF_UP));
        }
        if (rates.size() < 2) throw exception(LEARNING_ANALYSIS_DATA_INSUFFICIENT);
        Map<Long, BigDecimal> averages = rates.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                item -> item.getValue().stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                        .divide(BigDecimal.valueOf(item.getValue().size()), 2, RoundingMode.HALF_UP)));
        var sorted = averages.entrySet().stream().sorted(Map.Entry.<Long, BigDecimal>comparingByValue()
                .reversed().thenComparing(Map.Entry.comparingByKey())).toList();
        BigDecimal index = sorted.get(0).getValue().subtract(sorted.get(sorted.size() - 1).getValue());
        int level = index.compareTo(BigDecimal.valueOf(30)) >= 0 ? 3 : index.compareTo(BigDecimal.valueOf(15)) >= 0 ? 2 : index.compareTo(BigDecimal.valueOf(8)) >= 0 ? 1 : 0;
        String periodValue = month.toString();
        EduSubjectBiasReportDO existing = biasMapper.selectOne(new LambdaQueryWrapperX<EduSubjectBiasReportDO>()
                .eq(EduSubjectBiasReportDO::getStudentId, studentId).eq(EduSubjectBiasReportDO::getReportPeriodType, 1)
                .eq(EduSubjectBiasReportDO::getReportPeriodValue, periodValue).last("LIMIT 1"));
        EduSubjectBiasReportDO report = new EduSubjectBiasReportDO().setId(existing == null ? null : existing.getId())
                .setSchoolId(student.getSchoolId()).setStudentId(studentId).setReportPeriodType(1).setReportPeriodValue(periodValue)
                .setDominantSubjectId(sorted.get(0).getKey()).setWeakSubjectId(sorted.get(sorted.size() - 1).getKey())
                .setBiasLevel(level).setScoreBiasIndex(index).setWrongBiasIndex(BigDecimal.ZERO)
                .setAccuracyBiasIndex(index).setReportJson(JsonUtils.toJsonString(averages)).setGeneratedTime(LocalDateTime.now());
        if (existing == null) biasMapper.insert(report); else biasMapper.updateById(report);
        return report.getId();
    }

    static YearMonth parseReportMonth(String period) {
        if (period == null || period.isBlank()) return YearMonth.now();
        String normalized = period.trim();
        if (!normalized.matches("[0-9]{4}-[0-9]{2}")) {
            throw invalidParamException("分析月份必须为 yyyy-MM 格式");
        }
        try {
            YearMonth month = YearMonth.parse(normalized);
            if (month.getYear() < 1 || month.getYear() > 9998) {
                throw invalidParamException("分析月份年份超出支持范围");
            }
            return month;
        } catch (DateTimeParseException ex) {
            throw invalidParamException("分析月份无效，请选择有效月份");
        }
    }

    public PageResult<EduLearningPlanDO> getPlanPage(EduPageReqVO reqVO) {
        reqVO.setSchoolId(managementService.getCurrentSchoolId());
        PageResult<EduLearningPlanDO> page = planMapper.selectPage(reqVO);
        enrichPlans(page.getList());
        return page;
    }

    public PageResult<EduLearningPlanStudentRespVO> getPlanStudentPage(EduPageReqVO reqVO) {
        var scope = dataScopeService.resolveCurrent();
        Long schoolId = managementService.getCurrentSchoolId();
        EduSubjectDO subject = reqVO.getSubjectId() == null ? null : subjectMapper.selectById(reqVO.getSubjectId());
        if (!scope.isContentManagementAllowed() || subject == null || !Objects.equals(schoolId, subject.getSchoolId())) {
            throw exception(DATA_SCOPE_DENIED);
        }
        boolean managedSubject = scope.getManagedSubjectIds().contains(subject.getId());
        Set<Long> classes = scope.isBroadTeachingContent() ? scope.getClassIds() : scope.getTeachingSubjectClassPairs().stream()
                .filter(pair -> subject.getId().equals(pair.subjectId())).map(pair -> pair.classId()).collect(Collectors.toSet());
        if (!scope.isAllSchool() && !managedSubject && classes.isEmpty()) throw exception(DATA_SCOPE_DENIED);
        var query = new LambdaQueryWrapperX<EduStudentDO>()
                .eq(EduStudentDO::getSchoolId, schoolId).eq(EduStudentDO::getStatus, 0)
                .in(!scope.isAllSchool() && !managedSubject, EduStudentDO::getClassId, classes)
                .and(reqVO.getKeyword() != null && !reqVO.getKeyword().isBlank(), q -> q
                        .like(EduStudentDO::getName, reqVO.getKeyword()).or().like(EduStudentDO::getStudentNo, reqVO.getKeyword()))
                .select(EduStudentDO::getId, EduStudentDO::getName, EduStudentDO::getStudentNo, EduStudentDO::getClassId, EduStudentDO::getGradeId)
                .orderByAsc(EduStudentDO::getId);
        // 仅受管学科允许越过“通用学生档案”的角色过滤，学校谓词和租户拦截器始终保留。
        PageResult<EduStudentDO> page = managedSubject
                ? DataPermissionUtils.executeIgnore(() -> studentMapper.selectPage(reqVO, query))
                : studentMapper.selectPage(reqVO, query);
        return new PageResult<>(page.getList().stream().map(s -> new EduLearningPlanStudentRespVO(
                s.getId(), s.getName(), s.getStudentNo(), s.getClassId(), s.getGradeId())).toList(), page.getTotal());
    }

    public EduLearningPlanDO getPlan(Long id) {
        EduLearningPlanDO plan = validatePlan(id);
        enrichPlans(List.of(plan));
        return plan;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long savePlan(EduLearningPlanSaveReqVO reqVO) {
        EduStudentDO student = validatePlanDraft(reqVO);
        EduLearningPlanDO entity = new EduLearningPlanDO().setId(reqVO.getId()).setSchoolId(student.getSchoolId())
                .setStudentId(student.getId()).setSourceReportId(Optional.ofNullable(reqVO.getSourceReportId()).orElse(0L))
                .setPlanTitle(reqVO.getPlanTitle().trim()).setPlanType(reqVO.getPlanType())
                .setTargetSubjectId(reqVO.getTargetSubjectId()).setTargetKnowledgeJson(reqVO.getTargetKnowledgeJson())
                .setPlanContent(reqVO.getPlanContent()).setStartDate(reqVO.getStartDate()).setEndDate(reqVO.getEndDate())
                .setCompletionStatus(Optional.ofNullable(reqVO.getCompletionStatus()).orElse(0));
        if (reqVO.getId() == null) planMapper.insert(entity); else planMapper.updateById(entity);
        planItemMapper.deleteByPlanId(entity.getId());
        int order = 0;
        for (EduLearningPlanSaveReqVO.Item item : reqVO.getItems()) {
            planItemMapper.insert(new EduLearningPlanItemDO().setSchoolId(student.getSchoolId()).setPlanId(entity.getId())
                    .setItemType(item.getItemType()).setRefId(Optional.ofNullable(item.getRefId()).orElse(0L))
                    .setItemTitle(item.getItemTitle().trim()).setExpectedCount(Optional.ofNullable(item.getExpectedCount()).orElse(1))
                    .setCompletedCount(Optional.ofNullable(item.getCompletedCount()).orElse(0))
                    .setSort(Optional.ofNullable(item.getSort()).orElse(++order)));
        }
        return entity.getId();
    }

    /** 学生自主创建/编辑学习计划；不依赖教师任教范围，但仍校验学科、学校与计划归属。 */
    @Transactional(rollbackFor = Exception.class)
    public Long saveStudentPlan(EduStudentDO student, EduLearningPlanSaveReqVO reqVO) {
        if (student == null || reqVO == null || reqVO.getTargetSubjectId() == null
                || reqVO.getPlanTitle() == null || reqVO.getPlanTitle().isBlank()
                || reqVO.getPlanType() == null || reqVO.getItems() == null) {
            throw exception(LEARNING_PLAN_INVALID);
        }
        EduSubjectDO subject = subjectMapper.selectById(reqVO.getTargetSubjectId());
        if (subject == null || !Objects.equals(subject.getSchoolId(), student.getSchoolId())
                || !Objects.equals(subject.getStatus(), 0)) {
            throw exception(DATA_SCOPE_DENIED);
        }
        if (reqVO.getId() != null) {
            EduLearningPlanDO previous = planMapper.selectById(reqVO.getId());
            if (previous == null || !Objects.equals(previous.getStudentId(), student.getId())
                    || !Objects.equals(previous.getSchoolId(), student.getSchoolId())) {
                throw exception(DATA_SCOPE_DENIED);
            }
        }
        if (reqVO.getSourceReportId() != null && reqVO.getSourceReportId() != 0) {
            EduSubjectBiasReportDO report = biasMapper.selectById(reqVO.getSourceReportId());
            if (report == null || !Objects.equals(report.getStudentId(), student.getId())
                    || !Objects.equals(report.getSchoolId(), student.getSchoolId())) {
                throw exception(DATA_SCOPE_DENIED);
            }
        }
        if (reqVO.getEndDate() != null && reqVO.getStartDate() != null
                && reqVO.getEndDate().isBefore(reqVO.getStartDate())) {
            throw exception(LEARNING_PLAN_INVALID);
        }
        for (EduLearningPlanSaveReqVO.Item item : reqVO.getItems()) {
            if (item == null || item.getItemType() == null
                    || item.getItemTitle() == null || item.getItemTitle().isBlank()) {
                throw exception(LEARNING_PLAN_INVALID);
            }
            int expected = Optional.ofNullable(item.getExpectedCount()).orElse(1);
            int completed = Optional.ofNullable(item.getCompletedCount()).orElse(0);
            if (expected < 1 || completed < 0 || completed > expected) throw exception(LEARNING_PLAN_INVALID);
        }
        EduLearningPlanDO entity = new EduLearningPlanDO().setId(reqVO.getId())
                .setSchoolId(student.getSchoolId()).setStudentId(student.getId())
                .setSourceReportId(Optional.ofNullable(reqVO.getSourceReportId()).orElse(0L))
                .setPlanTitle(reqVO.getPlanTitle().trim()).setPlanType(reqVO.getPlanType())
                .setTargetSubjectId(reqVO.getTargetSubjectId())
                .setTargetKnowledgeJson(reqVO.getTargetKnowledgeJson())
                .setPlanContent(reqVO.getPlanContent())
                .setStartDate(reqVO.getStartDate()).setEndDate(reqVO.getEndDate())
                .setCompletionStatus(Optional.ofNullable(reqVO.getCompletionStatus()).orElse(0));
        if (reqVO.getId() == null) planMapper.insert(entity); else planMapper.updateById(entity);
        planItemMapper.deleteByPlanId(entity.getId());
        int order = 0;
        for (EduLearningPlanSaveReqVO.Item item : reqVO.getItems()) {
            planItemMapper.insert(new EduLearningPlanItemDO()
                    .setSchoolId(student.getSchoolId()).setPlanId(entity.getId())
                    .setItemType(item.getItemType())
                    .setRefId(Optional.ofNullable(item.getRefId()).orElse(0L))
                    .setItemTitle(item.getItemTitle().trim())
                    .setExpectedCount(Optional.ofNullable(item.getExpectedCount()).orElse(1))
                    .setCompletedCount(Optional.ofNullable(item.getCompletedCount()).orElse(0))
                    .setSort(Optional.ofNullable(item.getSort()).orElse(++order)));
        }
        return entity.getId();
    }

    public EduLearningPlanDO getStudentPlan(EduStudentDO student, Long id) {
        EduLearningPlanDO plan = id == null ? null : planMapper.selectById(id);
        if (plan == null || student == null
                || !Objects.equals(plan.getStudentId(), student.getId())
                || !Objects.equals(plan.getSchoolId(), student.getSchoolId())) {
            throw exception(DATA_SCOPE_DENIED);
        }
        enrichPlans(List.of(plan));
        return plan;
    }
    public EduStudentDO validatePlanDraft(EduLearningPlanSaveReqVO reqVO) {
        if (reqVO == null || reqVO.getStudentId() == null || reqVO.getTargetSubjectId() == null
                || reqVO.getPlanTitle() == null || reqVO.getPlanTitle().isBlank()
                || reqVO.getPlanType() == null || reqVO.getItems() == null) throw exception(LEARNING_PLAN_INVALID);
        EduStudentDO student = validatePlanStudent(reqVO.getStudentId(), reqVO.getTargetSubjectId());
        EduSubjectDO subject = subjectMapper.selectById(reqVO.getTargetSubjectId());
        if (subject == null || !Objects.equals(subject.getSchoolId(), student.getSchoolId())
                || !dataScopeService.resolveCurrent().permitsTeachingClass(subject.getId(), student.getClassId())) {
            throw exception(DATA_SCOPE_DENIED);
        }
        if (reqVO.getId() != null) {
            EduLearningPlanDO previous = validatePlan(reqVO.getId());
            if (!Objects.equals(previous.getStudentId(), student.getId())
                    || !dataScopeService.resolveCurrent().permitsTeachingClass(previous.getTargetSubjectId(), student.getClassId())) {
                throw exception(DATA_SCOPE_DENIED);
            }
        }
        if (reqVO.getSourceReportId() != null && reqVO.getSourceReportId() != 0) {
            EduSubjectBiasReportDO report = biasMapper.selectById(reqVO.getSourceReportId());
            if (report == null || !Objects.equals(report.getStudentId(), student.getId())
                    || !Objects.equals(report.getSchoolId(), student.getSchoolId())) throw exception(DATA_SCOPE_DENIED);
        }
        if (reqVO.getEndDate() != null && reqVO.getStartDate() != null && reqVO.getEndDate().isBefore(reqVO.getStartDate())) {
            throw exception(LEARNING_PLAN_INVALID);
        }
        for (EduLearningPlanSaveReqVO.Item item : reqVO.getItems()) {
            if (item == null || item.getItemType() == null || item.getItemTitle() == null || item.getItemTitle().isBlank()) {
                throw exception(LEARNING_PLAN_INVALID);
            }
            int expected = Optional.ofNullable(item.getExpectedCount()).orElse(1);
            int completed = Optional.ofNullable(item.getCompletedCount()).orElse(0);
            if (expected < 1 || completed < 0 || completed > expected) throw exception(LEARNING_PLAN_INVALID);
        }
        return student;
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateItemProgress(Long itemId, Integer completedCount) {
        EduLearningPlanItemDO item = planItemMapper.selectById(itemId);
        if (item == null) throw exception(LEARNING_PLAN_INVALID);
        EduLearningPlanDO plan = validatePlan(item.getPlanId());
        int value = Math.max(0, Math.min(Optional.ofNullable(completedCount).orElse(0), item.getExpectedCount()));
        planItemMapper.updateById(new EduLearningPlanItemDO().setId(itemId).setCompletedCount(value));
        List<EduLearningPlanItemDO> items = planItemMapper.selectByPlanId(plan.getId());
        boolean complete = !items.isEmpty() && items.stream().allMatch(row -> row.getCompletedCount() >= row.getExpectedCount());
        planMapper.updateById(new EduLearningPlanDO().setId(plan.getId()).setCompletionStatus(complete ? 2 : 1));
    }

    /**
     * 校验学习计划任务确实属于指定学生。供学生门户/Agent 使用，不能只依赖班级数据范围。
     */
    public EduLearningPlanItemDO validateStudentPlanItem(Long itemId, Long studentId) {
        EduLearningPlanItemDO item = planItemMapper.selectById(itemId);
        if (item == null) throw exception(LEARNING_PLAN_INVALID);
        EduLearningPlanDO plan = planMapper.selectById(item.getPlanId());
        if (plan == null || !Objects.equals(plan.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(LEARNING_PLAN_NOT_EXISTS);
        }
        if (!Objects.equals(plan.getStudentId(), studentId)) throw exception(DATA_SCOPE_DENIED);
        EduStudentDO student = studentMapper.selectById(studentId);
        if (student == null || !Objects.equals(student.getSchoolId(), plan.getSchoolId())
                || !Objects.equals(student.getStatus(), 0)) {
            throw exception(STUDENT_NOT_EXISTS);
        }
        return item;
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateStudentItemProgress(Long itemId, Integer completedCount, Long studentId) {
        EduLearningPlanItemDO item = validateStudentPlanItem(itemId, studentId);
        int value = Math.max(0, Math.min(Optional.ofNullable(completedCount).orElse(0), item.getExpectedCount()));
        planItemMapper.updateById(new EduLearningPlanItemDO().setId(itemId).setCompletedCount(value));
        List<EduLearningPlanItemDO> items = planItemMapper.selectByPlanId(item.getPlanId());
        boolean complete = !items.isEmpty()
                && items.stream().allMatch(row -> row.getCompletedCount() >= row.getExpectedCount());
        planMapper.updateById(new EduLearningPlanDO().setId(item.getPlanId()).setCompletionStatus(complete ? 2 : 1));
    }

    @Transactional(rollbackFor = Exception.class)
    public void deletePlan(Long id) {
        validatePlan(id); planItemMapper.deleteByPlanId(id); planMapper.deleteById(id);
    }

    private EduStudentDO validateStudent(Long id) {
        EduStudentDO student = studentMapper.selectById(id);
        if (student == null || !Objects.equals(student.getSchoolId(), managementService.getCurrentSchoolId())) throw exception(STUDENT_NOT_EXISTS);
        dataScopeService.checkLocation(student.getCampusId(), student.getGradeId(), student.getClassId());
        return student;
    }

    private EduLearningPlanDO validatePlan(Long id) {
        EduLearningPlanDO plan = planMapper.selectById(id);
        if (plan == null || !Objects.equals(plan.getSchoolId(), managementService.getCurrentSchoolId())) throw exception(LEARNING_PLAN_NOT_EXISTS);
        validatePlanStudent(plan.getStudentId(), plan.getTargetSubjectId()); return plan;
    }

    private EduStudentDO validatePlanStudent(Long studentId, Long subjectId) {
        var scope = dataScopeService.resolveCurrent();
        EduStudentDO student = scope.getManagedSubjectIds().contains(subjectId)
                ? DataPermissionUtils.executeIgnore(() -> studentMapper.selectById(studentId))
                : studentMapper.selectById(studentId);
        if (student == null || !Objects.equals(student.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(STUDENT_NOT_EXISTS);
        }
        if (!scope.permitsTeachingClass(subjectId, student.getClassId())) throw exception(DATA_SCOPE_DENIED);
        return student;
    }

    private void enrichBias(List<EduSubjectBiasReportDO> rows) {
        for (EduSubjectBiasReportDO row : rows) {
            EduStudentDO student = studentMapper.selectById(row.getStudentId());
            EduSubjectDO strong = subjectMapper.selectById(row.getDominantSubjectId());
            EduSubjectDO weak = subjectMapper.selectById(row.getWeakSubjectId());
            if (student != null) row.setStudentName(student.getName()).setStudentNo(student.getStudentNo());
            if (strong != null) row.setDominantSubjectName(strong.getName());
            if (weak != null) row.setWeakSubjectName(weak.getName());
        }
    }

    private void enrichPlans(List<EduLearningPlanDO> rows) {
        for (EduLearningPlanDO row : rows) {
            // rows 已通过学习计划行权限；只补充该计划的学生展示名，不扩大通用档案接口范围。
            EduStudentDO student = dataScopeService.resolveCurrent().getManagedSubjectIds().contains(row.getTargetSubjectId())
                    ? DataPermissionUtils.executeIgnore(() -> studentMapper.selectById(row.getStudentId()))
                    : studentMapper.selectById(row.getStudentId());
            EduSubjectDO subject = subjectMapper.selectById(row.getTargetSubjectId());
            if (student != null && Objects.equals(student.getSchoolId(), row.getSchoolId())) row.setStudentName(student.getName()).setStudentNo(student.getStudentNo());
            if (subject != null) row.setSubjectName(subject.getName());
            row.setItems(planItemMapper.selectByPlanId(row.getId()));
        }
    }
}
