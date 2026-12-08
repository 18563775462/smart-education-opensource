package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduTreeholeCommentCreateReqVO {
    @NotNull private Long postId;
    @NotBlank @Size(max = 1000) private String content;
}
