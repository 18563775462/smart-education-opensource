package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.datapermission.core.aop.DataPermissionContextHolder;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduReportQueryReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduReportSummaryRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;

/**
 * 教育报表聚合服务。所有明细均通过已注册教育数据权限的 Mapper 查询，心理数据再执行学生 ID 白名单，
 * 避免统计接口成为绕过页面明细权限的旁路。
 */
@Service
public class EduReportService {

    private static final DateTimeFormatter MONTH_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM");

    @Resource private EduManagementService managementService;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private SecurityFrameworkService securityFrameworkService;
    @Resource private EduLearningAnalysisService learningAnalysisService;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduGuardianMapper guardianMapper;
    @Resource private EduTeacherMapper teacherMapper;
    @Resource private EduClassMapper classMapper;
    @Resource private EduGradeMapper gradeMapper;
    @Resource private EduExamMapper examMapper;
    @Resource private EduPsychAssessmentMapper psychAssessmentMapper;
    @Resource private EduPsychWarningMapper psychWarningMapper;

    public EduReportSummaryRespVO operation(EduReportQueryReqVO reqVO) {
        EduDataScope scope = requireStaffReportScope("edu:report:operation:query");
        checkLocation(reqVO);
        Long schoolId = scope.getSchoolId();
        List<EduStudentDO> students = studentMapper.selectList(new LambdaQueryWrapperX<EduStudentDO>()
                .eq(EduStudentDO::getSchoolId, schoolId)
                .eqIfPresent(EduStudentDO::getCampusId, reqVO.getCampusId())
                .eqIfPresent(EduStudentDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduStudentDO::getClassId, reqVO.getClassId()));
        List<EduTeacherDO> teachers = teacherMapper.selectList(new LambdaQueryWrapperX<EduTeacherDO>()
                .eq(EduTeacherDO::getSchoolId, schoolId)
                .eqIfPresent(EduTeacherDO::getCampusId, reqVO.getCampusId()));
        List<EduClassDO> classes = classMapper.selectList(new LambdaQueryWrapperX<EduClassDO>()
                .eq(EduClassDO::getSchoolId, schoolId)
                .eqIfPresent(EduClassDO::getCampusId, reqVO.getCampusId())
                .eqIfPresent(EduClassDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduClassDO::getId, reqVO.getClassId()));
        Set<Long> visibleGradeIds = classes.stream().map(EduClassDO::getGradeId).collect(Collectors.toSet());
        List<EduExamDO> exams = examMapper.selectList(new LambdaQueryWrapperX<EduExamDO>()
                .eq(EduExamDO::getSchoolId, schoolId)
                .eqIfPresent(EduExamDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduExamDO::getClassId, reqVO.getClassId())
                .geIfPresent(EduExamDO::getStartDate, reqVO.getStartDate())
                .leIfPresent(EduExamDO::getStartDate, reqVO.getEndDate()));

        Map<Long, String> gradeNames = visibleGradeIds.isEmpty() ? Map.of()
                : gradeMapper.selectBatchIds(visibleGradeIds).stream()
                .collect(Collectors.toMap(EduGradeDO::getId, EduGradeDO::getName));
        Map<Long, Long> studentByGrade = students.stream().collect(Collectors.groupingBy(
                EduStudentDO::getGradeId, Collectors.counting()));
        Map<Long, Long> classByGrade = classes.stream().collect(Collectors.groupingBy(
                EduClassDO::getGradeId, Collectors.counting()));
        List<EduReportSummaryRespVO.Comparison> comparisons = visibleGradeIds.stream()
                .map(id -> new EduReportSummaryRespVO.Comparison(id, gradeNames.getOrDefault(id, "年级 #" + id),
                        studentByGrade.getOrDefault(id, 0L), classByGrade.getOrDefault(id, 0L)))
                .sorted(Comparator.comparing(EduReportSummaryRespVO.Comparison::name)).toList();

        List<EduReportSummaryRespVO.Distribution> distribution = List.of(
                new EduReportSummaryRespVO.Distribution("正常在读", students.stream().filter(item -> Objects.equals(item.getStatus(), 1)).count()),
                new EduReportSummaryRespVO.Distribution("其他状态", students.stream().filter(item -> !Objects.equals(item.getStatus(), 1)).count()));
        List<EduReportSummaryRespVO.Trend> trends = monthlyStudentTrend(students, reqVO);
        return new EduReportSummaryRespVO("operation", List.of(
                metric("students", "可见学生", students.size(), "人"),
                metric("teachers", "可见教师", teachers.size(), "人"),
                metric("classes", "可见班级", classes.size(), "个"),
                metric("exams", "考试数量", exams.size(), "场")), distribution, trends, comparisons);
    }

