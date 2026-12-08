package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

@Data
public class EduQuestionBatchKnowledgeReqVO {
    @NotEmpty private List<Long> questionIds;
    @NotEmpty private List<Long> knowledgePointIds;
}
