package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class EduMobileHomeworkSaveReqVO {
    private Long id;
    private Long semesterId;
    @NotNull private Long subjectId;
    @NotBlank @Size(max = 200) private String title;
    @NotBlank @Size(max = 20000) private String content;
    @NotNull @Future private LocalDateTime deadline;
    @NotNull private Boolean allowLate;
    /** 作业满分；不传时默认 100。 */
    @DecimalMin("0.01") private BigDecimal fullScore;
    /** 定时发布时间；为空表示立即发布。 */
    private LocalDateTime scheduledPublishTime;
    @NotEmpty private List<Long> classIds;
    private List<Attachment> attachments;
    /** 关联的题库题目；按数组顺序生成题号，留空表示纯文本作业。 */
    @Size(max = 50) @Valid private List<QuestionItem> questions;

    public record Attachment(@NotNull Long fileId, @NotBlank @Size(max = 255) String fileName) {}

    public record QuestionItem(@NotNull Long questionId, @Size(max = 32) String questionNo,
                               @DecimalMin("0.01") BigDecimal score) {}
}
