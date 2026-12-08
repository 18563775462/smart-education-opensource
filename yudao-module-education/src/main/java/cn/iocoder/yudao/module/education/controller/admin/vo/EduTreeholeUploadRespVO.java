package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class EduTreeholeUploadRespVO {
    private Long fileId;
    private Integer mediaType;
    private String fileName;
    private String mimeType;
    private Long size;
}
