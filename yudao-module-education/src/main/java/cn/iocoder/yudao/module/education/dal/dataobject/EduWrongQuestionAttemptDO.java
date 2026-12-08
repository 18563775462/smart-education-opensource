package cn.iocoder.yudao.module.education.dal.dataobject;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@TableName("edu_wrong_question_attempt")
@KeySequence("edu_wrong_question_attempt_seq")
@Data
public class EduWrongQuestionAttemptDO {
    @TableId private Long id;
    private Long tenantId;
    private Long schoolId;
    private Long wrongQuestionId;
    private Long studentId;
    private Integer sourceType;
    private Long sourceId;
    private String answerResult;
    private Boolean correctFlag;
    private LocalDateTime attemptTime;
    private Integer durationSeconds;
}
