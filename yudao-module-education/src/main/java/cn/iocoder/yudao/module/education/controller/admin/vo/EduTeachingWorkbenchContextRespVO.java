package cn.iocoder.yudao.module.education.controller.admin.vo;

/** 只读工作台准入信息；管理范围不代表全校，也不授予教师练习写权限。 */
public record EduTeachingWorkbenchContextRespVO(
        String audience,
        boolean teacherProfileAvailable,
        boolean managedScope,
        EduExamTeachingScopeRespVO teachingScope) {
}
