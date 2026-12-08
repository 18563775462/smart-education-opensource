package cn.iocoder.yudao.module.education.dal.dataobject;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("edu_subject_bias_report")
@KeySequence("edu_subject_bias_report_seq")
@Data
public class EduSubjectBiasReportDO {
    @TableId private Long id;
    private Long tenantId;
    private Long schoolId;
    private Long studentId;
    private Integer reportPeriodType;
    private String reportPeriodValue;
    private Long dominantSubjectId;
    private Long weakSubjectId;
    private Integer biasLevel;
    private BigDecimal scoreBiasIndex;
    private BigDecimal wrongBiasIndex;
    private BigDecimal accuracyBiasIndex;
    private String reportJson;
    private LocalDateTime generatedTime;
    @TableField(exist = false) private String studentName;
    @TableField(exist = false) private String studentNo;
    @TableField(exist = false) private String dominantSubjectName;
    @TableField(exist = false) private String weakSubjectName;
}
