package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName("edu_psych_guidance_content")
@KeySequence("edu_psych_guidance_content_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduPsychGuidanceDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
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
}
