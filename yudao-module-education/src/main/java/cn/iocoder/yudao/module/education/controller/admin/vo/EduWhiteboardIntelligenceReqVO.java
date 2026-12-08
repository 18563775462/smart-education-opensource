package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class EduWhiteboardIntelligenceReqVO {
    @NotNull
    private Long whiteboardId;
    @NotNull
    private Integer pageNo;
    @NotEmpty
    @Size(max = 100)
    private List<@NotBlank @Size(max = 80) String> elementIds;
    @NotBlank
    @Size(max = 64)
    private String action;
    @Size(max = 64)
    private String targetAction;
    /** 用户确认或修正后的识别文本，不作为权限依据。 */
    @Size(max = 4000)
    private String confirmedText;
    /** OCR 公式块的计算输入，完整选区原文保留在 confirmedText。 */
    @Size(max = 4000)
    private String formulaText;
}
