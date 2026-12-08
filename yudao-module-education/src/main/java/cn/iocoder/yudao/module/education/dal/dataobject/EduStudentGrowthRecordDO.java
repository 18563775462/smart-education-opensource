package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@TableName("edu_student_growth_record")
@KeySequence("edu_student_growth_record_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduStudentGrowthRecordDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long studentId;
    private Long schoolYearId;
    private Long semesterId;
    private Long gradeId;
    private Long classId;
    private Integer recordType;
    private String recordTitle;
    private String recordContent;
    private LocalDate recordDate;
    private String organizationName;
    private String roleName;
    private BigDecimal durationHours;
    private BigDecimal scoreValue;
    private String certificateNo;
    private String evidenceJson;
    private Integer visibilityScope;
    private Integer reviewStatus;
    private Long reviewerUserId;
    private LocalDateTime reviewTime;
    private String reviewRemark;
    private Integer sourceType;
    private Long sourceId;
}
