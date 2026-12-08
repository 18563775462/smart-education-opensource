package cn.iocoder.yudao.module.ai.dal.dataobject.education;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("ai_education_agent_attachment")
@KeySequence("ai_education_agent_attachment_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class AiEducationAgentAttachmentDO extends TenantBaseDO {

    public static final String KIND_IMAGE = "IMAGE";
    public static final String KIND_DOCUMENT = "DOCUMENT";

    @TableId
    private Long id;
    private Long userId;
    private Long conversationId;
    private Long messageId;
    private String name;
    private String mimeType;
    private Long size;
    private Long fileId;
    private String url;
    private String kind;
    private String extractedText;
    private Integer status;

}
