package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;

@Data
public class EduRoleDataScopeSaveReqVO {
    @NotNull private Long roleId;
    /** 允许传空数组以清除显式范围，清除后按人员关系安全收敛。 */
    @NotNull @Valid private List<ScopeItem> scopes;

    @Data
    public static class ScopeItem {
        @NotNull private Integer scopeType;
        private Long campusId;
        private Long gradeId;
        private Long classId;
        private Long subjectId;
    }
}
