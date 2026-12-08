package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_subject")
@KeySequence("edu_subject_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduSubjectDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    @TableField("subject_name")
    private String name;
    @TableField("subject_code")
    private String code;
    private Integer stage;
    private Integer sort;
    private Integer status;
    private String remark;
}
