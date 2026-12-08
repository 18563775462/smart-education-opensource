package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 单一聚合维度的错题汇总，不包含可编辑累计记录 ID。 */
@Data
public class EduWrongQuestionGroupRespVO {
    private String dimension;
    private Long groupId;
    private String groupName;
    private Long wrongCount;
    private Integer studentCount;
    private Integer questionCount;
    private Integer pendingCount;
    private LocalDateTime latestTime;
}
