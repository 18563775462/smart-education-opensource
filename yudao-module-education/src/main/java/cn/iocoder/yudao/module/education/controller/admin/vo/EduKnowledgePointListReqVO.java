package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

@Data
public class EduKnowledgePointListReqVO {
    private String keyword;
    private Long subjectId;
    private Long gradeId;
    private Integer semester;
    private Integer status;
}
