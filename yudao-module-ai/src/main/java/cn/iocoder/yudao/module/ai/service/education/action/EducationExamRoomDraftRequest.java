package cn.iocoder.yudao.module.ai.service.education.action;
import lombok.Data;
@Data public class EducationExamRoomDraftRequest {
    private Long examId; private String name; private String building; private Integer capacity; private Integer sort; private Integer status; private String remark;
}
