package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychWarningHandleLogDO;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class EduPsychWarningRespVO {
    private Long id;
    private Long studentId;
    private String studentName;
    private String studentNo;
    private Integer sourceType;
    private Long sourceId;
    private Integer warningLevel;
    private String warningReason;
    private Integer warningStatus;
    private Long followUserId;
    private LocalDateTime followTime;
    private LocalDateTime closeTime;
    private List<EduPsychWarningHandleLogDO> handleLogs;
}
