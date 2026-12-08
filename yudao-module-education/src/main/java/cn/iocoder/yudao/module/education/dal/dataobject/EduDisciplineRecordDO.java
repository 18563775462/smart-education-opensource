package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName("edu_discipline_record")
@KeySequence("edu_discipline_record_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduDisciplineRecordDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long studentId;
    private Long gradeId;
    private Long classId;
    private String recordNo;
    private LocalDateTime occurTime;
    private Integer disciplineType;
    private Integer disciplineLevel;
    private String incidentTitle;
    private String incidentContent;
    private String processResult;
    private Boolean rectificationRequired;
    private Integer reviewStatus;
    private Long reviewUserId;
    private LocalDateTime reviewTime;
    private String reviewRemark;
    private Integer archiveStatus;
    private String remark;
}
