package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 临时调课申请；审批通过只影响指定日期，不重写周课表。 */
@TableName("edu_timetable_adjust")
@KeySequence("edu_timetable_adjust_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduTimetableAdjustDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long classId;
    private Long semesterId;
    private Long sourceTimetableItemId;
    /** 1=调课，2=代课，3=停课。 */
    private Integer adjustType;
    private LocalDate sourceDate;
    private LocalDate targetDate;
    private Integer sourceLessonNo;
    private Integer targetLessonNo;
    private Long sourceTeacherId;
    private Long targetTeacherId;
    private String reason;
    private Long applyUserId;
    /** 0=待审批，1=已通过，2=已驳回，3=已取消。 */
    private Integer approveStatus;
    private Long approveUserId;
    private LocalDateTime approveTime;
    private String processInstanceId;
    private String remark;
}
