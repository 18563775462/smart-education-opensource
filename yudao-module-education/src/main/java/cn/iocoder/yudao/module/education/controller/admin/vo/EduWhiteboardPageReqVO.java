package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardPageReqVO extends PageParam {
    private String keyword;
    private Long academicYearId;
    private Integer semester;
    private Long campusId;
    private Long gradeId;
    private Long classId;
    private Long subjectId;
    private Integer whiteboardType;
    private Integer status;
}
