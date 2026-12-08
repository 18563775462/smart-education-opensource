package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

/** 班级座位图主档。 */
@TableName("edu_seat_plan")
@KeySequence("edu_seat_plan_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduSeatPlanDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long semesterId;
    private Long gradeId;
    private Long classId;
    private String planName;
    private Integer versionNo;
    private Integer rowCount;
    private Integer colCount;
    private LocalDate effectiveDate;
    private Integer status;
    private String remark;
}
