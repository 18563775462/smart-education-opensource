package cn.iocoder.yudao.module.education.dal.dataobject;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@TableName("edu_psych_scale_option")
@KeySequence("edu_psych_scale_option_seq")
@Data
public class EduPsychScaleOptionDO {
    @TableId private Long id;
    private Long tenantId;
    private Long schoolId;
    private Long questionId;
    private String optionLabel;
    private String optionContent;
    private BigDecimal scoreValue;
    private Integer sort;
}