    public EduLearningAnalysisRespVO score(EduLearningAnalysisReqVO reqVO) {
        return learningAnalysisService.analyze(reqVO);
    }

    public EduReportSummaryRespVO psychology(EduReportQueryReqVO reqVO) {
        EduDataScope scope = requireStaffReportScope("edu:report:psych-risk:query");
        checkLocation(reqVO);
        Long schoolId = scope.getSchoolId();
        List<EduStudentDO> students = studentMapper.selectList(new LambdaQueryWrapperX<EduStudentDO>()
                .eq(EduStudentDO::getSchoolId, schoolId)
                .eqIfPresent(EduStudentDO::getCampusId, reqVO.getCampusId())
                .eqIfPresent(EduStudentDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduStudentDO::getClassId, reqVO.getClassId()));
        Set<Long> studentIds = students.stream().map(EduStudentDO::getId).collect(Collectors.toSet());
        if (studentIds.isEmpty()) return emptyPsychology();
        LocalDateTime start = reqVO.getStartDate() == null ? null : reqVO.getStartDate().atStartOfDay();
        LocalDateTime end = reqVO.getEndDate() == null ? null : reqVO.getEndDate().plusDays(1).atStartOfDay();
        List<EduPsychAssessmentDO> assessments = psychAssessmentMapper.selectList(
                new LambdaQueryWrapperX<EduPsychAssessmentDO>()
                        .eq(EduPsychAssessmentDO::getSchoolId, schoolId)
                        .in(EduPsychAssessmentDO::getStudentId, studentIds)
                        .geIfPresent(EduPsychAssessmentDO::getSubmitTime, start)
                        .ltIfPresent(EduPsychAssessmentDO::getSubmitTime, end));
        List<EduPsychWarningDO> warnings = psychWarningMapper.selectList(new LambdaQueryWrapperX<EduPsychWarningDO>()
                .eq(EduPsychWarningDO::getSchoolId, schoolId)
                .in(EduPsychWarningDO::getStudentId, studentIds));
        List<EduReportSummaryRespVO.Distribution> distribution = new ArrayList<>();
        String[] riskNames = {"低风险", "关注", "中风险", "高风险"};
        for (int level = 0; level <= 3; level++) {
            int current = level;
            distribution.add(new EduReportSummaryRespVO.Distribution(riskNames[level],
                    assessments.stream().filter(item -> Objects.equals(item.getRiskLevel(), current)).count()));
        }
        Set<String> months = monthRange(reqVO);
        List<EduReportSummaryRespVO.Trend> trends = months.stream().map(month ->
                new EduReportSummaryRespVO.Trend(month,
                        assessments.stream().filter(item -> sameMonth(item.getSubmitTime(), month)).count(),
                        warnings.stream().filter(item -> sameMonth(item.getFollowTime(), month)).count())).toList();
        Map<Long, EduStudentDO> studentMap = students.stream().collect(Collectors.toMap(EduStudentDO::getId, Function.identity()));
        List<EduReportSummaryRespVO.Comparison> comparisons = warnings.stream()
                .filter(item -> !Objects.equals(item.getWarningStatus(), 2))
                .collect(Collectors.groupingBy(EduPsychWarningDO::getStudentId, Collectors.counting())).entrySet().stream()
                .map(entry -> new EduReportSummaryRespVO.Comparison(entry.getKey(),
                        Optional.ofNullable(studentMap.get(entry.getKey())).map(EduStudentDO::getName).orElse("学生 #" + entry.getKey()),
                        entry.getValue(), assessments.stream().filter(item -> Objects.equals(item.getStudentId(), entry.getKey())).count()))
                .sorted(Comparator.comparing(EduReportSummaryRespVO.Comparison::primaryValue).reversed()).limit(10).toList();
        long openWarnings = warnings.stream().filter(item -> !Objects.equals(item.getWarningStatus(), 2)).count();
        long highRisk = warnings.stream().filter(item -> Objects.equals(item.getWarningLevel(), 3)
                && !Objects.equals(item.getWarningStatus(), 2)).count();
        long warningStudents = warnings.stream().filter(item -> !Objects.equals(item.getWarningStatus(), 2))
                .map(EduPsychWarningDO::getStudentId).distinct().count();
        return new EduReportSummaryRespVO("psychology", List.of(
                metric("assessments", "测评次数", assessments.size(), "次"),
                metric("openWarnings", "待处理预警", openWarnings, "条"),
                metric("highRisk", "高风险预警", highRisk, "条"),
                metric("warningStudents", "需关注学生", warningStudents, "人")), distribution, trends, comparisons);
    }

