package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

@Service
public class EduAssessmentService {
    @Resource private EduGradeWriteLock gradeWriteLock;

    @Resource private EduExamMapper examMapper;
    @Resource private EduExamScoreMapper scoreMapper;
    @Resource private EduExamSubjectMapper examSubjectMapper;
    @Resource private EduExamRankSnapshotMapper rankSnapshotMapper;
    @Resource private EduExamRoomMapper roomMapper;
    @Resource private EduExamSeatMapper seatMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduManagementService managementService;
    @Resource private EduExamPaperMapper paperMapper;
    @Resource private EduExamPaperQuestionMapper paperQuestionMapper;
    @Resource private EduExamQuestionRecordMapper questionRecordMapper;
    @Resource private EduWrongQuestionMapper wrongQuestionMapper;
    @Resource private EduDailyQuizItemMapper dailyQuizItemMapper;
    @Resource private EduWrongQuestionAttemptMapper wrongQuestionAttemptMapper;
    @Resource private EduQuestionMapper questionMapper;
    @Resource private EduQuestionBankService questionBankService;
    @Resource private EduExamQuestionSnapshotService questionSnapshotService;
    @Resource private Validator validator;

    /** 给 Agent 手工选题草案使用，与正式保存共用业务校验。 */
    public List<EduQuestionDO> validateExamPaperDraft(EduExamPaperSaveReqVO reqVO) {
        return List.copyOf(preparePaper(reqVO).questions().values());
    }

