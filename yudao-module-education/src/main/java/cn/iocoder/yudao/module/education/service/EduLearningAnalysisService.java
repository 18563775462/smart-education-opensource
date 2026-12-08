package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.DATA_SCOPE_DENIED;

/**
 * 学情分析聚合服务。所有原始行先经过租户插件与教育数据权限，再在内存中聚合，
 * 保证图表无法借助 scopeType 绕过当前账号的校区、年级、班级和学生范围。
 */
@Service
public class EduLearningAnalysisService {

    private static final String SELF = "SELF";
    private static final String CLASS = "CLASS";
    private static final String GRADE = "GRADE";
    private static final String SCHOOL = "SCHOOL";

    @Resource private EduManagementService managementService;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduExamMapper examMapper;
    @Resource private EduExamScoreMapper scoreMapper;
    @Resource private EduExamSubjectMapper examSubjectMapper;
    @Resource private EduSemesterMapper semesterMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduClassMapper classMapper;
    @Resource private EduGradeMapper gradeMapper;

    public EduLearningAnalysisRespVO analyze(EduLearningAnalysisReqVO reqVO) {
        ScopeTarget target = resolveTarget(reqVO);
        // 学生和家长的 SELF 范围已经绑定到本人或已校验的孩子。EXAM 表本身没有 student_id，
        // 通用数据权限无法表达“该学生参加过的考试”，因此先按学校/年级读取候选考试，随后
        // SCORE 规则仍会把原始成绩严格收敛到 target.studentId。
        List<EduExamDO> exams = (SELF.equals(target.type) || CLASS.equals(target.type))
                ? DataPermissionUtils.executeIgnore(() -> queryExams(reqVO, target))
                : queryExams(reqVO, target);
        if (exams.isEmpty()) return emptyResponse(target);
        Set<Long> examIds = exams.stream().map(EduExamDO::getId).collect(Collectors.toSet());
        LambdaQueryWrapperX<EduExamScoreDO> scoreQuery = new LambdaQueryWrapperX<EduExamScoreDO>()
                .eq(EduExamScoreDO::getSchoolId, managementService.getCurrentSchoolId())
                .in(EduExamScoreDO::getExamId, examIds)
                .eqIfPresent(EduExamScoreDO::getSubjectId, reqVO.getSubjectId())
                .eqIfPresent(EduExamScoreDO::getStudentId, target.studentId)
                .eqIfPresent(EduExamScoreDO::getClassId, target.classId)
                .eqIfPresent(EduExamScoreDO::getGradeId, target.gradeId);
        List<EduExamScoreDO> scores = scoreMapper.selectList(scoreQuery);
        if (scores.isEmpty()) return emptyResponse(target);

        Map<Long, EduExamDO> examMap = exams.stream().collect(Collectors.toMap(EduExamDO::getId,
                Function.identity()));
        Map<Long, EduSubjectDO> subjectMap = loadSubjects(scores);
        Map<Long, EduExamSubjectDO> examSubjectMap = loadExamSubjects(scores);
        List<ScoreFact> facts = scores.stream().map(score -> toFact(score, examMap.get(score.getExamId()),
                examSubjectMap.get(score.getExamSubjectId()))).toList();

        return new EduLearningAnalysisRespVO(target.type, target.id, target.name,
                buildOverview(facts), buildSubjects(facts, subjectMap), buildTrends(facts, subjectMap),
                buildDistribution(facts), buildComparisons(facts, target), buildStudents(facts));
    }

