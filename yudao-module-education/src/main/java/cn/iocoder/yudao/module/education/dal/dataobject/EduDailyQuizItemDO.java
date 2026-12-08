package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName("edu_daily_quiz_item")
@KeySequence("edu_daily_quiz_item_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduDailyQuizItemDO extends TenantBaseDO {
    public static final int SOURCE_WRONG_BOOK = 1;
    public static final int SOURCE_KNOWLEDGE = 2;
    public static final int SOURCE_ONLINE_AI = 3;

    @TableId private Long id;
    private Long schoolId;
    private Long studentId;
    private Long quizId;
    private Integer seqNo;
    private Integer sourceType;
    private Long questionId;
    private Long subjectId;
    private String subjectName;
    private Integer questionType;
    private Integer difficultyLevel;
    private String stem;
    private String optionsJson;
    private String correctAnswer;
    private String analysis;
    private String knowledgePointNames;
    private String studentAnswer;
    private Boolean correctFlag;
    private LocalDateTime answeredTime;
    private Integer durationSeconds;
}
