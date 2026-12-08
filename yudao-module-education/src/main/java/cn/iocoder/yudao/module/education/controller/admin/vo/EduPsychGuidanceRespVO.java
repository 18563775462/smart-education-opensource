package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychGuidanceAuditLogDO;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class EduPsychGuidanceRespVO {
    private Long id;
    private String title;
    private String topicCategory;
    private String content;
    private String summary;
    private String keywords;
    private String sourceName;
    private String sourceUrl;
    private Integer targetStage;
    private Integer versionNo;
    private Integer auditStatus;
    private String auditRemark;
    private Long auditorUserId;
    private LocalDateTime auditTime;
    private Integer publishStatus;
    private Long publishedByUserId;
    private LocalDateTime publishedTime;
    private Integer ragSyncStatus;
    private Long ragDocumentId;
    private LocalDateTime createTime;
    private List<EduPsychGuidanceAuditLogDO> auditLogs;
}
