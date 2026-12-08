package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class EduDisciplineRecordSaveReqVO {
    private Long id;
    private String recordNo;
    @NotNull private Long studentId;
    @NotNull private LocalDateTime occurTime;
    @NotNull @Min(1) @Max(20) private Integer disciplineType;
    @NotNull @Min(1) @Max(4) private Integer disciplineLevel;
    @NotBlank @Size(max = 100) private String incidentTitle;
    @NotBlank @Size(max = 10000) private String incidentContent;
    @Size(max = 500) private String processResult;
    @NotNull private Boolean rectificationRequired;
    @Size(max = 500) private String remark;
}
