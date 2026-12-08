package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduDisciplineRectificationPageReqVO extends PageParam {
    private Long recordId;
    private Long studentId;
    private Integer status;
    private String keyword;
}
