package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_question_version")
@KeySequence("edu_question_version_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduQuestionVersionDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long questionId;
    private Integer versionNo;
    private String snapshotJson;
    private Long operatorUserId;
    private String changeSummary;

    @TableField(exist = false) private String operatorName;
}
