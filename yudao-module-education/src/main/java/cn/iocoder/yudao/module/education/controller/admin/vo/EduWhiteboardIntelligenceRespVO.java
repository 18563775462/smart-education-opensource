package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class EduWhiteboardIntelligenceRespVO {
    private Long logId;
    private String action;
    private String capability;
    /** NEEDS_CONFIRMATION / COMPLETED */
    private String status;
    private String recognizedText;
    private Long subjectId;
    private Long gradeId;
    private Integer semester;
    private Integer confidence;
    private List<String> sourceElementIds;
    private List<KnowledgePoint> knowledgePoints;
    private List<Map<String, Object>> citations;
    private Map<String, Object> generatedSpec;

    public record KnowledgePoint(Long id, String name, String code) {}
}
