package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentIdentityService;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionViewPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionViewPageRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionViewRespVO;
import cn.iocoder.yudao.module.education.service.EduWrongQuestionViewService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.LinkedMultiValueMap;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Actual MVC binding/validation and method-security proxy; domain ACL SQL has separate H2/MySQL tests. */
class EducationAgentV2WrongQuestionControllerTest {
    private static final String PATH = "/ai/education-agent-v2/read-tool/staff-wrong-questions";
    private final EduWrongQuestionViewService service = mock(EduWrongQuestionViewService.class);
    private final EducationAgentIdentityService identity = mock(EducationAgentIdentityService.class);
    private final SecurityFrameworkService permissions = mock(SecurityFrameworkService.class);
    private final EducationAgentV2WrongQuestionController controller = new EducationAgentV2WrongQuestionController();
    private MockMvc mvc;

    @BeforeEach void setup() {
        ReflectionTestUtils.setField(controller, "wrongQuestionViewService", service);
        ReflectionTestUtils.setField(controller, "identityService", identity);
        ReflectionTestUtils.setField(controller, "securityFrameworkService", permissions);
        when(permissions.hasPermission(anyString())).thenReturn(true);
        when(identity.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.STAFF, 99L, null, null));
        when(service.getPage(any())).thenReturn(page(List.of(), 0));
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    private EduWrongQuestionViewPageRespVO page(List<EduWrongQuestionViewRespVO> rows, long total) {
        return new EduWrongQuestionViewPageRespVO(rows, total, "AUTHORIZED_EXAM_RECORDS",
                "REVIEWED_LOSS_RECORDS", false, false, "仅授权范围已人工复核失分记录，不是历史累计");
    }

