package cn.iocoder.yudao.module.ai.service.education.action;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/** Agent V2 的学生本人成长记录草案；故意不包含 studentId。 */
@Data
public class EducationStudentGrowthDraftRequest {
    /** 仅允许 3实践活动、4志愿服务、6学生反思。 */
    @NotNull @Min(3) @Max(6) private Integer recordType;
    @NotBlank @Size(max = 150) private String recordTitle;
    @NotBlank @Size(max = 5000) private String recordContent;
    @NotNull private LocalDate recordDate;
    @NotNull @Min(0) @Max(1) private Integer visibilityScope;
}
