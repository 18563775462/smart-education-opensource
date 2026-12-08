package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_psych_scale")
@KeySequence("edu_psych_scale_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduPsychScaleDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    @TableField("scale_name") private String name;
    @TableField("scale_code") private String code;
    private Integer scaleType;
    private Integer applicableStage;
    private String description;
    private Integer estimatedMinutes;
    private Integer questionCount;
    private String resultRuleJson;
    private Integer versionNo;
    private Integer status;
    private String remark;
}
