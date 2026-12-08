package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduPsychScalePageReqVO extends PageParam {
    private String keyword;
    private Integer scaleType;
    private Integer applicableStage;
    private Integer status;
}
