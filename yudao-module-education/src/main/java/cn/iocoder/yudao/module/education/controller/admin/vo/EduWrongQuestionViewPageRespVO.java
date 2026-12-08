package cn.iocoder.yudao.module.education.controller.admin.vo;

import java.util.List;

public record EduWrongQuestionViewPageRespVO(
        List<EduWrongQuestionViewRespVO> list, long total, String dataScope, String counterBasis,
        boolean canEditReview, boolean canRecordAttempt, String scopeNote) {
}
