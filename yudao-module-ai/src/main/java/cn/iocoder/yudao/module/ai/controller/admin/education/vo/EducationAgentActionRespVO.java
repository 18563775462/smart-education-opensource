package cn.iocoder.yudao.module.ai.controller.admin.education.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.LocalDateTime;
import java.time.LocalTime;

@Schema(description = "管理后台 - 智慧教育 Agent 操作草案 Response VO")
@Data
@AllArgsConstructor
public class EducationAgentActionRespVO {
    private Long id;
    private Long conversationId;
    private Long messageId;
    private String actionType;
    private Integer actionStatus;
    private LocalDateTime expiresAt;
    private LocalDateTime confirmTime;
    private Long resultId;
    private Long assignmentId;
    private Long campusId;
    private Long gradeId;
    private Long classId;
    private Long subjectId;
    private Long teacherId;
    private Integer weekDay;
    private Integer lessonNo;
    private LocalTime startTime;
    private LocalTime endTime;
    private Integer startWeek;
    private Integer endWeek;
    private Integer weekType;
    private String classroom;
    private String remark;
    private String preview;
    private String approvalId;
}
