package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduKnowledgePointQuestionPageReqVO extends PageParam {
    @NotNull private Long knowledgePointId;
}
