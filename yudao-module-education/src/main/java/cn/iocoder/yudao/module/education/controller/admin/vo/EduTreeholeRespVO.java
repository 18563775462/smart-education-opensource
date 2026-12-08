package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class EduTreeholeRespVO {
    private Long id;
    private String anonymousCode;
    private Boolean mine;
    private String category;
    private String content;
    private Integer shareMode;
    private Boolean visible;
    private Boolean allowComment;
    private Integer commentCount;
    private List<Media> media;
    private LocalDateTime postedTime;

    @Data
    public static class Media {
        private Long id;
        private Integer mediaType;
        private String fileName;
        private String mimeType;
        private Long size;
        private String accessPath;
    }
}
