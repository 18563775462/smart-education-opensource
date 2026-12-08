package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_question_attachment")
@KeySequence("edu_question_attachment_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduQuestionAttachmentDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long questionId;
    private String name;
    private String url;
    private String type;
    private Long size;
}
