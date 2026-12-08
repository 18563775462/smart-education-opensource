package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class EduWhiteboardSessionReviewRespVO {
    private Long id;
    private Long sessionId;
    private Long whiteboardId;
    private Long operatorUserId;
    private String summary;
    private List<String> strengths;
    private List<String> risks;
    private List<String> suggestions;
    private EduWhiteboardInteractionStatsRespVO statistics;
    private List<Long> citationIds;
    private String runtimeVersion;
    private LocalDateTime generatedTime;
}
