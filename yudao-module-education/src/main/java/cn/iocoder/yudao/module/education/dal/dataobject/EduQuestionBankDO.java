package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_question_bank")
@KeySequence("edu_question_bank_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduQuestionBankDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    @TableField("bank_name") private String name;
    private Long subjectId;
    private Long gradeId;
    private Integer bankType;
    private Long ownerUserId;
    private Integer status;
    private String remark;

    @TableField(exist = false) private String subjectName;
    @TableField(exist = false) private String gradeName;
    @TableField(exist = false) private Long questionCount;
    @TableField(exist = false) private Boolean editable;
}
