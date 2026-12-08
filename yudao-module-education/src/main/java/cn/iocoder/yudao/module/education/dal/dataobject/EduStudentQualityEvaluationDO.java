package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("edu_student_quality_evaluation")
@KeySequence("edu_student_quality_evaluation_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduStudentQualityEvaluationDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long studentId;
    private Long schoolYearId;
    private Long semesterId;
    private Long gradeId;
    private Long classId;
    private String evaluationName;
    private Integer evaluationType;
    private Long evaluatorUserId;
    private String dimensionScoresJson;
    private BigDecimal totalScore;
    private String evaluationLevel;
    private String strengths;
    private String improvementAdvice;
    private Integer status;
    private Long reviewerUserId;
    private LocalDateTime reviewTime;
    private String reviewRemark;
}
