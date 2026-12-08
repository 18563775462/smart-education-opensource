package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class EduMobileHomeworkSubmitReqVO {
    @NotNull private Long homeworkId;
    @Size(max = 20000) private String content;
    private List<EduMobileHomeworkSaveReqVO.Attachment> attachments;
    /** 客观题逐题作答；主观题仍由教师人工批改。 */
    @Size(max = 50) @Valid private List<Answer> answers;

    public record Answer(@NotNull Long homeworkQuestionId, @Size(max = 5000) String answer) {}
}
