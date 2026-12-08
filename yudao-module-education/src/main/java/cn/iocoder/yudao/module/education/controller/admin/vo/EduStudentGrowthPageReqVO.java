package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduStudentGrowthPageReqVO extends PageParam {
    private Long studentId;
    private Long schoolYearId;
    private Long semesterId;
    private Long gradeId;
    private Long classId;
    private Integer recordType;
    private Integer reviewStatus;
    private String keyword;
    private LocalDate startDate;
    private LocalDate endDate;
}
