package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class EduStudentGrowthSaveReqVO {
    private Long id;
    @NotNull private Long studentId;
    private Long schoolYearId;
    private Long semesterId;
    @NotNull @Min(1) @Max(6) private Integer recordType;
    @NotBlank @Size(max = 150) private String recordTitle;
    @NotBlank @Size(max = 20000) private String recordContent;
    @NotNull private LocalDate recordDate;
    @Size(max = 150) private String organizationName;
    @Size(max = 100) private String roleName;
    @DecimalMin("0.00") private BigDecimal durationHours;
    @DecimalMin("0.00") private BigDecimal scoreValue;
    @Size(max = 100) private String certificateNo;
    @Size(max = 20) private List<Long> evidenceFileIds = new ArrayList<>();
    @NotNull @Min(0) @Max(2) private Integer visibilityScope;
}
