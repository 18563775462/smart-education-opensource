package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("edu_exam_question_record")
@KeySequence("edu_exam_question_record_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduExamQuestionRecordDO extends TenantBaseDO {
    @TableId private Long id;
    private Long recordRevision;
    private Long schoolId;
    private Long examId;
    private Long examSubjectId;
    private Long studentId;
    private Long gradeId;
    private Long classId;
    private Long subjectId;
    private Long questionId;
    private Long paperQuestionId;
    private String questionNo;
    private String studentAnswer;
    private String correctAnswer;
    @TableField("student_score") private BigDecimal score;
    private BigDecimal fullScore;
    @TableField("correct_flag") private Boolean isCorrect;
    @TableField("graded_time") private LocalDateTime answerTime;
    private Integer durationSeconds;
    private Boolean syncWrongQuestionFlag;
    private Integer reviewStatus;
    private Long reviewUserId;
    private LocalDateTime reviewTime;
    private String remark;
}
