package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class EduWhiteboardVersionRespVO {
    private Long id;
    private Integer versionNo;
    private Integer pageCount;
    private Integer saveType;
    private String remark;
    private LocalDateTime createTime;
}