    private ScopeTarget resolveTarget(EduLearningAnalysisReqVO reqVO) {
        String type = reqVO.getScopeType() == null ? "" : reqVO.getScopeType().trim().toUpperCase(Locale.ROOT);
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (SCHOOL.equals(type)) {
            if (!scope.isAllSchool() && !hasManagedSubjectAccess(reqVO, scope)) throw exception(DATA_SCOPE_DENIED);
            return new ScopeTarget(type, null, "全校", null, null, null);
        }
        if (reqVO.getScopeId() == null) throw new IllegalArgumentException("该分析范围必须选择具体对象");
        if (GRADE.equals(type)) {
            EduGradeDO grade = gradeMapper.selectById(reqVO.getScopeId());
            if (grade == null) throw new IllegalArgumentException("年级不存在");
            if (!hasManagedSubjectAccess(reqVO, scope)) {
                dataScopeService.checkLocation(grade.getCampusId(), grade.getId(), null);
            }
            return new ScopeTarget(type, grade.getId(), grade.getName(), null, null, grade.getId());
        }
        if (CLASS.equals(type)) {
            EduClassDO clazz = classMapper.selectById(reqVO.getScopeId());
            if (clazz == null) throw new IllegalArgumentException("班级不存在");
            if (!hasManagedSubjectAccess(reqVO, scope)) {
                dataScopeService.checkLocation(clazz.getCampusId(), clazz.getGradeId(), clazz.getId());
            }
            return new ScopeTarget(type, clazz.getId(), clazz.getName(), null, clazz.getId(), clazz.getGradeId());
        }
        if (SELF.equals(type)) {
            EduStudentDO student = studentMapper.selectById(reqVO.getScopeId());
            if (student == null) throw new IllegalArgumentException("学生不存在");
            boolean allowed = scope.isAllSchool() || scope.getStudentIds().contains(student.getId())
                    || scope.permits(student.getCampusId(), student.getGradeId(), student.getClassId());
            if (!allowed) throw exception(DATA_SCOPE_DENIED);
            return new ScopeTarget(type, student.getId(), student.getName(), student.getId(),
                    student.getClassId(), student.getGradeId());
        }
        throw new IllegalArgumentException("scopeType 只能是 SELF、CLASS、GRADE、SCHOOL");
    }

    private boolean hasManagedSubjectAccess(EduLearningAnalysisReqVO reqVO, EduDataScope scope) {
        return reqVO.getSubjectId() != null && scope.getManagedSubjectIds().contains(reqVO.getSubjectId());
    }

    private List<EduExamDO> queryExams(EduLearningAnalysisReqVO reqVO, ScopeTarget target) {
        Set<Long> semesterIds = null;
        if (reqVO.getAcademicYearId() != null || reqVO.getSemester() != null) {
            List<EduSemesterDO> semesters = semesterMapper.selectList(new LambdaQueryWrapperX<EduSemesterDO>()
                    .eq(EduSemesterDO::getSchoolId, managementService.getCurrentSchoolId())
                    .eqIfPresent(EduSemesterDO::getSchoolYearId, reqVO.getAcademicYearId())
                    .eqIfPresent(EduSemesterDO::getSemesterNo, reqVO.getSemester()));
            semesterIds = semesters.stream().map(EduSemesterDO::getId).collect(Collectors.toSet());
            if (semesterIds.isEmpty()) return List.of();
        }
        LambdaQueryWrapperX<EduExamDO> query = new LambdaQueryWrapperX<>();
        query.eq(EduExamDO::getSchoolId, managementService.getCurrentSchoolId());
        query.eqIfPresent(EduExamDO::getId, reqVO.getExamId());
        query.eqIfPresent(EduExamDO::getType, reqVO.getExamType());
        query.eqIfPresent(EduExamDO::getSubjectId, reqVO.getSubjectId());
        query.eqIfPresent(EduExamDO::getGradeId, target.gradeId);
        query.in(semesterIds != null, EduExamDO::getSemesterId, semesterIds);
        query.orderByAsc(EduExamDO::getStartDate).orderByAsc(EduExamDO::getId);
        // 班级学情同时包含“指定本班”的班级考试和 class_id 为空的年级统考。
        // 不能用 class_id = targetClass，否则教师端会看不到年级月考成绩。
        if (CLASS.equals(target.type) && target.classId != null) {
            query.and(wrapper -> wrapper.isNull(EduExamDO::getClassId)
                    .or().eq(EduExamDO::getClassId, target.classId));
        }
        return examMapper.selectList(query);
    }

