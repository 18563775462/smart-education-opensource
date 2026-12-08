package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Staff read projection; the server selects its metric scope, never the caller. */
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWrongQuestionViewPageReqVO extends PageParam {
    @Positive private Long studentId;
    @Positive private Long subjectId;
    @Positive private Long gradeId;
    @Positive private Long classId;
    @Positive private Long semesterId;
    @Positive private Long examId;
    private Integer masterStatus;
}
