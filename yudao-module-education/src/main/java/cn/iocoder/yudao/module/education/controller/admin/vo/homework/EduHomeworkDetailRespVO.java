package cn.iocoder.yudao.module.education.controller.admin.vo.homework;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduHomeworkDetailRespVO extends EduHomeworkPageRespVO {
    private String content;
    private List<Attachment> attachments;
    /** 关联的题库题目，含选题时冻结的题干与答案。 */
    private List<EduHomeworkQuestionRespVO> questions;

    public record Attachment(Long fileId, String fileName) { }
}
