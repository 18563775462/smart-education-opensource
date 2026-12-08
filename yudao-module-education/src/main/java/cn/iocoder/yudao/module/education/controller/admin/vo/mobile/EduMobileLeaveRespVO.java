package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Schema(description = "移动端 - 请假记录 Response VO")
@Data
public class EduMobileLeaveRespVO {
    private Long id;
    private Long studentId;
    private String studentName;
    private Long classId;
    private String className;
    /** 1 学生本人，2 家长 */
    private Integer applicantRole;
    /** 1 病假，2 事假，3 其他 */
    private Integer leaveType;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private String reason;
    /** 0 待审批，1 已通过，2 已驳回，3 已取消 */
    private Integer status;
    private LocalDateTime approveTime;
    private String approveRemark;
    private LocalDateTime createTime;
}
