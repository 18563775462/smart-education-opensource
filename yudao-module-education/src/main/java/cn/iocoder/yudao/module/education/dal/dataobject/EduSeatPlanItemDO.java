package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 座位图中的一个座位；空座位不保存记录。 */
@TableName("edu_seat_plan_item")
@KeySequence("edu_seat_plan_item_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduSeatPlanItemDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long seatPlanId;
    private Long studentId;
    private String seatNo;
    private Integer rowNo;
    private Integer colNo;
    private String groupName;
    private Integer status;
    private String remark;
}
