package cn.iocoder.yudao.module.ai.controller.admin.education.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 后续 Web/移动端共用的 Agent 身份与能力协商响应。 */
@Data
public class EducationAgentIdentityRespVO {
    /** 仅由后端登录身份生成，供V2稳定检查点命名空间使用。 */
    private Long userId;
    private String audience;
    private String agentCode;
    private Long studentId;
    private Long guardianId;
    private List<Long> childStudentIds;
    private List<String> allowedTools;
    /** V2 权威白名单，空列表也表示已计算的授权结果。 */
    private Boolean toolAllowlistEnforced;
    private Boolean multimodalEnabled;
    /** 当前账号昵称，用于自我介绍；不代表任何额外权限。 */
    private String displayName;
    /** 后台角色编码与名称，仅用于向本人说明账号角色。 */
    private List<String> roleCodes;
    private List<String> roleNames;
    /** 是否系统管理员，仅由服务端角色关系计算。 */
    private Boolean admin;
    /** 是否绑定有效教师档案。 */
    private Boolean teacher;
    private String teacherNo;
    private String professionalTitle;
    private List<String> subjectNames;
    private List<String> classNames;
    /** 服务端按有效任课/班主任关系和当前学年计算出的当前任教上下文。 */
    private List<TeachingContext> teachingContexts;
    /** 优先用于默认回答与检索的上下文（班主任优先，其次任课班级）。 */
    private TeachingContext defaultTeachingContext;

    public EducationAgentIdentityRespVO(String audience, String agentCode, Long studentId, Long guardianId,
            List<Long> childStudentIds, List<String> allowedTools, Boolean multimodalEnabled) {
        this.audience = audience;
        this.agentCode = agentCode;
        this.studentId = studentId;
        this.guardianId = guardianId;
        this.childStudentIds = childStudentIds;
        this.allowedTools = allowedTools;
        this.multimodalEnabled = multimodalEnabled;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TeachingContext {
        private Long subjectId;
        private String subjectName;
        private Long gradeId;
        private String gradeName;
        private Long classId;
        private String className;
        /** HEAD_TEACHER 班主任；SUBJECT_TEACHER 任课教师。 */
        private String roleType;
    }
}
