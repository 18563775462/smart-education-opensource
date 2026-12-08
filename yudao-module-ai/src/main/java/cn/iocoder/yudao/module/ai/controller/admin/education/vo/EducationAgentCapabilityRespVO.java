package cn.iocoder.yudao.module.ai.controller.admin.education.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

@Data
@AllArgsConstructor
public class EducationAgentCapabilityRespVO {
    private Boolean multiAgentEnabled;
    private String vectorStore;
    private Boolean vectorReady;
    private Integer knowledgeBaseCount;
    private Integer documentCount;
    private Integer segmentCount;
    private Integer vectorizedSegmentCount;
    private List<AgentItem> agents;
    private Boolean multimodalEnabled;
    private Integer maxAttachmentCount;
    private Integer maxAttachmentSizeMb;
    private List<ToolItem> tools;

    @Data
    @AllArgsConstructor
    public static class AgentItem {
        private String code;
        private String name;
        private String description;
    }

    @Data
    @AllArgsConstructor
    public static class ToolItem {
        private String code;
        private String name;
        private String description;
        private List<String> formats;
    }
}
