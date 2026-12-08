package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

@TableName("edu_exam_score")
@KeySequence("edu_exam_score_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduExamScoreDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long examId;
    private Long examSubjectId;
    private Long subjectId;
    private Long studentId;
    @TableField(exist = false) private Long campusId;
    private Long gradeId;
    private Long classId;
    private BigDecimal objectiveScore;
    private BigDecimal subjectiveScore;
    @TableField("final_score") private BigDecimal score;
    @TableField(exist = false) private BigDecimal fullScore;
    @TableField(exist = false) private BigDecimal passScore;
    /** 0 正常，1 缺考，2 免考。 */
    @TableField(exist = false) private Integer scoreStatus;
    private Boolean absentFlag;
    private Integer reviewStatus;
    private Long reviewUserId;
    private java.time.LocalDateTime reviewTime;
    @TableField(exist = false) private Integer rankNo;
    @TableField(exist = false) private Integer rankTotal;
    @TableField(exist = false) private Integer gradeRankNo;
    @TableField(exist = false) private Integer gradeRankTotal;
    private String remark;

    @TableField(exist = false) private String studentNo;
    @TableField(exist = false) private String studentName;
    @TableField(exist = false) private String examName;
    @TableField(exist = false) private java.time.LocalDate examStartDate;
    @TableField(exist = false) private String subjectName;
}
