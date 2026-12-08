package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.datapermission.core.aop.DataPermissionContextHolder;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.dal.mysql.EduReportSummaryMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static cn.iocoder.yudao.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;

/** Staff-only report projection. Feature permissions never substitute for row permissions. */
@Service
public class EduReportSummaryService {

    @Resource private EduReportSummaryMapper reportSummaryMapper;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private SecurityFrameworkService securityFrameworkService;

    @Transactional(readOnly = true)
    public Map<String, Object> getSummary() {
        EduDataScope scope = requireStaffScope();
        boolean operation = securityFrameworkService.hasAnyPermissions("edu:report:operation:query");
        boolean score = securityFrameworkService.hasAnyPermissions("edu:report:score:query");
        boolean psych = securityFrameworkService.hasAnyPermissions("edu:report:psych-risk:query");
        if (!operation && !score && !psych) throw exception(FORBIDDEN);

        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> availability = new LinkedHashMap<>();
        if (operation) {
            count(result, availability, "students", reportSummaryMapper.countStudents(scope.getTenantId(), scope.getSchoolId()));
            count(result, availability, "teachers", reportSummaryMapper.countTeachers(scope.getTenantId(), scope.getSchoolId()));
            count(result, availability, "classes", reportSummaryMapper.countClasses(scope.getTenantId(), scope.getSchoolId()));
            count(result, availability, "exams", reportSummaryMapper.countExams(scope.getTenantId(), scope.getSchoolId()));
        } else {
            for (String key : List.of("students", "teachers", "classes", "exams")) unavailable(result, availability, key, "NOT_AUTHORIZED");
        }
        if (score) {
            var aggregate = reportSummaryMapper.selectScoreAggregate(scope.getTenantId(), scope.getSchoolId());
            if (aggregate != null && aggregate.getSampleCount() != null && aggregate.getSampleCount() >= 0) {
                available(result, availability, "scores", aggregate.getSampleCount());
                if (aggregate.getSampleCount() > 0 && aggregate.getAverageScore() != null) {
                    available(result, availability, "averageScore", aggregate.getAverageScore());
                    var subjects = reportSummaryMapper.selectSubjectAggregates(scope.getTenantId(), scope.getSchoolId());
                    if (subjects == null || subjects.isEmpty()) unavailable(result, availability, "subjectScores", "NO_VALID_SAMPLES");
                    else available(result, availability, "subjectScores", subjects);
                } else {
                    for (String key : List.of("averageScore", "subjectScores")) unavailable(result, availability, key, "NO_VALID_SAMPLES");
                }
            } else {
                for (String key : List.of("scores", "averageScore", "subjectScores")) unavailable(result, availability, key, "NO_VALID_SAMPLES");
            }
        } else {
            for (String key : List.of("scores", "averageScore", "subjectScores")) unavailable(result, availability, key, "NOT_AUTHORIZED");
        }
        // These need their own business permission and explicit management policy. A report OR
        // permission (even psych-risk) must never expose raw school-wide sensitive counters.
        for (String key : List.of("trainings", "disciplineRecords", "psychWarnings")) {
            unavailable(result, availability, key, "NOT_IMPLEMENTED_SAFELY");
        }
        result.put("availability", availability);
        return result;
    }

    private EduDataScope requireStaffScope() {
        LoginUser user = SecurityFrameworkUtils.getLoginUser();
        Long tenantId = TenantContextHolder.getTenantId();
        // Cross-tenant framework visits skip row and feature checks. This educational projection
        // deliberately does not support that privileged mode until an explicit row policy exists.
        if (user == null || user.getId() == null || user.getId() <= 0 || !Objects.equals(user.getUserType(), UserTypeEnum.ADMIN.getValue())
                || tenantId == null || tenantId <= 0 || !Objects.equals(user.getTenantId(), tenantId)
                || TenantContextHolder.isIgnore()
                || DataPermissionContextHolder.get() != null && !DataPermissionContextHolder.get().enable()
                || SecurityFrameworkUtils.skipPermissionCheck()) throw exception(FORBIDDEN);
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (scope == null || scope.getSchoolId() == null || scope.getSchoolId() <= 0
                || !Objects.equals(scope.getTenantId(), tenantId) || !Objects.equals(scope.getUserId(), user.getId())
                || !scope.isContentManagementAllowed()) throw exception(FORBIDDEN);
        return scope;
    }

    private void count(Map<String, Object> result, Map<String, Object> availability, String key, Long count) {
        if (count != null && count >= 0) available(result, availability, key, count);
        else unavailable(result, availability, key, "NO_SAMPLES");
    }

    private void available(Map<String, Object> result, Map<String, Object> availability, String key, Object value) {
        result.put(key, value);
        availability.put(key, Map.of("available", true, "reason", "AVAILABLE"));
    }

    private void unavailable(Map<String, Object> result, Map<String, Object> availability, String key, String reason) {
        result.put(key, null);
        availability.put(key, Map.of("available", false, "reason", reason));
    }
}
