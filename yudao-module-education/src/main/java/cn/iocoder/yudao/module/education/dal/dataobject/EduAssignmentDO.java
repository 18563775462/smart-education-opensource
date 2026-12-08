package cn.iocoder.yudao.module.education.dal.dataobject;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;
import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 日常作业发布表
 * 
 * @author education-team
 */
@TableName("edu_assignment")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduAssignmentDO extends TenantBaseDO {

    @Schema(description = "作业编号" + "")
    @NotNull(message = "作业编号不能为空")
    private Long id;

    @Schema(description = "学校编号" + "")
    @NotNull(message = "学校编号不能为空")
    private Long schoolId;

    @Schema(description = "教师 ID" + "")
    @NotNull(message = "教师 ID 不能为空")
    private Long teacherId;

    @Schema(description = "班级 ID（0 表示全校作业）" + "")
    @NotNull(message = "班级 ID 不能为空")
    private Long classId;

    @Schema(description = "学科 ID" + "")
    @NotNull(message = "学科 ID 不能为空")
    private Long subjectId;

    @Schema(description = "作业标题" + "", maxLength = 200)
    @NotBlank(message = "作业标题不能为空")
    private String title;

    @Schema(description = "作业描述/要求" + "")
    private String description;

    @Schema(description = "满分")
    @DecimalMin(value = "0.0", message = "满分必须大于等于 0")
    private BigDecimal fullScore = new BigDecimal("100");

    @Schema(description = "截止时间" + "")
    @NotNull(message = "截止时间不能为空")
    private LocalDateTime dueDate;

    @Schema(description = "是否启用自动批改" + "", defaultValue = "0")
    @NotNull(message = "是否启用自动批改不能为空")
    private Boolean autoGradingEnabled = false;

    @Schema(description = "状态：0 草稿 1 已发布 2 已截止" + "", defaultValue = "0")
    @NotNull(message = "状态不能为空")
    private Integer status = 0;

    @Schema(description = "发布版本号（用于追溯）" + "", defaultValue = "1")
    @NotNull(message = "发布版本号不能为空")
    private Integer version = 1;

    @Schema(description = "发布时间" + "")
    private LocalDateTime publishTime;

}
