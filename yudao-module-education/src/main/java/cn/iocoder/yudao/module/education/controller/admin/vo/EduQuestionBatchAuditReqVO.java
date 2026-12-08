package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class EduQuestionBatchAuditReqVO {
    @NotEmpty private List<Long> questionIds;
    /** 2=通过，3=驳回。 */
    @NotNull @Min(2) @Max(3) private Integer auditStatus;
    @Size(max = 500) private String auditRemark;
}
