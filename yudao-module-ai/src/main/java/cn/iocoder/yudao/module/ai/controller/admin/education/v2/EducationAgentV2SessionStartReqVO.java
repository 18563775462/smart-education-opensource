package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
@Schema(description = "管理后台 - Agent V2 会话开始 Request VO")
public class EducationAgentV2SessionStartReqVO {

    private Long conversationId;
    private Long modelId;
    private Long selectedStudentId;

    @Size(max = 80, message = "请求编号不能超过 80 个字符")
    private String requestId;

    @NotBlank(message = "问题不能为空")
    @Size(max = 4000, message = "问题不能超过 4000 个字符")
    private String message;

    @Size(max = 5, message = "一次最多使用 5 个附件")
    private List<Long> attachmentIds;
}
