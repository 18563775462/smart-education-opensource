package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class EduTreeholeCommentRespVO {
    private Long id;
    private String anonymousCode;
    private Boolean mine;
    private Boolean postAuthor;
    private String content;
    private LocalDateTime createTime;
}