    @Test void httpBindsEveryDeclaredFilterAndPreservesServerScopeAndPageCoverage() throws Exception {
        var row = new EduWrongQuestionViewRespVO().setProjectionKey("exam-records:1:2:3")
                .setDataScope("AUTHORIZED_EXAM_RECORDS").setCounterBasis("REVIEWED_LOSS_RECORDS")
                .setStudentId(1L).setSubjectId(2L).setQuestionId(3L).setWrongCount(2L)
                .setSourceExamId(6L).setSourceRecordId(7L).setSourceRecordRevision(0L)
                .setSnapshotStatus("CAPTURED").setQuestionStem("合成冻结题干");
        when(service.getPage(any())).thenReturn(page(List.of(row), 25));
        String body = mvc.perform(get(PATH).param("pageNo", "2").param("pageSize", "10")
                        .param("studentId", "1").param("subjectId", "2").param("gradeId", "3")
                        .param("classId", "4").param("semesterId", "5").param("examId", "6"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var captor = ArgumentCaptor.forClass(EduWrongQuestionViewPageReqVO.class);
        verify(service).getPage(captor.capture());
        var request = captor.getValue();
        assertThat(request.getPageNo()).isEqualTo(2); assertThat(request.getPageSize()).isEqualTo(10);
        assertThat(request.getStudentId()).isEqualTo(1); assertThat(request.getSubjectId()).isEqualTo(2);
        assertThat(request.getGradeId()).isEqualTo(3); assertThat(request.getClassId()).isEqualTo(4);
        assertThat(request.getSemesterId()).isEqualTo(5); assertThat(request.getExamId()).isEqualTo(6);
        assertThat(request.getMasterStatus()).isNull();
        assertThat(body).contains("\"code\":0", "\"total\":25", "\"returnedCount\":1", "\"hasMore\":true",
                        "\"pageNo\":2", "\"pageSize\":10", "\"sourceRecordRevision\":0", "合成冻结题干",
                        "AUTHORIZED_EXAM_RECORDS", "REVIEWED_LOSS_RECORDS", "\"canEditReview\":false")
                .doesNotContain("answer", "analysis", "tenantId", "schoolId");
    }

    @Test void emptyPageStillExplainsScopeAndDoesNotClaimStudentHasNoHistoricalErrors() throws Exception {
        var result = controller.getPage(new EduWrongQuestionViewPageReqVO(), new LinkedMultiValueMap<>()).getData();
        assertThat(result.list()).isEmpty(); assertThat(result.returnedCount()).isZero();
        assertThat(result.hasMore()).isFalse(); assertThat(result.pageNo()).isEqualTo(1);
        assertThat(result.dataScope()).isEqualTo("AUTHORIZED_EXAM_RECORDS");
        assertThat(result.scopeNote()).contains("不是历史累计", "本工具只读", "不能据此计算全量学生掌握率");
    }

    @Test void allSchoolMetricIsPreservedButPcWriteCapabilitiesNeverReachTheModel() {
        var row = new EduWrongQuestionViewRespVO().setId(42L).setProjectionKey("lifetime:42")
                .setDataScope("LIFETIME_AGGREGATE").setCounterBasis("HISTORICAL_COUNTER")
                .setWrongCount(3L).setMasterStatus(1).setCanEditReview(true).setCanRecordAttempt(true);
        when(service.getPage(any())).thenReturn(new EduWrongQuestionViewPageRespVO(List.of(row), 1,
                "LIFETIME_AGGREGATE", "HISTORICAL_COUNTER", true, true, "全校历史累计"));
        var result = controller.getPage(new EduWrongQuestionViewPageReqVO(), new LinkedMultiValueMap<>()).getData();
        assertThat(result.dataScope()).isEqualTo("LIFETIME_AGGREGATE");
        assertThat(result.counterBasis()).isEqualTo("HISTORICAL_COUNTER");
        assertThat(result.canEditReview()).isFalse(); assertThat(result.canRecordAttempt()).isFalse();
        assertThat(result.list()).singleElement().satisfies(value -> {
            assertThat(value.getId()).isEqualTo(42); assertThat(value.getWrongCount()).isEqualTo(3);
            assertThat(value.isCanEditReview()).isFalse(); assertThat(value.isCanRecordAttempt()).isFalse();
            assertThat(value).isNotSameAs(row);
        });
        assertThat(row.isCanEditReview()).isTrue(); assertThat(row.isCanRecordAttempt()).isTrue();
    }

    @ParameterizedTest @ValueSource(strings = {"STUDENT", "PARENT", "missing"})
    void portalAndUnknownIdentitiesNeverDelegateToStaffData(String audience) {
        when(identity.resolveCurrent()).thenReturn("missing".equals(audience) ? null :
                new EducationAgentIdentityService.Identity(EducationAgentIdentityService.Audience.valueOf(audience),
                        99L, 1L, 2L));
        assertThatThrownBy(() -> controller.getPage(new EduWrongQuestionViewPageReqVO(), new LinkedMultiValueMap<>()))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(service);
    }

    @ParameterizedTest @ValueSource(strings = {"edu:agent:use", "edu:analysis:wrong-question:query"})
    void directInvocationStillRequiresBothPermissions(String deniedPermission) {
        when(permissions.hasPermission(deniedPermission)).thenReturn(false);
        assertThatThrownBy(() -> controller.getPage(new EduWrongQuestionViewPageReqVO(), new LinkedMultiValueMap<>()))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(service, identity);
    }

    @ParameterizedTest @ValueSource(strings = {"masterStatus", "tenantId", "schoolId", "dataScope", "id", "ownerUserId"})
    void rawHttpParameterWhitelistCannotBeBypassed(String parameter) {
        var params = new LinkedMultiValueMap<String, String>(); params.add(parameter, "1");
        assertThatThrownBy(() -> controller.getPage(new EduWrongQuestionViewPageReqVO(), params))
                .isInstanceOfSatisfying(ServiceException.class, error -> assertThat(error.getCode()).isEqualTo(400));
        verifyNoInteractions(service);
    }

    @Test void duplicatesEmptyValuesAndUnexposedDtoFieldFailBeforeDomainCall() {
        var params = new LinkedMultiValueMap<String, String>(); params.addAll("studentId", List.of("1", "2"));
        assertThatThrownBy(() -> controller.getPage(new EduWrongQuestionViewPageReqVO(), params)).isInstanceOf(ServiceException.class);
        params.clear(); params.add("studentId", " ");
        assertThatThrownBy(() -> controller.getPage(new EduWrongQuestionViewPageReqVO(), params)).isInstanceOf(ServiceException.class);
        params.clear(); var request = new EduWrongQuestionViewPageReqVO(); request.setMasterStatus(0);
        assertThatThrownBy(() -> controller.getPage(request, params)).isInstanceOf(ServiceException.class);
        verifyNoInteractions(service);
    }

    @ParameterizedTest @ValueSource(strings = {"pageNo", "pageSize", "studentId", "subjectId", "gradeId", "classId", "semesterId", "examId"})
    void mvcRejectsNegativeIdsAndPaginationBeforeQuery(String parameter) throws Exception {
        mvc.perform(get(PATH).param(parameter, "-1")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test void mvcRejectsMalformedAndOverlargePageBeforeQuery() throws Exception {
        mvc.perform(get(PATH).param("pageSize", "201")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).param("studentId", "not-an-id")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test void domainDenialIsNotConvertedToAnEmptySuccessfulPageOrRetried() {
        var failure = new AccessDeniedException("synthetic revoked scope");
        when(service.getPage(any())).thenThrow(failure);
        assertThatThrownBy(() -> controller.getPage(new EduWrongQuestionViewPageReqVO(), new LinkedMultiValueMap<>()))
                .isSameAs(failure);
        verify(service, times(1)).getPage(any());
    }

    @ParameterizedTest @ValueSource(strings = {"edu:agent:use", "edu:analysis:wrong-question:query"})
    void realMethodSecurityRequiresBothPermissionsBeforeResolvingIdentity(String denied) {
        when(permissions.hasPermission(denied)).thenReturn(false);
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getBeanFactory().registerSingleton("ss", permissions);
            context.getBeanFactory().registerSingleton("identityService", identity);
            context.getBeanFactory().registerSingleton("wrongQuestionViewService", service);
            context.register(SecurityConfiguration.class); context.refresh();
            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated("synthetic-operator", "unused", List.of()));
            var secured = context.getBean(EducationAgentV2WrongQuestionController.class);
            assertThatThrownBy(() -> secured.getPage(new EduWrongQuestionViewPageReqVO(), new LinkedMultiValueMap<>()))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(identity, service);
        }
    }

    @Configuration(proxyBeanMethods = false) @EnableMethodSecurity
    static class SecurityConfiguration {
        @Bean EducationAgentV2WrongQuestionController wrongQuestionController(EduWrongQuestionViewService service,
                EducationAgentIdentityService identity, SecurityFrameworkService permissions) {
            var controller = new EducationAgentV2WrongQuestionController();
            ReflectionTestUtils.setField(controller, "wrongQuestionViewService", service);
            ReflectionTestUtils.setField(controller, "identityService", identity);
            ReflectionTestUtils.setField(controller, "securityFrameworkService", permissions);
            return controller;
        }
    }
}
