package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName("edu_student_practice_attempt")
@KeySequence("edu_student_practice_attempt_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduStudentPracticeAttemptDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long studentId;
    private Long questionId;
    private Long subjectId;
    private Long gradeId;
    private String answerResult;
    private Boolean correctFlag;
    private Boolean autoJudged;
    private Integer durationSeconds;
    private LocalDateTime attemptTime;
}
