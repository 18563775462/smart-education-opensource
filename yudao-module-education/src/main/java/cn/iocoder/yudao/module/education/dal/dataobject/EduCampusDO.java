package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_campus")
@KeySequence("edu_campus_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduCampusDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    @TableField("campus_name")
    private String name;
    @TableField("campus_code")
    private String code;
    private String address;
    @TableField(exist = false)
    private Long principalEmployeeId;
    @TableField(exist = false)
    private Integer sort;
    private Integer status;
    private String remark;
}
