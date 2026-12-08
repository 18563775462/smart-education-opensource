package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import cn.iocoder.yudao.module.education.controller.admin.vo.homework.EduHomeworkQuestionResultRespVO;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 教师查看作业提交时使用的受控视图。
 *
 * 不直接暴露持久化对象，避免把租户、逻辑删除等内部字段带到移动端；附件也在
 * 服务层按作业归属校验后组装，下载仍需经过受保护的文件接口。
 */
@Data
public class EduMobileHomeworkSubmissionRespVO {
    private Long id;
    private Long studentId;
    private String studentName;
    private String studentNo;
    private Long classId;
    private String className;
    /** 是否已提交；未提交的学生也会出现在教师端目标班级名单中。 */
    private Boolean submitted;
    private String content;
    private Integer status;
    private LocalDateTime submitTime;
    private Boolean lateFlag;
    private BigDecimal score;
    private String teacherComment;
    private List<EduMobileHomeworkRespVO.Attachment> attachments;
    private List<EduHomeworkQuestionResultRespVO> questionResults;
}
