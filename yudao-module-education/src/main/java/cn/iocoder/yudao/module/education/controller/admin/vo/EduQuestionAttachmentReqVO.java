package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduQuestionAttachmentReqVO {
    @NotBlank @Size(max = 255) private String name;
    @NotBlank @Size(max = 1000) private String url;
    @Size(max = 100) private String type;
    @NotNull private Long size;
}
