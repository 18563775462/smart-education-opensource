package cn.iocoder.yudao.module.ai.controller.admin.education.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Schema(description = "管理后台 - 智慧教育 Agent 回答反馈 Request VO")
@Data
public class EducationAgentFeedbackReqVO {

    @NotNull(message = "消息编号不能为空")
    private Long messageId;

    @NotNull(message = "评价不能为空")
    @Schema(description = "1 有帮助，-1 需要改进")
    private Integer rating;

    @Size(max = 500, message = "反馈说明不能超过 500 个字符")
    private String reason;

}
