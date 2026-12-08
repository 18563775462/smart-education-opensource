package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduQuestionBankPageReqVO extends PageParam {
    private String keyword;
    private Long subjectId;
    private Long gradeId;
    private Integer bankType;
    private Integer status;
}
