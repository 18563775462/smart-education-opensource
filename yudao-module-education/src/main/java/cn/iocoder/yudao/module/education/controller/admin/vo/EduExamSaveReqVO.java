package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

@Data
public class EduExamSaveReqVO {
    private Long id;
    @NotBlank(message = "考试编号不能为空") private String code;
    @NotBlank(message = "考试名称不能为空") private String name;
    @NotNull(message = "考试类型不能为空") private Integer type;
    @NotNull(message = "学年不能为空") private Long academicYearId;
    @NotNull(message = "学期不能为空") private Integer semester;
    @NotNull(message = "校区不能为空") private Long campusId;
    @NotNull(message = "年级不能为空") private Long gradeId;
    @NotNull(message = "班级不能为空") private Long classId;
    @NotNull(message = "科目不能为空") private Long subjectId;
    @NotNull(message = "考试开始时间不能为空") private LocalDateTime startTime;
    @NotNull(message = "考试结束时间不能为空") private LocalDateTime endTime;
    private String organizer;
    private String remark;
    @NotNull(message = "状态不能为空") private Integer status;
}
