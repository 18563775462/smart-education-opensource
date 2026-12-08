package cn.iocoder.yudao.module.education.controller.admin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - 升学档案保存 Request VO")
@Data
public class EduEnrollmentArchiveSaveReqVO {
    private Long id;
    @NotNull(message = "学生不能为空")
    private Long studentId;
    /** 1=小学，2=初中，3=高中。 */
    private Integer currentStage;
    private String overallSummary;
    @NotNull(message = "状态不能为空")
    private Integer status;
    private String remark;
}
