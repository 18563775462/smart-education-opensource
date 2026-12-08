package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 学生课堂互动请求；学生身份、班级和课堂范围全部由服务端重新解析。 */
@Data
public class EduWhiteboardStudentEventReqVO {

    @NotNull
    private Long sessionId;

    @NotBlank
    @Pattern(regexp = "RAISE_HAND|ANSWER|STROKE")
    private String eventType;

    @Size(max = 64)
    private String questionId;

    @NotBlank
    @Size(max = 100_000)
    private String payloadJson;
}
