package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class EduQuestionBatchReqVO {
    @NotEmpty private List<Long> questionIds;
    /** COPY 或 MOVE。 */
    @NotNull private Operation operation;
    @NotNull private Long targetBankId;

    public enum Operation { COPY, MOVE }
}
