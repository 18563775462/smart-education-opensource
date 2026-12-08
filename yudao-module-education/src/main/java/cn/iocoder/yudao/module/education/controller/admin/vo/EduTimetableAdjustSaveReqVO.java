package cn.iocoder.yudao.module.education.controller.admin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;

@Schema(description = "管理后台 - 临时调课申请保存 Request VO")
@Data
public class EduTimetableAdjustSaveReqVO {
    private Long id;
    @NotNull(message = "班级不能为空")
    private Long classId;
    private Long semesterId;
    private Long sourceTimetableItemId;
    /** 1=调课，2=代课，3=停课。 */
    @NotNull(message = "调课类型不能为空")
    private Integer adjustType;
    private LocalDate sourceDate;
    @NotNull(message = "目标日期不能为空")
    private LocalDate targetDate;
    private Integer sourceLessonNo;
    @NotNull(message = "目标节次不能为空")
    private Integer targetLessonNo;
    private Long sourceTeacherId;
    private Long targetTeacherId;
    @NotBlank(message = "调课原因不能为空")
    private String reason;
    private String remark;
}
