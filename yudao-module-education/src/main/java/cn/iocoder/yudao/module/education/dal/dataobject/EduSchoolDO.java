package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_school")
@KeySequence("edu_school_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduSchoolDO extends TenantBaseDO {
    @TableId
    private Long id;
    private String schoolName;
    private String schoolCode;
    private Integer status;
}
