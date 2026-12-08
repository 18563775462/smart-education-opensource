package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import cn.iocoder.yudao.module.education.controller.admin.vo.homework.EduHomeworkQuestionRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.homework.EduHomeworkQuestionResultRespVO;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class EduMobileHomeworkRespVO {
    private Long id;
    private Long subjectId;
    private String subjectName;
    private Long teacherId;
    private String teacherName;
    private String title;
    private String content;
    private LocalDateTime deadline;
    private Boolean allowLate;
    private BigDecimal fullScore;
    private Integer status;
    private LocalDateTime publishTime;
    private List<Long> classIds;
    private List<String> classNames;
    private Integer targetStudentCount;
    private List<Attachment> attachments;
    private List<EduHomeworkQuestionRespVO> questions;
    private Submission submission;
    private Integer submittedCount;
    private Integer gradedCount;

    public record Attachment(Long fileId, String fileName) {}
    public record Submission(Long id, String content, Integer status, LocalDateTime submitTime,
                             Boolean lateFlag, BigDecimal score, String teacherComment,
                             List<Attachment> attachments,
                             List<EduHomeworkQuestionResultRespVO> questionResults) {}
}
