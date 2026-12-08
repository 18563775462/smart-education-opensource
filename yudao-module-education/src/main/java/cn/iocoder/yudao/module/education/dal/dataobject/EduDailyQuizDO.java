package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.LocalDateTime;

@TableName("edu_daily_quiz")
@KeySequence("edu_daily_quiz_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduDailyQuizDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long studentId;
    private Long gradeId;
    private LocalDate quizDate;
    private Integer questionCount;
    private Integer answeredCount;
    private Integer correctCount;
    private Integer aiQuestionCount;
    /** 0 进行中，1 已完成。 */
    private Integer status;
    private LocalDateTime completedTime;
}
