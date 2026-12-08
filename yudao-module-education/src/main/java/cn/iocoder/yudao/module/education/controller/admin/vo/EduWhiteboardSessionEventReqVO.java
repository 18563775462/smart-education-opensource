package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduWhiteboardSessionEventReqVO {
    @NotNull private Long sessionId;
    @NotBlank @Pattern(regexp = "PAGE_CHANGE|STROKE|QUESTION|CONTROL") private String eventType;
    @NotBlank @Size(max = 100_000) private String payloadJson;
}
