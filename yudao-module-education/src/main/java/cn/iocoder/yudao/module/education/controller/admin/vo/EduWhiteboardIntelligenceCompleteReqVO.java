package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;
import java.util.Map;

/** Agent V2 完成生成后回写的受控结果。 */
@Data
public class EduWhiteboardIntelligenceCompleteReqVO {
    @NotNull private Long whiteboardId;
    @NotNull private Integer pageNo;
    @NotEmpty @Size(max = 100) private List<@NotBlank String> elementIds;
    @NotBlank @Size(max = 64) private String action;
    @NotBlank @Size(max = 64) private String capability;
    @Size(max = 4000) private String recognizedText;
    @NotNull private Map<String, Object> generatedSpec;
    private List<Long> knowledgePointIds;
    private List<Long> citationIds;
    private Integer confidence;
}
