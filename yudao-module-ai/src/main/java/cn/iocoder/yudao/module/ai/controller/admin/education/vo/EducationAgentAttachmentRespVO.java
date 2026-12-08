package cn.iocoder.yudao.module.ai.controller.admin.education.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class EducationAgentAttachmentRespVO {

    private Long id;
    private String name;
    private String mimeType;
    private Long size;
    private String url;
    private String kind;
    private Boolean textExtracted;

}
