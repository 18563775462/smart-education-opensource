package cn.iocoder.yudao.module.education.controller.admin.vo;

import java.util.List;

/** 聚合结果沿用与明细分页相同的口径说明，避免把当前页聚合误读为全量。 */
public record EduWrongQuestionGroupSummaryRespVO(
        List<EduWrongQuestionGroupRespVO> list, String dataScope, String counterBasis,
        boolean canEditReview, String scopeNote) {
}
