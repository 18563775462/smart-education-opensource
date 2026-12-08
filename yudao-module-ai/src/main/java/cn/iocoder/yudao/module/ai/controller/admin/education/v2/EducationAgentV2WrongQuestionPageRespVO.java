package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionViewRespVO;

import java.util.List;

/** Explicit page coverage; one tool result is never represented as the entire student history. */
public record EducationAgentV2WrongQuestionPageRespVO(
        List<EduWrongQuestionViewRespVO> list, long total,
        int pageNo, int pageSize, int returnedCount, boolean hasMore,
        String dataScope, String counterBasis, String scopeNote,
        boolean canEditReview, boolean canRecordAttempt) {
}