    @Transactional(rollbackFor = Exception.class, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Long saveExamPaper(EduExamPaperSaveReqVO reqVO) {
        gradeWriteLock.acquireCurrentTenant();
        PaperSelection selection = preparePaper(reqVO);
        EduExamDO exam = selection.exam();
        EduExamPaperDO existing = selection.existing();
        EduExamPaperDO paper = new EduExamPaperDO().setId(existing == null ? null : existing.getId())
                .setSchoolId(exam.getSchoolId()).setExamId(exam.getId()).setExamSubjectId(selection.examSubject().getId())
                .setSubjectId(exam.getSubjectId()).setGradeId(exam.getGradeId()).setName(reqVO.getName().trim())
                .setTotalScore(selection.total()).setStatus(reqVO.getStatus()).setRemark(reqVO.getRemark())
                .setBlueprintJson(normalizeJsonObject(reqVO.getBlueprintJson(), "出卷蓝图"))
                .setPrintOptionsJson(normalizeJsonObject(reqVO.getPrintOptionsJson(), "打印设置"));
        if (existing == null) paperMapper.insert(paper); else paperMapper.updateById(paper);
        List<EduExamPaperQuestionDO> items = reqVO.getQuestions().stream().map(item -> {
            var row = new EduExamPaperQuestionDO().setSchoolId(exam.getSchoolId()).setPaperId(paper.getId())
                        .setQuestionId(item.getQuestionId()).setQuestionNo(item.getQuestionNo().trim())
                        .setSectionName(item.getSectionName()).setScore(item.getScore()).setSort(item.getSort());
            questionSnapshotService.capture(row, selection.questions().get(item.getQuestionId()), item.getContentFingerprint());
            return row;
        }).toList();
        paperQuestionMapper.deleteByPaperId(paper.getId());
        paperQuestionMapper.insertBatch(items);
        return paper.getId();
    }

    private PaperSelection preparePaper(EduExamPaperSaveReqVO reqVO) {
        EduExamDO exam = validateExam(reqVO.getExamId());
        managementService.checkExamTeachingAccess(exam);
        EduExamSubjectDO examSubject = examSubjectMapper.selectByExamAndSubject(exam.getId(), exam.getSubjectId());
        if (examSubject == null) throw exception(SUBJECT_NOT_EXISTS);

        Set<Long> questionIds = new HashSet<>();
        Set<String> questionNos = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        Map<Long, EduQuestionDO> authorizedQuestions = new LinkedHashMap<>();
        for (EduExamPaperSaveReqVO.QuestionItem item : reqVO.getQuestions()) {
            if (!questionIds.add(item.getQuestionId()) || !questionNos.add(item.getQuestionNo().trim())) {
                throw exception(EXAM_PAPER_INVALID, "题目或题号不能重复");
            }
            EduQuestionDO question = questionBankService.getQuestion(item.getQuestionId());
            if (!Objects.equals(question.getSubjectId(), exam.getSubjectId())
                    || !Objects.equals(question.getGradeId(), exam.getGradeId())) {
                throw exception(EXAM_PAPER_INVALID, "题目与考试的学科或年级不一致");
            }
            if (!Objects.equals(question.getStatus(), 0) || !Objects.equals(question.getAuditStatus(), 2)) {
                throw exception(EXAM_PAPER_INVALID, "只能选用已启用且审核通过的题目");
            }
            authorizedQuestions.put(question.getId(), question);
            total = total.add(item.getScore());
        }
        if (total.compareTo(examSubject.getFullScore()) != 0) {
            throw exception(EXAM_PAPER_INVALID,
                    "题目总分 " + total.stripTrailingZeros().toPlainString() + " 必须等于考试满分 "
                            + examSubject.getFullScore().stripTrailingZeros().toPlainString());
        }

        EduExamPaperDO existing = paperMapper.selectByExamId(exam.getId());
        if (reqVO.getId() != null && (existing == null || !Objects.equals(existing.getId(), reqVO.getId()))) {
            throw exception(EXAM_PAPER_NOT_EXISTS);
        }
        if (existing != null && questionRecordMapper.selectCountByPaperId(existing.getId()) > 0) {
            throw exception(EXAM_PAPER_HAS_RECORDS);
        }
        validatePaperBlueprint(reqVO, authorizedQuestions);
        return new PaperSelection(exam, examSubject, existing, total, authorizedQuestions);
    }

    private void validatePaperBlueprint(EduExamPaperSaveReqVO request, Map<Long, EduQuestionDO> questions) {
        if (StrUtil.isBlank(request.getBlueprintJson())) return;
        EduExamPaperBlueprintReqVO blueprint;
        try {
            blueprint = JsonUtils.getObjectMapper().readValue(request.getBlueprintJson(), EduExamPaperBlueprintReqVO.class);
        } catch (RuntimeException error) {
            throw exception(EXAM_PAPER_INVALID, "出卷蓝图格式不合法");
        }
        if (blueprint == null || !validator.validate(blueprint).isEmpty()
                || !Objects.equals(request.getExamId(), blueprint.getExamId())) {
            throw exception(EXAM_PAPER_INVALID, "出卷蓝图与考试不匹配或配置不完整，请重新生成试卷");
        }
        Map<String, EduExamPaperBlueprintReqVO.Section> sections = new LinkedHashMap<>();
        for (var section : blueprint.getSections()) {
            if (sections.putIfAbsent(section.getSectionName().trim(), section) != null) {
                throw exception(EXAM_PAPER_INVALID, "蓝图大题名称不能重复");
            }
        }
        Map<String, Integer> counts = new HashMap<>();
        for (var item : request.getQuestions()) {
            var section = sections.get(StrUtil.trim(item.getSectionName()));
            EduQuestionDO question = questions.get(item.getQuestionId());
            if (section == null || section.getScore().compareTo(item.getScore()) != 0
                    || !EduExamPaperBlueprintService.eligibleForSection(section, question)
                    || blueprint.getBankIds() != null && !blueprint.getBankIds().isEmpty()
                    && !blueprint.getBankIds().contains(question.getBankId())) {
                throw exception(EXAM_PAPER_INVALID, "第 " + item.getQuestionNo()
                        + " 题不符合蓝图的分组、分值、题型或选题范围，请重新生成试卷");
            }
            if (StrUtil.isBlank(item.getContentFingerprint())) {
                throw exception(EXAM_PAPER_INVALID, "试卷缺少题目预览记录，请重新生成并确认试卷");
            }
            counts.merge(section.getSectionName().trim(), 1, Integer::sum);
        }
        for (var entry : sections.entrySet()) {
            if (counts.getOrDefault(entry.getKey(), 0).intValue() != entry.getValue().getCount()) {
                throw exception(EXAM_PAPER_INVALID, "「" + entry.getKey() + "」题数不符合蓝图，请重新生成试卷");
            }
        }
    }

    private record PaperSelection(EduExamDO exam, EduExamSubjectDO examSubject, EduExamPaperDO existing,
                                  BigDecimal total, Map<Long, EduQuestionDO> questions) { }

    public EduExamPaperDO getExamPaper(Long examId) {
        EduExamDO exam = validateExam(examId);
        managementService.checkExamTeachingAccess(exam);
        EduExamPaperDO paper = paperMapper.selectByExamId(examId);
        if (paper == null) return null;
        validatePaperContext(exam, paper);
        paper.setQuestions(paperQuestionMapper.selectListByPaperId(paper.getId()));
        for (EduExamPaperQuestionDO item : paper.getQuestions()) {
            questionSnapshotService.hydrate(item, paper);
            if (EduExamQuestionSnapshotService.LEGACY.equals(item.getSnapshotStatus())) {
                // 仅给教职工当前题库参考；明确未证实历史原文，不补写快照。
                EduQuestionDO question = questionMapper.selectById(item.getQuestionId());
                if (question != null) item.setQuestionType(question.getQuestionType()).setStem(question.getStem())
                        .setAnswer(question.getAnswer()).setAnalysis(question.getAnalysis()).setOptionsJson(question.getOptionsJson());
            }
        }
        return paper;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteExamPaper(Long id) {
        gradeWriteLock.acquireCurrentTenant();
        EduExamPaperDO paper = paperMapper.selectById(id);
        if (paper == null || !Objects.equals(paper.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(EXAM_PAPER_NOT_EXISTS);
        }
        EduExamDO exam = validateExam(paper.getExamId());
        managementService.checkExamTeachingAccess(exam);
        if (questionRecordMapper.selectCountByPaperId(id) > 0) throw exception(EXAM_PAPER_HAS_RECORDS);
        paperQuestionMapper.deleteByPaperId(id);
        paperMapper.deleteById(id);
    }

    public List<EduExamQuestionRecordDO> getQuestionRecords(Long examId, Long studentId) {
        EduExamDO exam = validateExam(examId);
        managementService.checkExamTeachingAccess(exam);
        if (studentId != null) validateExamStudent(exam, studentId);
        return questionRecordMapper.selectList(examId, studentId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void saveQuestionRecords(EduExamQuestionRecordBatchSaveReqVO reqVO) {
        gradeWriteLock.acquireCurrentTenant();
        EduExamDO exam = validateExam(reqVO.getExamId());
        managementService.checkExamTeachingAccess(exam);
        EduExamPaperDO paper = paperMapper.selectByExamId(exam.getId());
        if (paper == null) throw exception(EXAM_PAPER_NOT_EXISTS);
        validatePaperContext(exam, paper);
        Map<Long, EduExamPaperQuestionDO> paperQuestions = paperQuestionMapper.selectListByPaperId(paper.getId())
                .stream().collect(java.util.stream.Collectors.toMap(EduExamPaperQuestionDO::getId, item -> item));
        // 新试卷完全使用快照；损坏快照拒绝批改，不静默使用当前题库。
        for (var item : paperQuestions.values()) questionSnapshotService.requireNotCorrupt(item, paper);
        Set<Long> studentIds = new HashSet<>();
        for (EduExamQuestionRecordBatchSaveReqVO.StudentItem studentItem : reqVO.getStudents()) {
            if (!studentIds.add(studentItem.getStudentId())) throw exception(EXAM_QUESTION_SCORE_INVALID, "学生不能重复");
            EduStudentDO student = validateExamStudent(exam, studentItem.getStudentId());
            Set<Long> scoreItems = new HashSet<>();
            for (EduExamQuestionRecordBatchSaveReqVO.ScoreItem scoreItem : studentItem.getScores()) {
                EduExamPaperQuestionDO paperQuestion = paperQuestions.get(scoreItem.getPaperQuestionId());
                if (paperQuestion == null || !scoreItems.add(scoreItem.getPaperQuestionId())) {
                    throw exception(EXAM_QUESTION_SCORE_INVALID, "试卷题目不存在或重复");
                }
                if (scoreItem.getScore() == null || scoreItem.getScore().signum() < 0
                        || scoreItem.getScore().compareTo(paperQuestion.getScore()) > 0) {
                    throw exception(EXAM_QUESTION_SCORE_INVALID,
                            "题号 " + paperQuestion.getQuestionNo() + " 的得分必须在 0 至 " + paperQuestion.getScore() + " 之间");
                }
                boolean correct = scoreItem.getScore().compareTo(paperQuestion.getScore()) >= 0;
                EduExamQuestionRecordDO existing = questionRecordMapper.selectUnique(
                        exam.getId(), student.getId(), paperQuestion.getId());
                checkReviewedVersion(existing, scoreItem.getExpectedRecordId(), scoreItem.getExpectedRecordRevision());
                long oldRevision = existing == null || existing.getRecordRevision() == null ? 0 : existing.getRecordRevision();
                EduExamQuestionRecordDO record = new EduExamQuestionRecordDO()
                        .setRecordRevision(existing == null ? 0L : Math.addExact(oldRevision, 1))
                        .setId(existing == null ? null : existing.getId()).setSchoolId(exam.getSchoolId())
                        .setExamId(exam.getId()).setExamSubjectId(paper.getExamSubjectId()).setStudentId(student.getId())
                        .setGradeId(student.getGradeId()).setClassId(student.getClassId()).setSubjectId(exam.getSubjectId())
                        .setQuestionId(paperQuestion.getQuestionId()).setPaperQuestionId(paperQuestion.getId())
                        .setQuestionNo(paperQuestion.getQuestionNo())
                        .setStudentAnswer(scoreItem.getStudentAnswer()).setScore(scoreItem.getScore())
                        .setFullScore(paperQuestion.getScore()).setIsCorrect(correct).setAnswerTime(LocalDateTime.now())
                        .setCorrectAnswer(EduExamQuestionSnapshotService.CAPTURED.equals(paperQuestion.getSnapshotStatus())
                                ? paperQuestion.getAnswer() : existing == null ? null : existing.getCorrectAnswer())
                        .setDurationSeconds(0).setSyncWrongQuestionFlag(true)
                        .setReviewStatus(1).setReviewUserId(SecurityFrameworkUtils.getLoginUserId())
                        .setReviewTime(LocalDateTime.now()).setRemark(scoreItem.getRemark());
                if (existing == null) {
                    try {
                        // Database unique key also protects concurrent first submissions.
                        questionRecordMapper.insert(record);
                    } catch (org.springframework.dao.DuplicateKeyException conflict) {
                        throw reviewedVersionConflict();
                    }
                } else if (questionRecordMapper.updateReviewedVersion(record, oldRevision) != 1) {
                    throw reviewedVersionConflict();
                }
                syncWrongQuestion(exam, student, record, existing);
            }
            syncAggregateScore(exam, paper, student, paperQuestions);
        }
        recalculateRank(exam.getId(), exam.getSubjectId());
    }

    private String normalizeJsonObject(String value, String label) {
        if (StrUtil.isBlank(value)) return null;
        if (!JsonUtils.isJsonObject(value)) throw exception(EXAM_PAPER_INVALID, label + "格式不合法");
        return value;
    }

    private void validatePaperContext(EduExamDO exam, EduExamPaperDO paper) {
        if (!Objects.equals(paper.getExamId(), exam.getId()) || !Objects.equals(paper.getSchoolId(), exam.getSchoolId()) || !Objects.equals(paper.getSubjectId(), exam.getSubjectId())
                || !Objects.equals(paper.getGradeId(), exam.getGradeId())) {
            throw exception(EXAM_PAPER_INVALID, "试卷与考试的学校、科目或年级不一致，请核对考试后重新配卷");
        }
    }

    private EduStudentDO validateExamStudent(EduExamDO exam, Long studentId) {
        EduStudentDO student = studentMapper.selectById(studentId);
        if (!isStudentInExamScope(exam, student)) {
            throw exception(SCORE_STUDENT_SCOPE_INVALID);
        }
        if (!isStudentPermittedForExam(dataScopeService.resolveCurrent(), exam, student)) {
            throw exception(DATA_SCOPE_DENIED);
        }
        return student;
    }

    static void checkReviewedVersion(EduExamQuestionRecordDO current, Long expectedId, Long expectedRevision) {
        if (expectedId == null && expectedRevision == null) return; // existing Excel/API clients
        long currentId = current == null ? 0 : current.getId();
        long currentRevision = current == null || current.getRecordRevision() == null ? 0 : current.getRecordRevision();
        if (expectedId == null || expectedRevision == null || expectedId != currentId || expectedRevision != currentRevision) {
            throw reviewedVersionConflict();
        }
    }

    private static cn.iocoder.yudao.framework.common.exception.ServiceException reviewedVersionConflict() {
        return new cn.iocoder.yudao.framework.common.exception.ServiceException(409,
                "该学生该题成绩已被其他任务修改，请重新读取成绩并再次核对确认；本次未覆盖原成绩");
    }

    /** 考试未指定年级或班级时表示覆盖下级全部范围，不能拿 null 与学生档案做精确比较。 */
    static boolean isStudentInExamScope(EduExamDO exam, EduStudentDO student) {
        return student != null
                && Objects.equals(student.getSchoolId(), exam.getSchoolId())
                && (exam.getCampusId() == null || Objects.equals(student.getCampusId(), exam.getCampusId()))
                && (exam.getGradeId() == null || Objects.equals(student.getGradeId(), exam.getGradeId()))
                && (exam.getClassId() == null || Objects.equals(student.getClassId(), exam.getClassId()));
    }

    /** 成绩权限必须同时匹配考试科目和班级，不能复用“教师所有任教班级”的普通学生范围。 */
    static boolean isStudentPermittedForExam(EduDataScope scope, EduExamDO exam, EduStudentDO student) {
        return cn.iocoder.yudao.module.education.framework.datapermission.EduExamAccessPolicy.permitsStudent(scope, exam, student);
    }

    private void syncAggregateScore(EduExamDO exam, EduExamPaperDO paper, EduStudentDO student,
            Map<Long, EduExamPaperQuestionDO> paperQuestions) {
        List<EduExamQuestionRecordDO> records = questionRecordMapper.selectListForUpdate(exam.getId(), student.getId());
        BigDecimal objective = BigDecimal.ZERO;
        BigDecimal subjective = BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;
        boolean classified = true;
        for (EduExamQuestionRecordDO record : records) {
            EduExamPaperQuestionDO paperQuestion = paperQuestions.get(record.getPaperQuestionId());
            if (paperQuestion == null) continue;
            total = total.add(record.getScore());
            Integer type = EduExamQuestionSnapshotService.CAPTURED.equals(paperQuestion.getSnapshotStatus()) ? paperQuestion.getQuestionType() : null;
            if (type == null) { classified = false; continue; }
            if (type != null && Set.of(1, 2, 3).contains(type)) {
                objective = objective.add(record.getScore());
            } else {
                subjective = subjective.add(record.getScore());
            }
        }
        EduExamScoreSaveReqVO save = new EduExamScoreSaveReqVO();
        save.setExamId(exam.getId()); save.setSubjectId(exam.getSubjectId()); save.setStudentId(student.getId());
        save.setScore(total); save.setFullScore(paper.getTotalScore()); save.setScoreStatus(0);
        EduExamScoreDO aggregate = buildScore(save, false);
        EduExamScoreDO existing = scoreMapper.selectByUnique(exam.getId(), exam.getSubjectId(), student.getId());
        // 历史未留题型时只更新确定性的总分，不按题库新题型重写历史分类。
        aggregate.setObjectiveScore(classified ? objective : existing == null ? BigDecimal.ZERO : existing.getObjectiveScore());
        aggregate.setSubjectiveScore(classified ? subjective : existing == null ? BigDecimal.ZERO : existing.getSubjectiveScore());
        persistScore(aggregate, existing);
    }

    private void syncWrongQuestion(EduExamDO exam, EduStudentDO student, EduExamQuestionRecordDO record,
            EduExamQuestionRecordDO previous) {
        Long tenantId = cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.getTenantId();
        if (tenantId == null || !Objects.equals(tenantId, exam.getTenantId())
                || !isStudentPermittedForExam(dataScopeService.resolveCurrent(), exam, student)
                || !Objects.equals(record.getSchoolId(), exam.getSchoolId())
                || !Objects.equals(record.getExamId(), exam.getId())
                || !Objects.equals(record.getStudentId(), student.getId())
                || !Objects.equals(record.getSubjectId(), exam.getSubjectId()) || record.getQuestionId() == null) {
            throw exception(DATA_SCOPE_DENIED);
        }
        // Lifetime counters are not a staff read projection. Maintain them only inside
        // this already-authorized grading transaction, retaining tenant and exact keys.
        EduWrongQuestionDO wrong = DataPermissionUtils.executeIgnore(() -> wrongQuestionMapper.selectAggregateForUpdate(
                tenantId, exam.getSchoolId(), student.getId(), record.getQuestionId(), exam.getSubjectId()));
        if (wrong != null && (!Objects.equals(wrong.getTenantId(), tenantId)
                || !Objects.equals(wrong.getSchoolId(), exam.getSchoolId())
                || !Objects.equals(wrong.getStudentId(), student.getId())
                || !Objects.equals(wrong.getQuestionId(), record.getQuestionId())
                || !Objects.equals(wrong.getSubjectId(), exam.getSubjectId()))) throw exception(DATA_SCOPE_DENIED);
        if (Boolean.TRUE.equals(record.getIsCorrect())) {
            // 改分或一次答对只更新本次成绩，不能替代复练进度/知识掌握证据。
            if (wrong != null) updateWrongAggregate(tenantId, exam, student, record, wrong, null, null, null);
            return;
        }
        if (wrong == null) {
            wrongQuestionMapper.insert(new EduWrongQuestionDO().setSchoolId(exam.getSchoolId())
                    .setStudentId(student.getId()).setQuestionId(record.getQuestionId()).setSubjectId(exam.getSubjectId())
                    .setGradeId(student.getGradeId()).setClassId(student.getClassId()).setSourceType(1).setSourceId(exam.getId())
                    .setWrongCount(1).setLastWrongTime(LocalDateTime.now()).setMasterStatus(0));
            return;
        }
        if (wrong.getWrongCount() == null || wrong.getWrongCount() < 0) throw exception(DATA_SCOPE_DENIED);
        int increment = previous == null || Boolean.TRUE.equals(previous.getIsCorrect()) ? 1 : 0;
        updateWrongAggregate(tenantId, exam, student, record, wrong, Math.addExact(wrong.getWrongCount(), increment),
                increment > 0 ? LocalDateTime.now() : wrong.getLastWrongTime(), 0);
    }

    private void updateWrongAggregate(Long tenantId, EduExamDO exam, EduStudentDO student,
            EduExamQuestionRecordDO record, EduWrongQuestionDO wrong, Integer count, LocalDateTime time, Integer progress) {
        var update = new EduWrongQuestionDO().setId(wrong.getId()).setSchoolId(exam.getSchoolId())
                .setStudentId(student.getId()).setQuestionId(record.getQuestionId()).setSubjectId(exam.getSubjectId())
                .setGradeId(student.getGradeId()).setClassId(student.getClassId())
                .setWrongCount(count).setLastWrongTime(time).setMasterStatus(progress);
        if (DataPermissionUtils.executeIgnore(() -> wrongQuestionMapper.updateAggregate(tenantId, update)) != 1) {
            throw reviewedVersionConflict();
        }
    }

    public PageResult<EduGradingProgressRespVO> getGradingProgressPage(EduPageReqVO reqVO) {
        PageResult<EduExamDO> examPage = managementService.getExamPage(reqVO);
        List<EduGradingProgressRespVO> result = examPage.getList().stream()
                .map(this::buildGradingProgress).toList();
        return new PageResult<>(result, examPage.getTotal());
    }

    public List<EduGradingStudentRespVO> getGradingStudents(Long examId) {
        EduExamDO exam = validateExam(examId);
        managementService.checkExamTeachingAccess(exam);
        EduExamPaperDO paper = paperMapper.selectByExamId(examId);
        int questionCount = paper == null ? 0 : paperQuestionMapper.selectListByPaperId(paper.getId()).size();
        List<EduExamQuestionRecordDO> records = questionRecordMapper.selectList(examId, null);
        Map<Long, List<EduExamQuestionRecordDO>> recordsByStudent = records.stream()
                .collect(java.util.stream.Collectors.groupingBy(EduExamQuestionRecordDO::getStudentId));
        Map<Long, EduExamScoreDO> scores = scoreMapper.selectList(examId, exam.getSubjectId()).stream()
                .collect(java.util.stream.Collectors.toMap(EduExamScoreDO::getStudentId, item -> item, (a, b) -> a));
        return getExamStudents(exam).stream().map(student -> {
            List<EduExamQuestionRecordDO> studentRecords = recordsByStudent.getOrDefault(student.getId(), List.of());
            EduExamScoreDO score = scores.get(student.getId());
            EduGradingStudentRespVO item = new EduGradingStudentRespVO();
            item.setStudentId(student.getId()); item.setStudentNo(student.getStudentNo()); item.setStudentName(student.getName());
            item.setQuestionCount(questionCount); item.setGradedQuestionCount(studentRecords.size());
            item.setScore(score == null ? null : score.getScore());
            item.setFullScore(paper == null ? null : paper.getTotalScore());
            item.setProgressRate(percent(studentRecords.size(), questionCount));
            item.setCompleted(questionCount > 0 && studentRecords.size() >= questionCount);
            return item;
        }).toList();
    }

    /** 多次读取在同一快照内，避免并发录分导致工作台展示虚假的合计差异。 */
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public EduExamWorkspaceRespVO getExamWorkspace(Long examId) {
        EduExamDO exam = validateExam(examId);
        managementService.checkExamTeachingAccess(exam);
        List<EduStudentDO> students = getExamStudents(exam);
        EduExamPaperDO paper = paperMapper.selectByExamId(examId);
        List<EduExamPaperQuestionDO> questions = paper == null ? List.of()
                : paperQuestionMapper.selectListByPaperId(paper.getId());
        if (paper != null) {
            validatePaperContext(exam, paper);
            questions.forEach(question -> questionSnapshotService.hydrate(question, paper));
        }
        EduExamSubjectDO subject = examSubjectMapper.selectByExamAndSubject(examId, exam.getSubjectId());
        return EduExamWorkspaceCalculator.calculate(examId, paper == null ? null : paper.getName(),
                subject == null ? null : subject.getFullScore(), students, questions,
                scoreMapper.selectList(examId, exam.getSubjectId()), questionRecordMapper.selectList(examId, null));
    }

    public PageResult<EduWrongQuestionDO> getWrongQuestionPage(EduPageReqVO reqVO) {
        reqVO.setSchoolId(managementService.getCurrentSchoolId());
        PageResult<EduWrongQuestionDO> page = wrongQuestionMapper.selectPage(reqVO);
        enrichWrongQuestions(page.getList());
        return page;
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateWrongQuestionMasterStatus(Long id, Integer masterStatus) {
        if (masterStatus == null || !Set.of(0, 1).contains(masterStatus)) throw exception(EXAM_QUESTION_SCORE_INVALID, "复练标记不正确");
        EduWrongQuestionDO wrong = wrongQuestionMapper.selectById(id);
        if (wrong == null || !Objects.equals(wrong.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(DATA_SCOPE_DENIED);
        }
        EduStudentDO student = studentMapper.selectById(wrong.getStudentId());
        if (student == null) throw exception(DATA_SCOPE_DENIED);
        dataScopeService.checkLocation(student.getCampusId(), wrong.getGradeId(), wrong.getClassId());
        wrongQuestionMapper.updateById(new EduWrongQuestionDO().setId(id).setMasterStatus(masterStatus));
    }

    private EduGradingProgressRespVO buildGradingProgress(EduExamDO exam) {
        EduExamPaperDO paper = paperMapper.selectByExamId(exam.getId());
        int questionCount = paper == null ? 0 : paperQuestionMapper.selectListByPaperId(paper.getId()).size();
        int studentCount = getExamStudents(exam).size();
        List<EduExamQuestionRecordDO> records = questionRecordMapper.selectList(exam.getId(), null);
        int target = questionCount * studentCount;
        long completed = questionCount == 0 ? 0 : records.stream()
                .collect(java.util.stream.Collectors.groupingBy(EduExamQuestionRecordDO::getStudentId,
                        java.util.stream.Collectors.counting())).values().stream()
                .filter(count -> count >= questionCount).count();
        EduGradingProgressRespVO item = new EduGradingProgressRespVO();
        item.setExamId(exam.getId()); item.setExamName(exam.getName()); item.setSubjectName(exam.getSubjectName());
        item.setGradeName(exam.getGradeName()); item.setClassName(exam.getClassName());
        item.setPaperId(paper == null ? null : paper.getId()); item.setPaperName(paper == null ? null : paper.getName());
        item.setQuestionCount(questionCount); item.setStudentCount(studentCount); item.setGradedStudentCount((int) completed);
        item.setGradedQuestionCount(records.size()); item.setTargetQuestionCount(target);
        item.setProgressRate(percent(records.size(), target));
        item.setGradingStatus(paper == null ? 0 : records.isEmpty() ? 1 : records.size() >= target && target > 0 ? 3 : 2);
        return item;
    }

    private List<EduStudentDO> getExamStudents(EduExamDO exam) {
        EduPageReqVO query = new EduPageReqVO();
        query.setSchoolId(exam.getSchoolId()); query.setCampusId(exam.getCampusId());
        query.setGradeId(exam.getGradeId()); query.setClassId(exam.getClassId()); query.setStatus(0);
        EduDataScope scope = dataScopeService.resolveCurrent();
        return studentMapper.selectList(query).stream()
                .filter(student -> isStudentPermittedForExam(scope, exam, student)).toList();
    }

    private BigDecimal percent(long value, long total) {
        if (total <= 0) return BigDecimal.ZERO;
        return BigDecimal.valueOf(value).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, java.math.RoundingMode.HALF_UP);
    }

    private void enrichWrongQuestions(List<EduWrongQuestionDO> list) {
        if (list.isEmpty()) return;
        Map<Long, EduWrongQuestionEvidenceRespVO> evidence = wrongQuestionAttemptMapper
                .selectReviewEvidence(managementService.getCurrentSchoolId(), list.stream().map(EduWrongQuestionDO::getId).toList())
                .stream().collect(java.util.stream.Collectors.toMap(EduWrongQuestionEvidenceRespVO::getWrongQuestionId, item -> item));
        Map<Long, EduStudentDO> students = studentMapper.selectBatchIds(list.stream().map(EduWrongQuestionDO::getStudentId)
                .filter(Objects::nonNull).distinct().toList()).stream()
                .collect(java.util.stream.Collectors.toMap(EduStudentDO::getId, item -> item));
        Map<Long, EduSubjectDO> subjects = subjectMapper.selectBatchIds(list.stream().map(EduWrongQuestionDO::getSubjectId)
                .filter(Objects::nonNull).distinct().toList()).stream()
                .collect(java.util.stream.Collectors.toMap(EduSubjectDO::getId, item -> item));
        list.forEach(item -> {
            item.setReviewEvidence(evidence.getOrDefault(item.getId(), new EduWrongQuestionEvidenceRespVO()));
            EduStudentDO student = students.get(item.getStudentId());
            EduSubjectDO subject = subjects.get(item.getSubjectId());
            if (student != null) item.setStudentNo(student.getStudentNo()).setStudentName(student.getName());
            item.setQuestionStem(null).setQuestionType(null).setSnapshotStatus(EduExamQuestionSnapshotService.LEGACY);
            var record = questionRecordMapper.selectLatestWrongByStudentAndQuestion(item.getStudentId(), item.getQuestionId());
            if (record != null && Objects.equals(record.getSchoolId(), item.getSchoolId())
                    && Objects.equals(record.getStudentId(), item.getStudentId())
                    && Objects.equals(record.getQuestionId(), item.getQuestionId())) {
                var paperQuestion = paperQuestionMapper.selectById(record.getPaperQuestionId());
                // r 已执行 SCORE 行权限（学生本人/已绑定子女/任教科目班级）。
                // 仅沿这条已授权记录读取精确父卷；不授予学生 CONTENT 或通用试卷查询权限。
                // 租户拦截仍保留，显式核对学校、考试、科目，响应只投影题干/题型/来源编号。
                var paper = paperQuestion == null ? null : cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils.executeIgnore(
                        () -> paperMapper.selectOne(new cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX<EduExamPaperDO>()
                                .eq(EduExamPaperDO::getId, paperQuestion.getPaperId())
                                .eq(EduExamPaperDO::getSchoolId, record.getSchoolId())
                                .eq(EduExamPaperDO::getExamId, record.getExamId())
                                .eq(EduExamPaperDO::getSubjectId, record.getSubjectId())));
                if (paperQuestion != null && paper != null && Objects.equals(paper.getExamId(), record.getExamId())
                        && Objects.equals(paperQuestion.getQuestionId(), item.getQuestionId())
                        && Objects.equals(paperQuestion.getSchoolId(), item.getSchoolId()) && Objects.equals(paper.getSchoolId(), item.getSchoolId())) {
                    questionSnapshotService.hydrate(paperQuestion, paper);
                    item.setSnapshotStatus(paperQuestion.getSnapshotStatus()).setSourcePaperQuestionId(paperQuestion.getId());
                    if (EduExamQuestionSnapshotService.CAPTURED.equals(paperQuestion.getSnapshotStatus())) {
                        item.setQuestionStem(paperQuestion.getStem()).setQuestionType(paperQuestion.getQuestionType());
                    }
                }
            }
            // 每日一练来源没有考试记录，用作答当时保存的题目快照回显，避免错题本出现空记录。
            if (item.getQuestionStem() == null && Objects.equals(item.getSourceType(), 3)) {
                var quizItem = dailyQuizItemMapper.selectLatestWrongByStudentAndQuestion(
                        item.getSchoolId(), item.getStudentId(), item.getQuestionId());
                if (quizItem != null
                        && Objects.equals(quizItem.getSchoolId(), item.getSchoolId())
                        && Objects.equals(quizItem.getStudentId(), item.getStudentId())
                        && Objects.equals(quizItem.getQuestionId(), item.getQuestionId())
                        && quizItem.getStem() != null && !quizItem.getStem().isBlank()) {
                    item.setQuestionStem(quizItem.getStem())
                            .setQuestionType(quizItem.getQuestionType())
                            .setSnapshotStatus(EduExamQuestionSnapshotService.CAPTURED);
                }
            }
            if (subject != null) item.setSubjectName(subject.getName());
        });
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveScore(EduExamScoreSaveReqVO reqVO) {
        gradeWriteLock.acquireCurrentTenant();
        EduExamScoreDO entity = buildScore(reqVO);
        EduExamScoreDO existing = scoreMapper.selectByUnique(reqVO.getExamId(), reqVO.getSubjectId(), reqVO.getStudentId());
        if (reqVO.getId() != null && (existing == null || !Objects.equals(existing.getId(), reqVO.getId()))) {
            throw exception(SCORE_NOT_EXISTS);
        }
        persistScore(entity, existing);
        recalculateRank(reqVO.getExamId(), reqVO.getSubjectId());
        return entity.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void saveScoreBatch(EduExamScoreBatchSaveReqVO reqVO) {
        gradeWriteLock.acquireCurrentTenant();
        validateScoreBatchDraft(reqVO);
        EduExamDO exam = validateExam(reqVO.getExamId());
        for (EduExamScoreBatchSaveReqVO.ScoreItem item : reqVO.getScores()) {
            EduExamScoreSaveReqVO save = new EduExamScoreSaveReqVO();
            save.setExamId(exam.getId());
            save.setSubjectId(exam.getSubjectId());
            save.setStudentId(item.getStudentId());
            save.setScore(item.getScore());
            save.setFullScore(item.getFullScore());
            save.setScoreStatus(item.getScoreStatus());
            save.setRemark(item.getRemark());
            EduExamScoreDO entity = buildScore(save);
            EduExamScoreDO existing = scoreMapper.selectByUnique(exam.getId(), exam.getSubjectId(), item.getStudentId());
            persistScore(entity, existing);
        }
        recalculateRank(exam.getId(), exam.getSubjectId());
    }

    /** 校验 Agent 成绩录入草案，不写成绩、不修改满分、不触发排名计算。 */
    public List<EduExamScoreDO> validateScoreBatchDraft(EduExamScoreBatchSaveReqVO reqVO) {
        EduExamDO exam = validateExam(reqVO.getExamId());
        managementService.checkExamTeachingAccess(exam);
        Set<Long> students = new HashSet<>();
        List<EduExamScoreDO> previews = new ArrayList<>();
        for (EduExamScoreBatchSaveReqVO.ScoreItem item : reqVO.getScores()) {
            if (!students.add(item.getStudentId())) throw exception(RELATION_DUPLICATE);
            EduExamScoreSaveReqVO save = new EduExamScoreSaveReqVO();
            save.setExamId(exam.getId());
            save.setSubjectId(exam.getSubjectId());
            save.setStudentId(item.getStudentId());
            save.setScore(item.getScore());
            save.setFullScore(item.getFullScore());
            save.setScoreStatus(item.getScoreStatus());
            save.setRemark(item.getRemark());
            previews.add(buildScore(save, false));
        }
        return previews;
    }

    public PageResult<EduExamScoreDO> getScorePage(EduPageReqVO reqVO) {
        EduExamDO exam = reqVO.getExamId() == null ? null : validateExam(reqVO.getExamId());
        reqVO.setSchoolId(exam == null ? managementService.getCurrentSchoolId() : exam.getSchoolId());
        PageResult<EduExamScoreDO> page = scoreMapper.selectPage(reqVO);
        enrichScores(page.getList());
        return page;
    }

    /** 学生/家长入口必须先解析本人或监护关系，且只返回已发布考试成绩。 */
    public PageResult<EduExamScoreDO> getPublishedStudentScorePage(EduPageReqVO reqVO) {
        if (reqVO.getStudentId() == null) throw exception(DATA_SCOPE_DENIED);
        reqVO.setSchoolId(managementService.getCurrentSchoolId());
        EduStudentDO student = studentMapper.selectById(reqVO.getStudentId());
        if (student == null || !Objects.equals(student.getSchoolId(), reqVO.getSchoolId())) {
            throw exception(DATA_SCOPE_DENIED);
        }
        // 不调用后台 validateExam：普通学生没有后台考试目录权限。
        // 按已授权历史成绩的引用ID筛选发布状态，不能按当前学籍班级/年级过滤：
        // 学生升学或调班后仍有权查看本人历史成绩。租户与SCORE权限始终生效。
        Set<Long> referencedExamIds = scoreMapper.selectListByStudentId(student.getId()).stream()
                .filter(row -> Objects.equals(row.getSchoolId(), student.getSchoolId()))
                .map(EduExamScoreDO::getExamId).filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        if (referencedExamIds.isEmpty()) return new PageResult<>(List.of(), 0L);
        List<Long> examIds = DataPermissionUtils.executeIgnore(() -> examMapper.selectList(
                new cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX<EduExamDO>()
                        .select(EduExamDO::getId)
                        .eq(EduExamDO::getSchoolId, student.getSchoolId())
                        .in(EduExamDO::getId, referencedExamIds)
                        .eq(EduExamDO::getStatus, 1)
                        .eq(reqVO.getExamId() != null, EduExamDO::getId, reqVO.getExamId())))
                .stream().map(EduExamDO::getId).toList();
        if (examIds.isEmpty()) return new PageResult<>(List.of(), 0L);
        PageResult<EduExamScoreDO> page = scoreMapper.selectPublishedStudentPage(reqVO, examIds);
        enrichScores(page.getList());
        return page;
    }

    public List<EduStudentDO> getScoreEntryStudents(Long examId) {
        EduExamDO exam = validateExam(examId);
        managementService.checkExamTeachingAccess(exam);
        EduPageReqVO query = new EduPageReqVO();
        query.setCampusId(exam.getCampusId());
        query.setAcademicYearId(exam.getAcademicYearId());
        query.setGradeId(exam.getGradeId());
        query.setClassId(exam.getClassId());
        query.setStatus(0);
        query.setSchoolId(exam.getSchoolId());
        EduDataScope scope = dataScopeService.resolveCurrent();
        return studentMapper.selectList(query).stream()
                .filter(student -> isStudentPermittedForExam(scope, exam, student)).toList();
    }

    public EduExamScoreDO getScore(Long id) {
        EduExamScoreDO score = scoreMapper.selectById(id);
        if (score == null || !Objects.equals(score.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(SCORE_NOT_EXISTS);
        }
        enrichScores(Collections.singletonList(score));
        return score;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteScore(Long id) {
        gradeWriteLock.acquireCurrentTenant();
        EduExamScoreDO score = scoreMapper.selectById(id);
        if (score == null || !Objects.equals(score.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(SCORE_NOT_EXISTS);
        }
        dataScopeService.checkLocation(score.getCampusId(), score.getGradeId(), score.getClassId());
        scoreMapper.deleteById(id);
        recalculateRank(score.getExamId(), score.getSubjectId());
    }

    @Transactional(rollbackFor = Exception.class)
    public EduExamScoreImportRespVO importScores(Long examId, List<EduExamScoreImportExcelVO> rows) {
        gradeWriteLock.acquireCurrentTenant();
        EduExamDO exam = validateExam(examId);
        managementService.checkExamTeachingAccess(exam);
        EduExamScoreImportRespVO result = new EduExamScoreImportRespVO();
        Set<Long> affectedSubjects = new HashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            EduExamScoreImportExcelVO row = rows.get(i);
            try {
                if (StrUtil.isBlank(row.getStudentNo())) {
                    throw exception(SCORE_IMPORT_ROW_INVALID, i + 2, "学号为空");
                }
                EduStudentDO student = studentMapper.selectByStudentNo(row.getStudentNo().trim());
                if (student == null) throw exception(SCORE_IMPORT_ROW_INVALID, i + 2, "学号不存在");
                EduSubjectDO subject = StrUtil.isBlank(row.getSubjectCode())
                        ? subjectMapper.selectById(exam.getSubjectId())
                        : subjectMapper.selectByCode(row.getSubjectCode().trim());
                if (subject == null) throw exception(SCORE_IMPORT_ROW_INVALID, i + 2, "学科编码不存在");
                if (!Objects.equals(subject.getId(), exam.getSubjectId())) {
                    throw exception(SCORE_IMPORT_ROW_INVALID, i + 2, "学科与考试科目不一致");
                }
                EduExamScoreSaveReqVO save = new EduExamScoreSaveReqVO();
                save.setExamId(examId);
                save.setSubjectId(subject.getId());
                save.setStudentId(student.getId());
                save.setScore(row.getScore());
                save.setFullScore(row.getFullScore());
                save.setScoreStatus(row.getScoreStatus() == null ? 0 : row.getScoreStatus());
                save.setRemark(row.getRemark());
                EduExamScoreDO entity = buildScore(save);
                EduExamScoreDO existing = scoreMapper.selectByUnique(examId, subject.getId(), student.getId());
                persistScore(entity, existing);
                affectedSubjects.add(subject.getId());
                result.setSuccessCount(result.getSuccessCount() + 1);
            } catch (Exception ex) {
                result.setFailureCount(result.getFailureCount() + 1);
                result.getErrors().add("第 " + (i + 2) + " 行：" + ex.getMessage());
            }
        }
        for (Long subjectId : affectedSubjects) recalculateRank(examId, subjectId);
        return result;
    }

    private EduExamScoreDO buildScore(EduExamScoreSaveReqVO reqVO) {
        return buildScore(reqVO, true);
    }

    private EduExamScoreDO buildScore(EduExamScoreSaveReqVO reqVO, boolean updateExamSubject) {
        EduExamDO exam = validateExam(reqVO.getExamId());
        EduSubjectDO subject = subjectMapper.selectById(reqVO.getSubjectId());
        if (subject == null) throw exception(SUBJECT_NOT_EXISTS);
        EduStudentDO student = studentMapper.selectById(reqVO.getStudentId());
        if (student == null) throw exception(STUDENT_NOT_EXISTS);
        if (!isStudentInExamScope(exam, student)
                || !Objects.equals(reqVO.getSubjectId(), exam.getSubjectId())) {
            throw exception(SCORE_STUDENT_SCOPE_INVALID);
        }
        managementService.checkExamTeachingAccess(exam);
        if (!isStudentPermittedForExam(dataScopeService.resolveCurrent(), exam, student)) {
            throw exception(DATA_SCOPE_DENIED);
        }
        EduExamSubjectDO examSubject = examSubjectMapper.selectByExamAndSubject(exam.getId(), reqVO.getSubjectId());
        if (examSubject == null) throw exception(SUBJECT_NOT_EXISTS);
        BigDecimal fullScore = reqVO.getFullScore() == null ? examSubject.getFullScore() : reqVO.getFullScore();
        if (fullScore.signum() <= 0 || reqVO.getScoreStatus() == null || reqVO.getScoreStatus() < 0 || reqVO.getScoreStatus() > 2) {
            throw exception(SCORE_VALUE_INVALID);
        }
        if (reqVO.getScoreStatus() == 0 && (reqVO.getScore() == null || reqVO.getScore().signum() < 0
                || reqVO.getScore().compareTo(fullScore) > 0)) {
            throw exception(SCORE_VALUE_INVALID);
        }
        EduExamScoreDO entity = BeanUtils.toBean(reqVO, EduExamScoreDO.class);
        entity.setSchoolId(exam.getSchoolId());
        entity.setExamSubjectId(examSubject.getId());
        entity.setCampusId(student.getCampusId());
        entity.setGradeId(student.getGradeId());
        entity.setClassId(student.getClassId());
        entity.setFullScore(fullScore);
        entity.setObjectiveScore(BigDecimal.ZERO);
        entity.setSubjectiveScore(BigDecimal.ZERO);
        entity.setReviewStatus(0);
        entity.setReviewUserId(0L);
        entity.setAbsentFlag(reqVO.getScoreStatus() != 0);
        if (reqVO.getScoreStatus() != 0) entity.setScore(BigDecimal.ZERO);
        if (updateExamSubject && fullScore.compareTo(examSubject.getFullScore()) != 0) {
            examSubject.setFullScore(fullScore);
            examSubject.setPassScore(fullScore.multiply(new BigDecimal("0.6")));
            examSubjectMapper.updateById(examSubject);
        }
        return entity;
    }

    private void persistScore(EduExamScoreDO entity, EduExamScoreDO existing) {
        if (existing == null) {
            scoreMapper.insert(entity);
            return;
        }
        entity.setId(existing.getId());
        scoreMapper.updateById(entity);
    }

    private void recalculateRank(Long examId, Long subjectId) {
        DataPermissionUtils.executeIgnore(() -> {
            EduExamDO exam = examMapper.selectById(examId);
            if (exam == null) return null;

            // 年级统考也可能共用一个 exam_id，成绩行通过 class_id 区分班级。
            // 班级排名必须先按 class_id 分组，不能把同年级全部成绩直接排成“班级排名”。
            updateClassRankings(scoreMapper.selectListForUpdate(List.of(examId), subjectId));

            // 同一考试编码在同年级不同班级的记录组成一次年级统考。
            List<EduExamDO> gradeExams = examMapper.selectGradeExamGroup(exam);
            List<Long> gradeExamIds = new ArrayList<>();
            for (EduExamDO gradeExam : gradeExams) gradeExamIds.add(gradeExam.getId());
            updateRanking(scoreMapper.selectListForUpdate(gradeExamIds, subjectId), 2);
            return null;
        });
    }

    private void updateRanking(List<EduExamScoreDO> rows, int rankScope) {
        if (rows.isEmpty()) return;
        List<Long> examIds = rows.stream().map(EduExamScoreDO::getExamId).distinct().toList();
        rankSnapshotMapper.deleteSubjectRanks(examIds, rows.get(0).getSubjectId(), rankScope);
        insertRanking(rows, rankScope);
    }

    void updateClassRankings(List<EduExamScoreDO> rows) {
        if (rows.isEmpty()) return;
        List<Long> examIds = rows.stream().map(EduExamScoreDO::getExamId).distinct().toList();
        rankSnapshotMapper.deleteSubjectRanks(examIds, rows.get(0).getSubjectId(), 1);
        Map<Long, List<EduExamScoreDO>> byClass = new LinkedHashMap<>();
        for (EduExamScoreDO row : rows) {
            // 历史异常数据缺失 class_id 时单独成组，不与任何真实班级混排。
            byClass.computeIfAbsent(row.getClassId() == null ? -1L : row.getClassId(), key -> new ArrayList<>())
                    .add(row);
        }
        for (List<EduExamScoreDO> classRows : byClass.values()) insertRanking(classRows, 1);
    }

    private void insertRanking(List<EduExamScoreDO> rows, int rankScope) {
        List<EduExamScoreDO> normal = new ArrayList<>();
        for (EduExamScoreDO row : rows) {
            if (!Boolean.TRUE.equals(row.getAbsentFlag()) && row.getScore() != null) normal.add(row);
        }
        normal.sort(Comparator.comparing(EduExamScoreDO::getScore).reversed()
                .thenComparing(EduExamScoreDO::getStudentId));
        BigDecimal previous = null;
        int rank = 0;
        for (int i = 0; i < normal.size(); i++) {
            EduExamScoreDO row = normal.get(i);
            if (previous == null || row.getScore().compareTo(previous) != 0) rank = i + 1;
            rankSnapshotMapper.insert(new EduExamRankSnapshotDO()
                    .setSchoolId(row.getSchoolId())
                    .setExamId(row.getExamId())
                    .setStudentId(row.getStudentId())
                    .setGradeId(row.getGradeId())
                    .setClassId(row.getClassId())
                    .setSubjectId(row.getSubjectId())
                    .setRankScope(rankScope)
                    .setRankType(1)
                    .setRankNo(rank)
                    .setParticipantCount(normal.size())
                    .setScoreValue(row.getScore())
                    .setSnapshotTime(java.time.LocalDateTime.now()));
            previous = row.getScore();
        }
    }

    private void enrichScores(List<EduExamScoreDO> rows) {
        Map<String, List<EduExamScoreDO>> rankSourceCache = new HashMap<>();
        if (rows.isEmpty()) return;
        Set<Long> examIds = new HashSet<>();
        Set<Long> subjectIds = new HashSet<>();
        Set<Long> studentIds = new HashSet<>();
        for (EduExamScoreDO row : rows) {
            if (row.getExamId() != null) examIds.add(row.getExamId());
            if (row.getSubjectId() != null) subjectIds.add(row.getSubjectId());
            if (row.getStudentId() != null) studentIds.add(row.getStudentId());
        }
        // Rows have already passed SCORE authorization. Resolve their reference metadata
        // in batch without the teaching-content filter; tenant filtering stays enabled.
        Map<String, EduExamSubjectDO> examSubjects = DataPermissionUtils.executeIgnore(() ->
                examSubjectMapper.selectListByExamIdsAndSubjectIds(examIds, subjectIds).stream()
                        .collect(java.util.stream.Collectors.toMap(
                                item -> item.getExamId() + ":" + item.getSubjectId(), item -> item)));
        Map<Long, EduSubjectDO> subjects = DataPermissionUtils.executeIgnore(() ->
                subjectMapper.selectBatchIds(subjectIds).stream()
                        .collect(java.util.stream.Collectors.toMap(EduSubjectDO::getId, item -> item)));
        Map<Long, EduExamDO> exams = DataPermissionUtils.executeIgnore(() ->
                examMapper.selectBatchIds(examIds).stream()
                        .collect(java.util.stream.Collectors.toMap(EduExamDO::getId, item -> item)));
        Map<Long, EduStudentDO> students = studentMapper.selectBatchIds(studentIds).stream()
                .collect(java.util.stream.Collectors.toMap(EduStudentDO::getId, item -> item));
        Map<String, EduExamRankSnapshotDO> classRanks = new HashMap<>();
        Map<String, EduExamRankSnapshotDO> gradeRanks = new HashMap<>();
        for (EduExamRankSnapshotDO snapshot : rankSnapshotMapper.selectRanks(examIds, subjectIds, studentIds, 1)) {
            classRanks.putIfAbsent(snapshot.getExamId() + ":" + snapshot.getStudentId() + ":" + snapshot.getSubjectId(), snapshot);
        }
        for (EduExamRankSnapshotDO snapshot : rankSnapshotMapper.selectRanks(examIds, subjectIds, studentIds, 2)) {
            gradeRanks.putIfAbsent(snapshot.getExamId() + ":" + snapshot.getStudentId() + ":" + snapshot.getSubjectId(), snapshot);
        }
        for (EduExamScoreDO row : rows) {
            row.setScoreStatus(Boolean.TRUE.equals(row.getAbsentFlag()) ? 1 : 0);
            EduExamSubjectDO examSubject = examSubjects.get(row.getExamId() + ":" + row.getSubjectId());
            if (examSubject != null && Objects.equals(row.getSchoolId(), examSubject.getSchoolId())) {
                row.setFullScore(examSubject.getFullScore());
                row.setPassScore(EduLearningAnalysisService.effectivePassScore(examSubject, row.getFullScore()));
            }
            EduSubjectDO subject = subjects.get(row.getSubjectId());
            if (subject != null && Objects.equals(row.getSchoolId(), subject.getSchoolId())) {
                row.setSubjectName(subject.getName());
            }
            EduExamDO exam = exams.get(row.getExamId());
            if (exam != null && Objects.equals(row.getSchoolId(), exam.getSchoolId())) {
                row.setExamName(exam.getName());
                row.setExamStartDate(exam.getStartDate());
            }
            EduExamRankSnapshotDO classRank = classRanks.get(row.getExamId() + ":" + row.getStudentId() + ":" + row.getSubjectId());
            if (classRank != null) {
                row.setRankNo(classRank.getRankNo());
                row.setRankTotal(classRank.getParticipantCount());
            }
            EduExamRankSnapshotDO gradeRank = gradeRanks.get(row.getExamId() + ":" + row.getStudentId() + ":" + row.getSubjectId());
            if (gradeRank != null) {
                row.setGradeRankNo(gradeRank.getRankNo());
                row.setGradeRankTotal(gradeRank.getParticipantCount());
            }
            EduStudentDO student = students.get(row.getStudentId());
            if (student != null) {
                row.setStudentNo(student.getStudentNo());
                row.setStudentName(student.getName());
            }

            // 早期年级统考的班级排名快照错误地混入了同年级其他班级。这里仅在
            // 当前成绩行已通过查询权限后，忽略行级数据权限读取同考试同学科的
            // 分数作为排名计算源，并再次按 class_id 分组；租户插件仍然生效，
            // 且其他学生明细不会离开服务层。
            String rankKey = row.getExamId() + ":" + row.getSubjectId();
            List<EduExamScoreDO> rankSource = rankSourceCache.computeIfAbsent(rankKey,
                    ignored -> DataPermissionUtils.executeIgnore(
                            () -> scoreMapper.selectList(row.getExamId(), row.getSubjectId())));
            applyLiveClassRank(row, rankSource);
        }
    }

    void applyLiveClassRank(EduExamScoreDO target, List<EduExamScoreDO> examScores) {
        List<EduExamScoreDO> normal = examScores.stream()
                .filter(item -> Objects.equals(item.getClassId(), target.getClassId()))
                .filter(item -> !Boolean.TRUE.equals(item.getAbsentFlag()) && item.getScore() != null)
                .sorted(Comparator.comparing(EduExamScoreDO::getScore).reversed()
                        .thenComparing(EduExamScoreDO::getStudentId))
                .toList();
        target.setRankTotal(normal.size());
        if (Boolean.TRUE.equals(target.getAbsentFlag()) || target.getScore() == null) {
            target.setRankNo(null);
            return;
        }
        int rank = 0;
        BigDecimal previous = null;
        for (int index = 0; index < normal.size(); index++) {
            EduExamScoreDO item = normal.get(index);
            if (previous == null || item.getScore().compareTo(previous) != 0) rank = index + 1;
            if (Objects.equals(item.getStudentId(), target.getStudentId())) {
                target.setRankNo(rank);
                return;
            }
            previous = item.getScore();
        }
        target.setRankNo(null);
    }

    public Long saveRoom(EduExamRoomSaveReqVO reqVO) {
        EduExamDO exam = validateExam(reqVO.getExamId());
        dataScopeService.checkLocation(exam.getCampusId(), exam.getGradeId(), null);
        EduExamRoomDO room = BeanUtils.toBean(reqVO, EduExamRoomDO.class);
        room.setCampusId(exam.getCampusId());
        room.setGradeId(exam.getGradeId());
        if (reqVO.getId() == null) roomMapper.insert(room); else {
            EduExamRoomDO existing = validateRoom(reqVO.getId());
            if (!Objects.equals(existing.getExamId(), reqVO.getExamId())) throw exception(ROOM_EXAM_SCOPE_INVALID);
            roomMapper.updateById(room);
        }
        return room.getId();
    }

    public List<EduExamRoomDO> getRooms(Long examId) {
        EduExamDO exam = validateExam(examId);
        dataScopeService.checkLocation(exam.getCampusId(), exam.getGradeId(), null);
        return roomMapper.selectListByExamId(examId, null);
    }

    public void deleteRoom(Long id) {
        EduExamRoomDO room = validateRoom(id);
        dataScopeService.checkLocation(room.getCampusId(), room.getGradeId(), null);
        if (!seatMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<EduExamSeatDO>()
                .eq(EduExamSeatDO::getRoomId, id)).isEmpty()) throw exception(ROOM_HAS_SEATS);
        roomMapper.deleteById(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public EduExamSeatGenerateRespVO generateSeats(EduExamSeatGenerateReqVO reqVO) {
        EduExamDO target = validateExam(reqVO.getTargetExamId());
        EduExamDO source = validateExam(reqVO.getSourceExamId());
        if (!Objects.equals(target.getCampusId(), source.getCampusId())) throw exception(ROOM_EXAM_SCOPE_INVALID);
        dataScopeService.checkLocation(target.getCampusId(), target.getGradeId(), null);
        dataScopeService.checkLocation(source.getCampusId(), source.getGradeId(), null);
        if (subjectMapper.selectById(reqVO.getSubjectId()) == null) throw exception(SUBJECT_NOT_EXISTS);

        List<EduExamScoreDO> scores = scoreMapper.selectList(reqVO.getSourceExamId(), reqVO.getSubjectId());
        enrichScores(scores);
        scores.removeIf(item -> !Objects.equals(item.getScoreStatus(), 0) || item.getRankNo() == null);
        scores.sort(Comparator.comparing(EduExamScoreDO::getRankNo).thenComparing(EduExamScoreDO::getStudentId));
        if (scores.isEmpty()) throw exception(ROOM_NO_RANKING_DATA);
        List<EduExamRoomDO> rooms = roomMapper.selectListByExamId(reqVO.getTargetExamId(), 0);
        if (rooms.isEmpty()) throw exception(ROOM_NOT_CONFIGURED);
        int capacity = rooms.stream().mapToInt(EduExamRoomDO::getCapacity).sum();
        if (capacity < scores.size()) throw exception(ROOM_CAPACITY_NOT_ENOUGH, scores.size(), capacity);

        if (Objects.equals(reqVO.getRuleType(), 3)) scores = highLowOrder(scores);
        List<RoomSlot> slots = Objects.equals(reqVO.getRuleType(), 2) ? roundRobinSlots(rooms) : sequentialSlots(rooms);
        seatMapper.deleteByExamId(reqVO.getTargetExamId());
        for (int i = 0; i < scores.size(); i++) {
            EduExamScoreDO score = scores.get(i);
            EduStudentDO student = studentMapper.selectById(score.getStudentId());
            if (student == null) continue;
            RoomSlot slot = slots.get(i);
            EduExamSeatDO seat = new EduExamSeatDO();
            seat.setExamId(reqVO.getTargetExamId());
            seat.setRoomId(slot.room.getId());
            seat.setStudentId(student.getId());
            seat.setSourceExamId(reqVO.getSourceExamId());
            seat.setSubjectId(reqVO.getSubjectId());
            seat.setCampusId(student.getCampusId());
            seat.setGradeId(student.getGradeId());
            seat.setClassId(student.getClassId());
            seat.setSeatNo(slot.seatNo);
            seat.setSourceRank(score.getRankNo());
            seat.setRuleType(reqVO.getRuleType());
            seatMapper.insert(seat);
        }
        return new EduExamSeatGenerateRespVO(rooms.size(), scores.size(), capacity - scores.size());
    }

    public List<EduExamSeatDO> getSeats(Long examId) {
        EduExamDO exam = validateExam(examId);
        dataScopeService.checkLocation(exam.getCampusId(), exam.getGradeId(), null);
        List<EduExamSeatDO> seats = seatMapper.selectListByExamId(examId);
        Map<Long, EduExamRoomDO> rooms = new HashMap<>();
        for (EduExamRoomDO room : roomMapper.selectListByExamId(examId, null)) rooms.put(room.getId(), room);
        for (EduExamSeatDO seat : seats) {
            EduStudentDO student = studentMapper.selectById(seat.getStudentId());
            EduExamRoomDO room = rooms.get(seat.getRoomId());
            if (student != null) {
                seat.setStudentNo(student.getStudentNo());
                seat.setStudentName(student.getName());
            }
            if (room != null) seat.setRoomName(room.getName());
        }
        return seats;
    }

    /**
     * 学生门户查询本人考位、家长门户查询已绑定子女考位。
     *
     * 与后台考场查询不同，这里只按服务端已经鉴权的单个 studentId 返回结果，不能因为学生
     * 所在班级是知识库参考范围就放大为整个班级的座位表。
     */
    public List<EduExamSeatDO> getStudentSeats(Long examId, Long studentId) {
        EduStudentDO student = studentMapper.selectById(studentId);
        if (student == null || !Objects.equals(student.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(DATA_SCOPE_DENIED);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && !scope.getSelfStudentIds().contains(studentId)) {
            throw exception(DATA_SCOPE_DENIED);
        }
        EduExamDO exam = validateExam(examId);
        if (!Objects.equals(exam.getSchoolId(), student.getSchoolId())) throw exception(DATA_SCOPE_DENIED);
        Map<Long, EduExamRoomDO> rooms = roomMapper.selectListByExamId(examId, null).stream()
                .collect(java.util.stream.Collectors.toMap(EduExamRoomDO::getId, item -> item));
        return seatMapper.selectListByExamId(examId).stream()
                .filter(item -> Objects.equals(item.getStudentId(), studentId))
                .peek(item -> {
                    EduExamRoomDO room = rooms.get(item.getRoomId());
                    item.setStudentNo(student.getStudentNo()).setStudentName(student.getName());
                    if (room != null) item.setRoomName(room.getName());
                }).toList();
    }

    private List<EduExamScoreDO> highLowOrder(List<EduExamScoreDO> source) {
        List<EduExamScoreDO> result = new ArrayList<>();
        int left = 0, right = source.size() - 1;
        while (left <= right) {
            result.add(source.get(left++));
            if (left <= right) result.add(source.get(right--));
        }
        return result;
    }

    private List<RoomSlot> sequentialSlots(List<EduExamRoomDO> rooms) {
        List<RoomSlot> result = new ArrayList<>();
        for (EduExamRoomDO room : rooms) for (int no = 1; no <= room.getCapacity(); no++) result.add(new RoomSlot(room, no));
        return result;
    }

    private List<RoomSlot> roundRobinSlots(List<EduExamRoomDO> rooms) {
        List<RoomSlot> result = new ArrayList<>();
        int max = rooms.stream().mapToInt(EduExamRoomDO::getCapacity).max().orElse(0);
        for (int no = 1; no <= max; no++) for (EduExamRoomDO room : rooms) if (room.getCapacity() >= no) result.add(new RoomSlot(room, no));
        return result;
    }

    private EduExamDO validateExam(Long id) {
        EduExamDO exam = examMapper.selectById(id);
        if (exam == null || !Objects.equals(exam.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(EXAM_NOT_EXISTS);
        }
        return managementService.enrichExam(exam);
    }

    private EduExamRoomDO validateRoom(Long id) {
        EduExamRoomDO room = roomMapper.selectById(id);
        if (room == null) throw exception(ROOM_NOT_EXISTS);
        return room;
    }

    private static class RoomSlot {
        private final EduExamRoomDO room;
        private final int seatNo;
        private RoomSlot(EduExamRoomDO room, int seatNo) { this.room = room; this.seatNo = seatNo; }
    }
}
