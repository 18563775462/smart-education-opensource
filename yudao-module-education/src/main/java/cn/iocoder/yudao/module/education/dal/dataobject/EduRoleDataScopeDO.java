package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 角色的教育数据范围；目标编号为空时表示该层级由人员关系动态计算。 */
@TableName("edu_role_data_scope")
@KeySequence("edu_role_data_scope_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduRoleDataScopeDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long roleId;
    private Integer scopeType;
    private Long campusId;
    private Long gradeId;
    private Long classId;
    private Long subjectId;
}
