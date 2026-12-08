package cn.iocoder.yudao.module.education.dal.dataobject;

import lombok.Data;

import java.time.LocalDateTime;

/** 错题聚合中间结果，仅用于服务端汇总，不直接作为可编辑实体返回。 */
@Data
public class EduWrongQuestionGroupRow {
    private Long groupId;
    private Long wrongCount;
    private Long studentCount;
    private Long questionCount;
    private Long pendingCount;
    private LocalDateTime latestTime;
}
