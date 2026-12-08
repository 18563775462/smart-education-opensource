package cn.iocoder.yudao.module.education.dal.dataobject;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@TableName("edu_psych_warning")
@KeySequence("edu_psych_warning_seq")
@Data
public class EduPsychWarningDO {
    @TableId private Long id;
    private Long tenantId;
    private Long schoolId;
    private Long studentId;
    private Integer sourceType;
    private Long sourceId;
    private Integer warningLevel;
    private String warningReason;
    private Integer warningStatus;
    private Long followUserId;
    private LocalDateTime followTime;
    private LocalDateTime closeTime;
    @TableField(exist = false) private String studentName;
}
