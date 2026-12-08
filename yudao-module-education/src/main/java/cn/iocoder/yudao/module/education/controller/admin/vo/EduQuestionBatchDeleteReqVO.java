package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

@Data
public class EduQuestionBatchDeleteReqVO {
    @NotEmpty private List<Long> questionIds;
}
