package cn.iocoder.yudao.module.education.dal.dataobject;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@TableName("edu_psych_assessment_answer")
@KeySequence("edu_psych_assessment_answer_seq")
@Data
public class EduPsychAssessmentAnswerDO {
    @TableId private Long id;
    private Long tenantId;
    private Long schoolId;
    private Long assessmentId;
    private Long questionId;
    private Long optionId;
    private BigDecimal scoreValue;
}
