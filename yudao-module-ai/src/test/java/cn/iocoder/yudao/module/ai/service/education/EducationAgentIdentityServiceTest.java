package cn.iocoder.yudao.module.ai.service.education;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.module.education.dal.dataobject.EduGuardianDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduGuardianMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentGuardianMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EducationAgentIdentityServiceTest {

    @Mock private EduStudentMapper studentMapper;
    @Mock private EduGuardianMapper guardianMapper;
    @Mock private EduStudentGuardianMapper relationMapper;
    @Mock private PermissionApi permissionApi;
    private EducationAgentIdentityService service;

    @BeforeEach
    void setUp() {
        service = new EducationAgentIdentityService();
        ReflectionTestUtils.setField(service, "studentMapper", studentMapper);
        ReflectionTestUtils.setField(service, "guardianMapper", guardianMapper);
        ReflectionTestUtils.setField(service, "studentGuardianMapper", relationMapper);
        ReflectionTestUtils.setField(service, "permissionApi", permissionApi);
        LoginUser loginUser = new LoginUser().setId(88L).setUserType(2).setTenantId(1L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(loginUser, null, java.util.List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void studentPersonaMustComeFromAccountBinding() {
        when(studentMapper.selectByUserId(88L)).thenReturn(new EduStudentDO().setId(101L).setUserId(88L));

        var identity = service.resolveCurrent();

        assertThat(identity.audience()).isEqualTo(EducationAgentIdentityService.Audience.STUDENT);
        assertThat(identity.studentId()).isEqualTo(101L);
        assertThat(service.allowedToolNames(identity)).contains("education_query_my_scores")
                .doesNotContain("education_query_students", "education_propose_score_batch_save");
        assertThat(service.allowedV2ToolNames(identity)).isEqualTo(service.allowedToolNames(identity));
    }

    @Test
    void staffV2ToolsFollowCurrentBusinessPermissions() {
        var identity = service.resolveCurrent();
        var granted = new HashSet<String>();
        when(permissionApi.getUserGrantedPermissions(88L)).thenReturn(granted);
        assertThat(service.allowedV2ToolNames(identity)).isEmpty();

        granted.addAll(Set.of("edu:agent:use", "edu:exam:score:query", "edu:base:class:query",
                "edu:analysis:question-bank:update"));
        var tools = service.allowedV2ToolNames(identity);

        assertThat(tools).contains("education_search_school_knowledge", "education_query_exam_scores",
                        "education_query_catalog", "education_propose_question_save")
                .doesNotContain("education_propose_score_batch_save", "education_propose_questions_batch_save",
                        "education_query_psych_assessments", "education_query_students", "education_query_my_scores");
        assertThat(service.allowedToolNames(identity)).isEmpty();
        granted.remove("edu:exam:score:query");
        assertThat(service.allowedV2ToolNames(identity)).doesNotContain("education_query_exam_scores");
    }

    @Test
    void parentMustNotAccessUnboundStudent() {
        when(guardianMapper.selectByUserId(88L)).thenReturn(new EduGuardianDO().setId(201L).setUserId(88L));
        when(guardianMapper.selectById(201L)).thenReturn(new EduGuardianDO().setId(201L).setUserId(88L));
        when(relationMapper.selectByStudentIdAndGuardianId(999L, 201L)).thenReturn(null);

        assertThatThrownBy(() -> service.requireCurrentGuardianChild(999L))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class).hasMessageContaining("无权访问该学生");
    }
}
