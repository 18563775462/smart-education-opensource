package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduPsychWarningPageReqVO extends PageParam {
    private Long studentId;
    private Integer sourceType;
    private Integer warningLevel;
    private Integer warningStatus;
}
