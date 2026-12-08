package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_parent_profile")
@KeySequence("edu_parent_profile_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduGuardianDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    /** 可选的家长端账号编号；不使用后台 system_users。 */
    private Long userId;
    @TableField("parent_name")
    private String name;
    private String mobile;
    @TableField("id_card_no")
    private String idNumber;
    private Integer relationType;
    private Integer status;
    private String remark;
}
