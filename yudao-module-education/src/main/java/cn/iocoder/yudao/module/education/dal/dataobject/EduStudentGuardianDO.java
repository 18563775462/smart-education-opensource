package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_student_guardian")
@KeySequence("edu_student_guardian_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduStudentGuardianDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long studentId;
    @TableField("parent_id")
    private Long guardianId;
    @TableField("relation_type")
    private String relationship;
    @TableField("primary_flag")
    private Boolean primaryGuardian;
    private Integer bindStatus;
    private String remark;
}
