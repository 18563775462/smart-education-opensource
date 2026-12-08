package cn.iocoder.yudao.module.ai.service.education.action;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** 学生本人发布树洞内容的 Agent V2 草案；服务端身份决定归属学生。 */
@Data
public class EducationTreeholeDraftRequest {
    @NotBlank @Size(max = 50) private String category;
    @NotBlank @Size(max = 5000) private String content;
    @NotNull @Min(1) @Max(2) private Integer shareMode;
    @Size(max = 9) private List<@NotNull Long> mediaFileIds;
}
