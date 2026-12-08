package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduQuestionPageReqVO extends PageParam {
    private String keyword;
    @NotNull(message = "题库不能为空")
    private Long bankId;
    private Long subjectId;
    private Long gradeId;
    private Long knowledgePointId;
    private Integer questionType;
    private Integer difficultyLevel;
    private Integer auditStatus;
    private Integer status;
    private String creator;
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime[] createTime;
}