    private Map<Long, EduSubjectDO> loadSubjects(List<EduExamScoreDO> scores) {
        Set<Long> ids = scores.stream().map(EduExamScoreDO::getSubjectId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return ids.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(() ->
                subjectMapper.selectBatchIds(ids).stream()
                        .collect(Collectors.toMap(EduSubjectDO::getId, Function.identity())));
    }

    private Map<Long, EduExamSubjectDO> loadExamSubjects(List<EduExamScoreDO> scores) {
        Set<Long> ids = scores.stream().map(EduExamScoreDO::getExamSubjectId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return ids.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(() ->
                examSubjectMapper.selectBatchIds(ids).stream()
                        .collect(Collectors.toMap(EduExamSubjectDO::getId, Function.identity())));
    }

    private ScoreFact toFact(EduExamScoreDO score, EduExamDO exam, EduExamSubjectDO examSubject) {
        BigDecimal fullScore = examSubject == null || examSubject.getFullScore() == null
                ? new BigDecimal("100") : examSubject.getFullScore();
        BigDecimal passScore = effectivePassScore(examSubject, fullScore);
        boolean absent = Boolean.TRUE.equals(score.getAbsentFlag());
        BigDecimal rate = absent || score.getScore() == null || fullScore.signum() <= 0 ? null
                : score.getScore().multiply(new BigDecimal("100")).divide(fullScore, 6, RoundingMode.HALF_UP);
        boolean passed = !absent && score.getScore() != null && score.getScore().compareTo(passScore) >= 0;
        boolean excellent = rate != null && rate.compareTo(new BigDecimal("85")) >= 0;
        return new ScoreFact(score, exam, fullScore, rate, absent, passed, excellent);
    }

    static BigDecimal effectivePassScore(EduExamSubjectDO examSubject, BigDecimal fullScore) {
        if (examSubject != null && examSubject.getPassScore() != null) {
            return examSubject.getPassScore();
        }
        return fullScore == null ? null : fullScore.multiply(new BigDecimal("0.6"));
    }

    private EduLearningAnalysisRespVO.Overview buildOverview(List<ScoreFact> facts) {
        List<ScoreFact> valid = facts.stream().filter(item -> item.rate != null).toList();
        return new EduLearningAnalysisRespVO.Overview(facts.size(), facts.size() - valid.size(),
                (int) facts.stream().map(item -> item.score.getStudentId()).distinct().count(),
                (int) facts.stream().map(item -> item.score.getExamId()).distinct().count(),
                averageRate(valid), percent(valid.stream().filter(item -> item.passed).count(), valid.size()),
                percent(valid.stream().filter(item -> item.excellent).count(), valid.size()),
                valid.stream().map(item -> item.rate).max(BigDecimal::compareTo).map(this::round).orElse(BigDecimal.ZERO),
                valid.stream().map(item -> item.rate).min(BigDecimal::compareTo).map(this::round).orElse(BigDecimal.ZERO));
    }

    private List<EduLearningAnalysisRespVO.SubjectMetric> buildSubjects(List<ScoreFact> facts,
            Map<Long, EduSubjectDO> subjectMap) {
        return facts.stream().collect(Collectors.groupingBy(item -> item.score.getSubjectId())).entrySet().stream()
                .map(entry -> {
                    List<ScoreFact> all = entry.getValue();
                    List<ScoreFact> valid = all.stream().filter(item -> item.rate != null).toList();
                    EduSubjectDO subject = subjectMap.get(entry.getKey());
                    return new EduLearningAnalysisRespVO.SubjectMetric(entry.getKey(),
                            subject == null ? "学科 #" + entry.getKey() : subject.getName(), valid.size(),
                            (int) all.stream().map(item -> item.score.getStudentId()).distinct().count(),
                            average(valid.stream().map(item -> item.score.getScore()).toList()),
                            average(valid.stream().map(item -> item.fullScore).toList()), averageRate(valid),
                            percent(valid.stream().filter(item -> item.passed).count(), valid.size()),
                            percent(valid.stream().filter(item -> item.excellent).count(), valid.size()));
                }).sorted(Comparator.comparing(EduLearningAnalysisRespVO.SubjectMetric::subjectName)).toList();
    }

    private List<EduLearningAnalysisRespVO.TrendPoint> buildTrends(List<ScoreFact> facts,
            Map<Long, EduSubjectDO> subjectMap) {
        Map<String, List<ScoreFact>> groups = facts.stream().filter(item -> item.exam != null)
                .collect(Collectors.groupingBy(item -> item.exam.getStartDate() + "|" + item.exam.getName()
                        + "|" + item.score.getSubjectId(), LinkedHashMap::new, Collectors.toList()));
        return groups.values().stream().map(all -> {
            List<ScoreFact> valid = all.stream().filter(item -> item.rate != null).toList();
            ScoreFact first = all.get(0);
            EduSubjectDO subject = subjectMap.get(first.score.getSubjectId());
            LocalDate date = first.exam.getStartDate();
            return new EduLearningAnalysisRespVO.TrendPoint(first.exam.getName(), date,
                    first.score.getSubjectId(), subject == null ? "未知学科" : subject.getName(),
                    averageRate(valid), percent(valid.stream().filter(item -> item.passed).count(), valid.size()),
                    valid.size());
        }).sorted(Comparator.comparing(EduLearningAnalysisRespVO.TrendPoint::examDate,
                Comparator.nullsLast(Comparator.naturalOrder()))).toList();
    }

    private List<EduLearningAnalysisRespVO.DistributionItem> buildDistribution(List<ScoreFact> facts) {
        String[] labels = {"60% 以下", "60–69%", "70–79%", "80–89%", "90–100%"};
        int[] counts = new int[labels.length];
        for (ScoreFact fact : facts) if (fact.rate != null) {
            double value = fact.rate.doubleValue();
            counts[value < 60 ? 0 : value < 70 ? 1 : value < 80 ? 2 : value < 90 ? 3 : 4]++;
        }
        int total = Arrays.stream(counts).sum();
        List<EduLearningAnalysisRespVO.DistributionItem> result = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            result.add(new EduLearningAnalysisRespVO.DistributionItem(labels[i], counts[i], percent(counts[i], total)));
        }
        return result;
    }

    private List<EduLearningAnalysisRespVO.GroupComparison> buildComparisons(List<ScoreFact> facts,
            ScopeTarget target) {
        boolean byGrade = SCHOOL.equals(target.type);
        if (!byGrade && !GRADE.equals(target.type)) return List.of();
        Map<Long, List<ScoreFact>> groups = facts.stream().collect(Collectors.groupingBy(item -> byGrade
                ? item.score.getGradeId() : item.score.getClassId()));
        Map<Long, String> names;
        if (byGrade) {
            names = gradeMapper.selectBatchIds(groups.keySet()).stream()
                    .collect(Collectors.toMap(EduGradeDO::getId, EduGradeDO::getName));
        } else {
            names = classMapper.selectBatchIds(groups.keySet()).stream()
                    .collect(Collectors.toMap(EduClassDO::getId, EduClassDO::getName));
        }
        return groups.entrySet().stream().map(entry -> {
            List<ScoreFact> valid = entry.getValue().stream().filter(item -> item.rate != null).toList();
            return new EduLearningAnalysisRespVO.GroupComparison(entry.getKey(),
                    names.getOrDefault(entry.getKey(), "#" + entry.getKey()), byGrade ? "GRADE" : "CLASS",
                    (int) entry.getValue().stream().map(item -> item.score.getStudentId()).distinct().count(),
                    averageRate(valid), percent(valid.stream().filter(item -> item.passed).count(), valid.size()));
        }).sorted(Comparator.comparing(EduLearningAnalysisRespVO.GroupComparison::averageRate).reversed()).toList();
    }

    private List<EduLearningAnalysisRespVO.StudentRanking> buildStudents(List<ScoreFact> facts) {
        Map<Long, List<ScoreFact>> groups = facts.stream().collect(Collectors.groupingBy(item -> item.score.getStudentId()));
        Map<Long, EduStudentDO> students = studentMapper.selectBatchIds(groups.keySet()).stream()
                .collect(Collectors.toMap(EduStudentDO::getId, Function.identity()));
        return groups.entrySet().stream().map(entry -> {
            List<ScoreFact> valid = entry.getValue().stream().filter(item -> item.rate != null).toList();
            EduStudentDO student = students.get(entry.getKey());
            return new EduLearningAnalysisRespVO.StudentRanking(entry.getKey(),
                    student == null ? "" : student.getStudentNo(), student == null ? "学生 #" + entry.getKey() : student.getName(),
                    valid.size(), (int) valid.stream().map(item -> item.score.getSubjectId()).distinct().count(),
                    averageRate(valid));
        }).sorted(Comparator.comparing(EduLearningAnalysisRespVO.StudentRanking::averageRate).reversed())
                .limit(20).toList();
    }

    private EduLearningAnalysisRespVO emptyResponse(ScopeTarget target) {
        return new EduLearningAnalysisRespVO(target.type, target.id, target.name,
                new EduLearningAnalysisRespVO.Overview(0, 0, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO),
                List.of(), List.of(), List.of(), List.of(), List.of());
    }

    private BigDecimal averageRate(List<ScoreFact> values) {
        return average(values.stream().map(item -> item.rate).toList());
    }

    private BigDecimal average(List<BigDecimal> values) {
        if (values.isEmpty()) return BigDecimal.ZERO;
        return round(values.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(values.size()), 6, RoundingMode.HALF_UP));
    }

    private BigDecimal percent(long count, long total) {
        return total == 0 ? BigDecimal.ZERO : round(BigDecimal.valueOf(count * 100.0 / total));
    }

    private BigDecimal round(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private record ScopeTarget(String type, Long id, String name, Long studentId, Long classId, Long gradeId) {}
    private record ScoreFact(EduExamScoreDO score, EduExamDO exam, BigDecimal fullScore, BigDecimal rate,
                             boolean absent, boolean passed, boolean excellent) {}
}
