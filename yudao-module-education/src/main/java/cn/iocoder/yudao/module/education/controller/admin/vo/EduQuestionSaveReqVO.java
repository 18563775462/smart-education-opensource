package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;

@Data
public class EduQuestionSaveReqVO {
    private Long id;
    @NotNull private Long bankId;
    @NotNull @Min(1) @Max(7) private Integer questionType;
    @NotNull @Min(1) @Max(3) private Integer difficultyLevel;
    @NotBlank @Size(max = 20000) private String stem;
    @Size(max = 20000) private String optionsJson;
    @NotBlank @Size(max = 10000) private String answer;
    @Size(max = 20000) private String analysis;
    @NotNull @DecimalMin("0.01") private BigDecimal defaultScore;
    @Min(1) @Max(4) private Integer sourceType;
    @Size(max = 255) private String sourceName;
    @Size(max = 500) private String tags;
    @NotNull @Min(0) @Max(1) private Integer status;
    private List<Long> knowledgePointIds;
    @Valid private List<EduQuestionKnowledgeReqVO> knowledgePoints;
    @Valid private List<EduQuestionAttachmentReqVO> attachments;

    @AssertTrue(message = "至少关联一个知识点")
    public boolean isKnowledgePointValid() {
        return knowledgePoints != null && !knowledgePoints.isEmpty()
                || knowledgePointIds != null && !knowledgePointIds.isEmpty();
    }
}
