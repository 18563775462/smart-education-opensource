package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 一次作业提交中每道题的作答与判分结果。 */
@TableName("edu_homework_question_record")
@KeySequence("edu_homework_question_record_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduHomeworkQuestionRecordDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long homeworkId;
    private Long submissionId;
    private Long homeworkQuestionId;
    private Long questionId;
    private Long studentId;
    private String studentAnswer;
    private String correctAnswer;
    private Boolean correctFlag;
    private BigDecimal score;
    private BigDecimal fullScore;
    /** 0 待阅，1 已判分。 */
    private Integer reviewStatus;
    private LocalDateTime gradedTime;
}
