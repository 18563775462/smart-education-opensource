package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTeachingWorkbenchContextRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTeachingWorkbenchExamRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduGuardianMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduTeacherMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduExamAccessPolicy;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import jakarta.annotation.Resource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/** 不依赖 AI 身份或模型的教师/明确管理范围只读工作台。 */
@Service
public class EduTeachingWorkbenchService {

    @Resource private EduStudentMapper studentMapper;
    @Resource private EduGuardianMapper guardianMapper;
    @Resource private EduTeacherMapper teacherMapper;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduManagementService managementService;
    @Resource private EduAssessmentService assessmentService;

    @Transactional(readOnly = true)
    public EduTeachingWorkbenchContextRespVO getContext() {
        StaffAccess access = requireStaff();
        return new EduTeachingWorkbenchContextRespVO("STAFF", access.teacherProfileAvailable(),
                access.managedScope(), managementService.getExamTeachingScope());
    }

    @Transactional(readOnly = true)
    public PageResult<EduExamDO> getExams(EduPageReqVO request) {
        requireStaff();
        return managementService.getExamPage(request);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EduTeachingWorkbenchExamRespVO getExam(Long examId) {
        requireStaff();
        // 保留原服务的学校、任教及学生范围检查，不以工作台准入替代对象鉴权。
        EduExamDO exam = managementService.getExam(examId);
        return new EduTeachingWorkbenchExamRespVO(exam, assessmentService.getExamWorkspace(examId));
    }

    private StaffAccess requireStaff() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        Long tenantId = TenantContextHolder.getTenantId();
        if (userId == null || tenantId == null) throw denied();
        // 只对当前账号的精确身份探测绕过行级过滤，保留租户拦截。
        // 学生/家长绑定即拒绝，包括禁用档案及同时带管理角色的异常混合身份。
        boolean portalBound = DataPermissionUtils.executeIgnore(() ->
                studentMapper.selectByUserId(userId) != null || guardianMapper.selectByUserId(userId) != null);
        if (portalBound) throw denied();

        boolean teacherAvailable = DataPermissionUtils.executeIgnore(() -> {
            var teacher = teacherMapper.selectByUserId(userId);
            return teacher != null && Objects.equals(teacher.getStatus(), 0);
        });
        var scope = dataScopeService.resolveCurrent();
        if (!EduExamAccessPolicy.hasIdentity(scope) || !scope.isContentManagementAllowed()
                || !Objects.equals(scope.getUserId(), userId)
                || !Objects.equals(scope.getTenantId(), tenantId)) throw denied();
        boolean managed = EduExamAccessPolicy.hasManagement(scope);
        if (!teacherAvailable && !managed) throw denied();
        return new StaffAccess(teacherAvailable, managed);
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("当前账号没有教师工作台访问权限");
    }

    private record StaffAccess(boolean teacherProfileAvailable, boolean managedScope) {
    }
}
