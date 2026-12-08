package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("edu_homework_submission")
@KeySequence("edu_homework_submission_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduHomeworkSubmissionDO extends TenantBaseDO {
    @TableId private Long id;
    private Long homeworkId;
    private Long studentId;
    private String content;
    /** 1 已提交，2 已批改。 */
    private Integer status;
    private LocalDateTime submitTime;
    private Boolean lateFlag;
    private BigDecimal score;
    private String teacherComment;
    private Long gradedByUserId;
    private LocalDateTime gradedTime;
}
