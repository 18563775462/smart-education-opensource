package cn.iocoder.yudao.module.education.dal.dataobject;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@TableName("edu_psych_consultation_log")
@KeySequence("edu_psych_consultation_log_seq")
@Data
public class EduPsychConsultationLogDO {
    @TableId private Long id;
    private Long tenantId;
    private Long schoolId;
    private Long consultationId;
    private Long operatorUserId;
    private Integer beforeStatus;
    private Integer afterStatus;
    private Integer actionType;
    private String remark;
    private LocalDateTime operationTime;
}
