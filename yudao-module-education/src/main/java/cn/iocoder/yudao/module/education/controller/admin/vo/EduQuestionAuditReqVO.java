package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduQuestionAuditReqVO {
    @NotNull private Long id;
    /** 2=通过，3=驳回。 */
    @NotNull @Min(2) @Max(3) private Integer auditStatus;
    @Size(max = 500) private String auditRemark;
}
