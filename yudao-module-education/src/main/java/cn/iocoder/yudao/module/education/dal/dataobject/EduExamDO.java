package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;

/** 一次考试的主档信息。 */
@TableName("edu_exam")
@KeySequence("edu_exam_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduExamDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long semesterId;
    private String code;
    @TableField("exam_name")
    private String name;
    /** 1=月考，2=期中，3=期末，4=模拟，5=其他。 */
    @TableField("exam_type")
    private Integer type;
    @TableField(exist = false)
    private Long academicYearId;
    @TableField(exist = false)
    private Integer semester;
    @TableField(exist = false)
    private Long campusId;
    private Long gradeId;
    private Long classId;
    private Long subjectId;
    @TableField(exist = false)
    private LocalDateTime startTime;
    @TableField(exist = false)
    private LocalDateTime endTime;
    private LocalDate startDate;
    private LocalDate endDate;
    private String organizer;
    private String remark;
    @TableField("publish_status")
    private Integer status;
    private Integer archiveStatus;

    @TableField(exist = false) private String academicYearName;
    @TableField(exist = false) private String campusName;
    @TableField(exist = false) private String gradeName;
    @TableField(exist = false) private String className;
    @TableField(exist = false) private String subjectName;
    @TableField(exist = false) private BigDecimal fullScore;
}
