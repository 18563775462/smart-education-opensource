package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalTime;

/** 作息方案中的一个时段，如早读、第 1 节课、午休。 */
@TableName("edu_rest_schedule_item")
@KeySequence("edu_rest_schedule_item_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduRestScheduleItemDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long restScheduleId;
    private String periodName;
    /** 1=课程，2=早读，3=课间，4=午休，5=晚自习，9=其他。 */
    private Integer periodType;
    private LocalTime startTime;
    private LocalTime endTime;
    private Integer sort;
    private String remark;
}
