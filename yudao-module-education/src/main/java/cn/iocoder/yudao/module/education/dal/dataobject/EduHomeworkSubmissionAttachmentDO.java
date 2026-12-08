package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_homework_submission_attachment")
@KeySequence("edu_homework_submission_attachment_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduHomeworkSubmissionAttachmentDO extends TenantBaseDO {
    @TableId private Long id;
    private Long submissionId;
    private Long fileId;
    private String fileName;
}
