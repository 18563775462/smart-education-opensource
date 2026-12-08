package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** Agent V2 回传课堂建议；统计快照由 Java 服务端重新计算。 */
@Data
public class EduWhiteboardSessionReviewSaveReqVO {
    @NotNull private Long sessionId;
    @NotBlank @Size(max = 4000) private String summary;
    @Size(max = 8) private List<@NotBlank @Size(max = 500) String> strengths;
    @Size(max = 8) private List<@NotBlank @Size(max = 500) String> risks;
    @Size(max = 8) private List<@NotBlank @Size(max = 500) String> suggestions;
    @Valid @Size(max = 20) private List<Citation> citations;

    @Data
    public static class Citation {
        @NotNull private Long segmentId;
    }
}
