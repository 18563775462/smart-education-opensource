package cn.iocoder.yudao.module.education.controller.admin.vo.homework;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class EduHomeworkGradeBatchReqVO {
    @NotEmpty(message = "至少选择一份作业")
    @Valid
    private List<Item> items;

    @Data
    public static class Item {
        @NotNull private Long submissionId;
        @NotNull @DecimalMin("0") private BigDecimal score;
        @Size(max = 1000) private String comment;
    }
}
