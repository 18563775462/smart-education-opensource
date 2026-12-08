package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduStudentQualityPageReqVO extends PageParam {
    private Long studentId;
    private Long schoolYearId;
    private Long semesterId;
    private Long gradeId;
    private Long classId;
    private Integer evaluationType;
    private Integer status;
    private String keyword;
}
