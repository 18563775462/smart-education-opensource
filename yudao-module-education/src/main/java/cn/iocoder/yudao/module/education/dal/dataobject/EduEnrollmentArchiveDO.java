package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 学生升学档案主档，保存最近一次成绩与总览。 */
@TableName("edu_enrollment_archive")
@KeySequence("edu_enrollment_archive_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduEnrollmentArchiveDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long studentId;
    private String archiveNo;
    /** 1=小学，2=初中，3=高中。 */
    private Integer currentStage;
    private String overallSummary;
    private Long latestExamId;
    private BigDecimal latestTotalScore;
    private Integer latestGradeRank;
    private Integer latestClassRank;
    private Integer status;
    private String remark;
}
