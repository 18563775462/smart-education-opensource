package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class EduQuestionKnowledgeReqVO {
    @NotNull private Long knowledgePointId;
    @NotNull @DecimalMin("0.0001") @DecimalMax("1.0000") private BigDecimal weight;
    @NotNull private Boolean primary;
}
