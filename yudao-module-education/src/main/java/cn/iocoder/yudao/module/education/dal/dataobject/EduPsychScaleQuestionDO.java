package cn.iocoder.yudao.module.education.dal.dataobject;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@TableName("edu_psych_scale_question")
@KeySequence("edu_psych_scale_question_seq")
@Data
public class EduPsychScaleQuestionDO {
    @TableId private Long id;
    private Long tenantId;
    private Long schoolId;
    private Long scaleId;
    private Integer questionNo;
    private String questionTitle;
    private Integer questionType;
    private String dimensionCode;
    private Boolean requiredFlag;
    private Integer sort;
}
