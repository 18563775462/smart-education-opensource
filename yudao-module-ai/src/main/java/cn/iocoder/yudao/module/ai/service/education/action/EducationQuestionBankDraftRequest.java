package cn.iocoder.yudao.module.ai.service.education.action;
import lombok.Data;
@Data public class EducationQuestionBankDraftRequest {
    private String name; private Long subjectId; private Long gradeId; private Integer bankType; private Integer status; private String remark;
}
