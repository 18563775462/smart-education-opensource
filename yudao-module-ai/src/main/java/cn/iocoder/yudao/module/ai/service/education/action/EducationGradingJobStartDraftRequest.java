package cn.iocoder.yudao.module.ai.service.education.action;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/** 启动试卷自动批改后台任务的草案。 */
@Data
public class EducationGradingJobStartDraftRequest {

    @NotNull(message = "扫描任务编号不能为空")
    private Long scanTaskId;

    @NotNull(message = "扫描任务版本不能为空")
    @Min(value = 0, message = "扫描任务版本不能为负")
    private Integer revision;

    @Pattern(regexp = "PADDLE|TENCENT", message = "识别渠道只能是 PADDLE 或 TENCENT")
    private String provider;

    /** 服务端在草案创建时生成，确认时用于幂等提交。 */
    private String requestKey;
}
