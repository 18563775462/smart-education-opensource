package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduQuestionBankCopyReqVO {
    @NotNull private Long sourceBankId;
    @Size(max = 100) private String targetName;
}
