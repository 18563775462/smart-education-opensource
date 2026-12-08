package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

/** 学校作息方案；具体节次和起止时间保存在明细表。 */
@TableName("edu_rest_schedule")
@KeySequence("edu_rest_schedule_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduRestScheduleDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long semesterId;
    private String scheduleName;
    /** 1=夏季，2=冬季，3=春秋季。 */
    private Integer scheduleType;
    private LocalDate effectiveStartDate;
    private LocalDate effectiveEndDate;
    private Integer status;
    private String remark;
}
