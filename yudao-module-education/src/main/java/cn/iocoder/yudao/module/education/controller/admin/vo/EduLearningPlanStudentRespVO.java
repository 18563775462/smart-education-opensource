package cn.iocoder.yudao.module.education.controller.admin.vo;

/** 学习计划专用候选人，不返回电话、证件、监护关系或登录账号。 */
public record EduLearningPlanStudentRespVO(Long id, String name, String studentNo, Long classId, Long gradeId) {}
