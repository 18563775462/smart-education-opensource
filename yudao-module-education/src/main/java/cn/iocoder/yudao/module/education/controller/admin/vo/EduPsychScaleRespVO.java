package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class EduPsychScaleRespVO {
    private Long id;
    private String name;
    private String code;
    private Integer scaleType;
    private Integer applicableStage;
    private String description;
    private Integer estimatedMinutes;
    private Integer questionCount;
    private Integer versionNo;
    private Integer status;
    private String remark;
    private LocalDateTime createTime;
    private List<Question> questions;
    private List<EduPsychScaleSaveReqVO.ResultRule> resultRules;

    @Data
    public static class Question {
        private Long id;
        private Integer questionNo;
        private String title;
        private Integer type;
        private String dimensionCode;
        private Boolean required;
        private List<Option> options;
    }

    @Data
    public static class Option {
        private Long id;
        private String label;
        private String content;
        private java.math.BigDecimal score;
    }
}
