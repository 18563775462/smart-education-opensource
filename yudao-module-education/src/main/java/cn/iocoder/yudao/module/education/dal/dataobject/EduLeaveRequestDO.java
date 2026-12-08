package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** 学生请假申请。学生本人或绑定家长提交，班主任或任课教师审批。 */
@TableName("edu_leave_request")
@KeySequence("edu_leave_request_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduLeaveRequestDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long campusId;
    private Long gradeId;
    private Long classId;
    private Long studentId;
    private Long applicantUserId;
    /** 1 学生本人，2 家长 */
    private Integer applicantRole;
    /** 1 病假，2 事假，3 其他 */
    private Integer leaveType;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private String reason;
    /** 0 待审批，1 已通过，2 已驳回，3 已取消 */
    private Integer status;
    private Long approverUserId;
    private LocalDateTime approveTime;
    private String approveRemark;
}