    /** A report permission does not turn a pupil/guardian into a staff reporting account. */
    private EduDataScope requireStaffReportScope(String permission) {
        LoginUser user = SecurityFrameworkUtils.getLoginUser();
        Long tenantId = TenantContextHolder.getTenantId();
        // Framework cross-tenant visits intentionally bypass row/feature checks. These
        // sensitive educational reports have no policy for that privileged mode yet.
        if (user == null || user.getId() == null || user.getId() <= 0
                || !Objects.equals(user.getUserType(), UserTypeEnum.ADMIN.getValue())
                || tenantId == null || tenantId <= 0 || !Objects.equals(user.getTenantId(), tenantId)
                || TenantContextHolder.isIgnore()
                || DataPermissionContextHolder.get() != null && !DataPermissionContextHolder.get().enable()
                || SecurityFrameworkUtils.skipPermissionCheck()) throw exception(FORBIDDEN);
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (scope == null || scope.getSchoolId() == null || scope.getSchoolId() <= 0
                || !Objects.equals(scope.getUserId(), user.getId()) || !Objects.equals(scope.getTenantId(), tenantId)
                || !scope.isContentManagementAllowed()
                || !Objects.equals(scope.getSchoolId(), managementService.getCurrentSchoolId())) throw exception(FORBIDDEN);

        // Ignore only row rules, never the tenant interceptor. Explicit identity predicates
        // avoid confusing another school's profile with this school's portal binding.
        // Status is deliberately not filtered: disabled portal profiles and mixed admin
        // roles must not expose staff or psychological reports either.
        boolean portalBound = DataPermissionUtils.executeIgnore(() -> {
            Long pupils = studentMapper.selectCount(new LambdaQueryWrapperX<EduStudentDO>()
                    .eq(EduStudentDO::getUserId, user.getId()).eq(EduStudentDO::getSchoolId, scope.getSchoolId())
                    .eq(EduStudentDO::getTenantId, tenantId));
            Long guardians = guardianMapper.selectCount(new LambdaQueryWrapperX<EduGuardianDO>()
                    .eq(EduGuardianDO::getUserId, user.getId()).eq(EduGuardianDO::getSchoolId, scope.getSchoolId())
                    .eq(EduGuardianDO::getTenantId, tenantId));
            if (pupils == null || pupils < 0 || guardians == null || guardians < 0) throw exception(FORBIDDEN);
            return pupils > 0 || guardians > 0;
        });
        if (portalBound || !securityFrameworkService.hasAnyPermissions(permission)) throw exception(FORBIDDEN);
        return scope;
    }

    private void checkLocation(EduReportQueryReqVO reqVO) {
        if (reqVO.getStartDate() != null && reqVO.getEndDate() != null
                && reqVO.getStartDate().isAfter(reqVO.getEndDate())) throw new IllegalArgumentException("开始日期不能晚于结束日期");
        if (reqVO.getCampusId() != null || reqVO.getGradeId() != null || reqVO.getClassId() != null) {
            dataScopeService.checkLocation(reqVO.getCampusId(), reqVO.getGradeId(), reqVO.getClassId());
        }
    }

    private List<EduReportSummaryRespVO.Trend> monthlyStudentTrend(List<EduStudentDO> students, EduReportQueryReqVO reqVO) {
        return monthRange(reqVO).stream().map(month -> new EduReportSummaryRespVO.Trend(month,
                students.stream().filter(item -> sameMonth(item.getCreateTime(), month)).count(),
                students.stream().filter(item -> sameMonth(item.getUpdateTime(), month)).count())).toList();
    }

    private Set<String> monthRange(EduReportQueryReqVO reqVO) {
        YearMonth end = reqVO.getEndDate() == null ? YearMonth.now() : YearMonth.from(reqVO.getEndDate());
        YearMonth start = reqVO.getStartDate() == null ? end.minusMonths(5) : YearMonth.from(reqVO.getStartDate());
        if (start.isBefore(end.minusMonths(23))) start = end.minusMonths(23);
        Set<String> result = new LinkedHashSet<>();
        for (YearMonth cursor = start; !cursor.isAfter(end); cursor = cursor.plusMonths(1)) result.add(cursor.format(MONTH_FORMAT));
        return result;
    }

    private boolean sameMonth(LocalDateTime value, String month) {
        return value != null && value.format(MONTH_FORMAT).equals(month);
    }

    private EduReportSummaryRespVO emptyPsychology() {
        return new EduReportSummaryRespVO("psychology", List.of(
                metric("assessments", "测评次数", 0, "次"), metric("openWarnings", "待处理预警", 0, "条"),
                metric("highRisk", "高风险预警", 0, "条"), metric("warningStudents", "需关注学生", 0, "人")),
                List.of(), List.of(), List.of());
    }

    private EduReportSummaryRespVO.Metric metric(String code, String label, long value, String unit) {
        return new EduReportSummaryRespVO.Metric(code, label, BigDecimal.valueOf(value).setScale(0, RoundingMode.UNNECESSARY), unit);
    }
}
