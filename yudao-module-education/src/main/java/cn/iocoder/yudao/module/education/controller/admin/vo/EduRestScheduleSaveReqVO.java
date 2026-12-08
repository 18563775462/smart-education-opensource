package cn.iocoder.yudao.module.education.controller.admin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@Schema(description = "管理后台 - 作息方案保存 Request VO")
@Data
public class EduRestScheduleSaveReqVO {
    private Long id;
    @NotNull(message = "学期不能为空")
    private Long semesterId;
    @NotBlank(message = "作息名称不能为空")
    private String scheduleName;
    /** 1=夏季，2=冬季，3=春秋季。 */
    private Integer scheduleType;
    private LocalDate effectiveStartDate;
    private LocalDate effectiveEndDate;
    @NotNull(message = "状态不能为空")
    private Integer status;
    private String remark;
    @Valid
    private List<Item> items;

    @Schema(description = "作息时段")
    @Data
    public static class Item {
        @NotBlank(message = "时段名称不能为空")
        private String periodName;
        /** 1=课程，2=早读，3=课间，4=午休，5=晚自习，9=其他。 */
        private Integer periodType;
        private LocalTime startTime;
        private LocalTime endTime;
        private Integer sort;
        private String remark;
    }
}
