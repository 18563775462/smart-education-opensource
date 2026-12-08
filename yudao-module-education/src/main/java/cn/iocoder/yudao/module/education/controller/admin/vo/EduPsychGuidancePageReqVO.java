package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduPsychGuidancePageReqVO extends PageParam {
    private String keyword;
    private String topicCategory;
    private Integer targetStage;
    private Integer auditStatus;
    private Integer publishStatus;
}
