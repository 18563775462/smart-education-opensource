package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;

/** 同一只读事务快照中的考试与当前授权学生复核依据。 */
public record EduTeachingWorkbenchExamRespVO(
        EduExamDO exam,
        EduExamWorkspaceRespVO workspace) {
}
