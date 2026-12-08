package cn.iocoder.yudao.module.education.dal.dataobject;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;
import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 学生作业提交表
 * 
 * @author education-team
 */
@TableName("edu_assignment_submission")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduAssignmentSubmissionDO extends TenantBaseDO {

    @Schema(description = "提交编号" + "")
    @NotNull(message = "提交编号不能为空")
    private Long id;

    @Schema(description = "作业 ID" + "")
    @NotNull(message = "作业 ID 不能为空")
    private Long assignmentId;

    @Schema(description = "学生档案 ID" + "")
    @NotNull(message = "学生档案 ID 不能为空")
    private Long studentId;

    @Schema(description = "学生账号 ID（实际提交人）" + "")
    @NotNull(message = "学生账号 ID 不能为空")
    private Long completedByUserId;

    @Schema(description = "内容 JSON: attachments[] + text_answers[]")
    private String contentJson;

    @Schema(description = "提交时间" + "")
    @NotNull(message = "提交时间不能为空")
    private LocalDateTime submitTime;

    @Schema(description = "是否补交" + "", defaultValue = "0")
    @NotNull(message = "是否补交不能为空")
    private Boolean isLate = false;

    @Schema(description = "批改状态：0 未批改 1 待教师批改 2 AI 预批改 3 已完成" + "", defaultValue = "0")
    @NotNull(message = "批改状态不能为空")
    private Integer gradeStatus = 0;

    @Schema(description = "得分")
    private BigDecimal score;

    @Schema(description = "反馈/评语" + "", maxLength = 2000)
    private String feedback;

    @Schema(description = "教师更新时间" + "")
    private LocalDateTime updatedByTeacherAt;

    @Schema(description = "版本号（用于并发控制）" + "", defaultValue = "1")
    @NotNull(message = "版本号不能为空")
    private Integer version = 1;

}
