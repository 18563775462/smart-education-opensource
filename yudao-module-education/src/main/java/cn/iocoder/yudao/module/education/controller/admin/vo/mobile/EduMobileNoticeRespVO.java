package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 移动端班级通知；附件只暴露文件编号和名称，读取仍须经过业务权限校验。 */
@Data
public class EduMobileNoticeRespVO {
    private Long id;
    private String title;
    private String content;
    private Integer status;
    private LocalDateTime publishTime;
    private List<Long> classIds;
    private List<String> classNames;
    /** 实际接收通知的学生与已绑定家长账号数（去重）。 */
    private Integer recipientCount;
    private List<EduMobileHomeworkRespVO.Attachment> attachments;
}
