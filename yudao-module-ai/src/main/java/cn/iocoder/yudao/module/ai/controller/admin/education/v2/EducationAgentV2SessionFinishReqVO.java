package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class EducationAgentV2SessionFinishReqVO {

    @NotNull
    private Long conversationId;

    @NotNull
    private Long assistantMessageId;

    @Size(max = 100_000)
    private String content;

    @Size(max = 80_000)
    private String questionContext;

    @Size(max = 100)
    private List<Long> segmentIds;

    @Size(max = 20_000)
    private String contextSummary;

    private Integer contextSummaryTokens;
}
