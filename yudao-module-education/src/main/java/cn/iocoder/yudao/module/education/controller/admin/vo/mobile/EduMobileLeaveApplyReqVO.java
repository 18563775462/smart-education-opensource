package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

@Schema(description = "移动端 - 请假申请 Request VO")
@Data
public class EduMobileLeaveApplyReqVO {
    @Schema(description = "学生编号；学生本人可省略，家长必填")
    private Long studentId;

    @Schema(description = "请假类型：1 病假，2 事假，3 其他", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "请假类型不能为空")
    private Integer leaveType;

    @Schema(description = "开始时间", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "开始时间不能为空")
    private LocalDateTime startTime;

    @Schema(description = "结束时间", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "结束时间不能为空")
    private LocalDateTime endTime;

    @Schema(description = "请假事由", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "请假事由不能为空")
    @Size(max = 500, message = "请假事由不能超过 500 字")
    private String reason;
}
