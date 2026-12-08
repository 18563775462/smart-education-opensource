package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Schema(description = "移动端 - 请假审批 Request VO")
@Data
public class EduMobileLeaveApproveReqVO {
    @Schema(description = "审批结果：1 通过，2 驳回", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "审批结果不能为空")
    private Integer status;

    @Schema(description = "审批意见")
    @Size(max = 500, message = "审批意见不能超过 500 字")
    private String remark;
}
