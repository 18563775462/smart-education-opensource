package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamTeachingScopeRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamWorkspaceRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTeachingWorkbenchContextRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTeachingWorkbenchExamRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.service.EduTeachingWorkbenchService;
import jakarta.validation.Valid;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** MVC binding and actual method-security interception; no database or network context. */
class EduTeachingWorkbenchControllerTest {

    private static final String BASE = "/education/teaching-workbench";
    private static final String EXAM_QUERY = "edu:exam:exam:query";
    private static final String SCORE_QUERY = "edu:exam:score:query";

    private final EduTeachingWorkbenchService service = mock(EduTeachingWorkbenchService.class);
    private final EduTeachingWorkbenchController controller = new EduTeachingWorkbenchController();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "service", service);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void declaresReadOnlyRoutesAndBothQueryPermissionsWithValidatedParameters() throws Exception {
        assertThat(EduTeachingWorkbenchController.class.getAnnotation(RequestMapping.class).value())
                .containsExactly(BASE);
        assertThat(EduTeachingWorkbenchController.class.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("@ss.hasPermission('edu:exam:exam:query') && @ss.hasPermission('edu:exam:score:query')");

        var context = EduTeachingWorkbenchController.class.getMethod("context");
        var exams = EduTeachingWorkbenchController.class.getMethod("exams", EduPageReqVO.class);
        var exam = EduTeachingWorkbenchController.class.getMethod("exam", Long.class);
        assertThat(context.getAnnotation(GetMapping.class).value()).containsExactly("/context");
        assertThat(exams.getAnnotation(GetMapping.class).value()).containsExactly("/exams");
        assertThat(exams.getParameters()[0].isAnnotationPresent(Valid.class)).isTrue();
        assertThat(exam.getAnnotation(GetMapping.class).value()).containsExactly("/exam");
        assertThat(exam.getParameters()[0].getAnnotation(RequestParam.class).required()).isTrue();
    }

    @Test
    void contextForwardsTheServiceResponseWithoutGrantingAdditionalCapabilities() throws Exception {
        var value = new EduTeachingWorkbenchContextRespVO("STAFF", true, false,
                new EduExamTeachingScopeRespVO(false, List.of()));
        when(service.getContext()).thenReturn(value);

        mvc.perform(get(BASE + "/context"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.audience").value("STAFF"))
                .andExpect(jsonPath("$.data.teacherProfileAvailable").value(true))
                .andExpect(jsonPath("$.data.managedScope").value(false))
                .andExpect(jsonPath("$.data.teachingScope.allSchool").value(false));

        verify(service).getContext();
        verifyNoMoreInteractions(service);
    }

    @Test
    void examsBindsPaginationAndExamFiltersAndForwardsTheRealPage() throws Exception {
        EduExamDO exam = new EduExamDO().setId(900001L).setName("合成考试");
        when(service.getExams(any(EduPageReqVO.class)))
                .thenReturn(new PageResult<>(List.of(exam), 1L));

        mvc.perform(get(BASE + "/exams")
                        .param("pageNo", "2").param("pageSize", "8")
                        .param("keyword", "合成考试").param("academicYearId", "21")
                        .param("gradeId", "31").param("classId", "41")
                        .param("subjectId", "51").param("semester", "2").param("status", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(900001));

        ArgumentCaptor<EduPageReqVO> request = ArgumentCaptor.forClass(EduPageReqVO.class);
        verify(service).getExams(request.capture());
        assertThat(request.getValue().getPageNo()).isEqualTo(2);
        assertThat(request.getValue().getPageSize()).isEqualTo(8);
        assertThat(request.getValue().getKeyword()).isEqualTo("合成考试");
        assertThat(request.getValue().getAcademicYearId()).isEqualTo(21L);
        assertThat(request.getValue().getGradeId()).isEqualTo(31L);
        assertThat(request.getValue().getClassId()).isEqualTo(41L);
        assertThat(request.getValue().getSubjectId()).isEqualTo(51L);
        assertThat(request.getValue().getSemester()).isEqualTo(2);
        assertThat(request.getValue().getStatus()).isZero();
        verifyNoMoreInteractions(service);
    }

    @Test
    void examForwardsTheRequiredIdAndTheExamWorkspacePair() throws Exception {
        Long id = 900001L;
        EduExamDO exam = new EduExamDO().setId(id).setName("合成考试");
        var workspace = new EduExamWorkspaceRespVO(id, "合成试卷", 0, null,
                0, 0, 0, 0, 0, List.of(), List.of(), null);
        when(service.getExam(id)).thenReturn(new EduTeachingWorkbenchExamRespVO(exam, workspace));

        mvc.perform(get(BASE + "/exam").param("examId", id.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.exam.id").value(900001))
                .andExpect(jsonPath("$.data.workspace.examId").value(900001))
                .andExpect(jsonPath("$.data.workspace.studentCount").value(0));

        verify(service).getExam(id);
        verifyNoMoreInteractions(service);
    }

    @Test
    void missingOrMalformedExamIdIsRejectedBeforeTheService() throws Exception {
        mvc.perform(get(BASE + "/exam")).andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/exam").param("examId", "not-a-number"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void invalidPaginationOrNumericFiltersAreRejectedBeforeTheService() throws Exception {
        mvc.perform(get(BASE + "/exams").param("pageNo", "0"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/exams").param("pageSize", "201"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/exams").param("pageSize", "-1"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/exams").param("gradeId", "not-a-number"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void actualMethodSecurityRequiresBothPermissionsOnEveryEndpoint() {
        List<Set<String>> combinations = List.of(Set.of(), Set.of(EXAM_QUERY), Set.of(SCORE_QUERY),
                Set.of(EXAM_QUERY, SCORE_QUERY));
        for (Set<String> permissions : combinations) {
            clearInvocations(service);
            try (var context = new AnnotationConfigApplicationContext()) {
                // External singleton mocks avoid @Resource processing of real services.
                context.getBeanFactory().registerSingleton("workbenchService", service);
                context.register(MethodSecurityConfiguration.class);
                context.refresh();
                context.getBean(PermissionGate.class).allowed = permissions;
                SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated("synthetic-teacher", "unused", List.of()));
                var secured = context.getBean(EduTeachingWorkbenchController.class);
                if (permissions.contains(EXAM_QUERY) && permissions.contains(SCORE_QUERY)) {
                    secured.context();
                    secured.exams(new EduPageReqVO());
                    secured.exam(900001L);
                    verify(service).getContext();
                    verify(service).getExams(any(EduPageReqVO.class));
                    verify(service).getExam(900001L);
                    verifyNoMoreInteractions(service);
                } else {
                    assertThatThrownBy(secured::context).isInstanceOf(AccessDeniedException.class);
                    assertThatThrownBy(() -> secured.exams(new EduPageReqVO()))
                            .isInstanceOf(AccessDeniedException.class);
                    assertThatThrownBy(() -> secured.exam(900001L)).isInstanceOf(AccessDeniedException.class);
                    verifyNoInteractions(service);
                }
            } finally {
                SecurityContextHolder.clearContext();
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    static class MethodSecurityConfiguration {
        @Bean
        EduTeachingWorkbenchController workbenchController(EduTeachingWorkbenchService service) {
            var controller = new EduTeachingWorkbenchController();
            ReflectionTestUtils.setField(controller, "service", service);
            return controller;
        }

        @Bean(name = "ss")
        PermissionGate permissionGate() {
            return new PermissionGate();
        }
    }

    public static class PermissionGate {
        private Set<String> allowed = Set.of();

        public boolean hasPermission(String permission) {
            return allowed.contains(permission);
        }
    }
}
