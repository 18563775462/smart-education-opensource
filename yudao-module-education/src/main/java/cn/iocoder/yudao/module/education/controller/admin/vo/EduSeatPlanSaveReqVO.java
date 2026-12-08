package cn.iocoder.yudao.module.education.controller.admin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "管理后台 - 班级座位图保存 Request VO")
@Data
public class EduSeatPlanSaveReqVO {
    private Long id;
    @NotNull(message = "学期不能为空")
    private Long semesterId;
    @NotNull(message = "年级不能为空")
    private Long gradeId;
    @NotNull(message = "班级不能为空")
    private Long classId;
    @NotBlank(message = "座位图名称不能为空")
    private String planName;
    private Integer versionNo;
    @NotNull(message = "行数不能为空")
    @Min(value = 1, message = "行数至少为 1")
    @Max(value = 30, message = "行数不能超过 30")
    private Integer rowCount;
    @NotNull(message = "列数不能为空")
    @Min(value = 1, message = "列数至少为 1")
    @Max(value = 30, message = "列数不能超过 30")
    private Integer colCount;
    private LocalDate effectiveDate;
    @NotNull(message = "状态不能为空")
    private Integer status;
    private String remark;
    @Valid
    private List<Item> items;

    @Schema(description = "座位明细")
    @Data
    public static class Item {
        @NotNull(message = "学生不能为空")
        private Long studentId;
        @NotBlank(message = "座位号不能为空")
        private String seatNo;
        @NotNull(message = "行号不能为空")
        private Integer rowNo;
        @NotNull(message = "列号不能为空")
        private Integer colNo;
        private String groupName;
        private Integer status;
        private String remark;
    }
}
