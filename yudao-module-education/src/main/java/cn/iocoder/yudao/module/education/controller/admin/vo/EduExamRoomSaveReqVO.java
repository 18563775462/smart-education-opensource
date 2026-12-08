package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@Data
public class EduExamRoomSaveReqVO {
    private Long id;
    @NotNull(message = "考试不能为空") private Long examId;
    @NotBlank(message = "考场名称不能为空") private String name;
    private String building;
    @NotNull(message = "考场容量不能为空") @Min(value = 1, message = "考场容量至少为 1") private Integer capacity;
    private Integer sort;
    @NotNull(message = "状态不能为空") private Integer status;
    private String remark;
}
