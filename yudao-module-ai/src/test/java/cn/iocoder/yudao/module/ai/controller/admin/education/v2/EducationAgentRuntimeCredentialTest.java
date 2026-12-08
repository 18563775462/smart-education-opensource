package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.web.core.handler.GlobalExceptionHandler;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2AuditService;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2SessionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class EducationAgentRuntimeCredentialTest {

    private static final String KEY = "a".repeat(64);
    private static final UUID APPROVAL_ID = UUID.fromString("11111111-1111-4111-8111-000000000000");
    private final EducationAgentV2SessionService sessions = mock(EducationAgentV2SessionService.class);
    private final EducationAgentV2AuditService audits = mock(EducationAgentV2AuditService.class);

    static Stream<Arguments> writes() {
        return Stream.of(
                Arguments.of("/session/start", "{\"message\":\"synthetic prompt\"}"),
                Arguments.of("/session/finish", "{\"conversationId\":1,\"assistantMessageId\":2}"),
                Arguments.of("/session/recover-result", "{\"conversationId\":1,\"assistantMessageId\":2,\"content\":\"result\"}"),
                Arguments.of("/session/approval/" + APPROVAL_ID + "/result", "{\"content\":\"synthetic result\"}"),
                Arguments.of("/audit/record", """
                        {"traceId":"synthetic-trace-01","toolName":"fixture","success":true,"durationMs":1,"resultCount":1}
                        """)
        );
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void recoveryAuthorityRequiresRuntimeIdentity() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new LoginUser().setId(42L), null, List.of()));
        var request = get("/ai/education-agent-v2/session/recovery-authority");
        var configured = mvc(KEY);
        configured.perform(request).andExpect(jsonPath("$.code").value(403));
        verifyNoInteractions(sessions, audits);
        configured.perform(request.header(EducationAgentRuntimeCredential.HEADER, KEY))
                .andExpect(jsonPath("$.code").value(0));
        verify(sessions).recoveryAuthority(42L);
    }

    @ParameterizedTest
    @MethodSource("writes")
    void requiresRuntimeCredentialAndPreservesUserIdentity(String endpoint, String body) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new LoginUser().setId(42L), null, List.of()));
        var request = post("/ai/education-agent-v2" + endpoint).contentType(MediaType.APPLICATION_JSON).content(body);
        var configured = mvc(KEY + "\n");
        configured.perform(request).andExpect(jsonPath("$.code").value(403));
        configured.perform(request.header(EducationAgentRuntimeCredential.HEADER, "b".repeat(64)))
                .andExpect(jsonPath("$.code").value(403));
        var authenticated = post("/ai/education-agent-v2" + endpoint).contentType(MediaType.APPLICATION_JSON)
                .content(body).header(EducationAgentRuntimeCredential.HEADER, KEY);
        mvc("").perform(authenticated).andExpect(jsonPath("$.code").value(403));
        verifyNoInteractions(sessions, audits);

        configured.perform(authenticated).andExpect(jsonPath("$.code").value(0));
        switch (endpoint) {
            case "/session/start" -> verify(sessions).start(any(), eq(42L));
            case "/session/finish" -> verify(sessions).finish(any(), eq(42L));
            case "/session/recover-result" -> verify(sessions).recoverResult(any(), eq(42L));
            case "/audit/record" -> verify(audits).record(any(), eq(42L));
            default -> verify(sessions).saveContinuationResult(APPROVAL_ID, 42L, "synthetic result");
        }
    }

    private org.springframework.test.web.servlet.MockMvc mvc(String key) {
        var credential = new EducationAgentRuntimeCredential(key);
        var sessionController = new EducationAgentV2SessionController();
        var auditController = new EducationAgentV2AuditController();
        ReflectionTestUtils.setField(sessionController, "sessionService", sessions);
        ReflectionTestUtils.setField(sessionController, "runtimeCredential", credential);
        ReflectionTestUtils.setField(auditController, "auditService", audits);
        ReflectionTestUtils.setField(auditController, "runtimeCredential", credential);
        return MockMvcBuilders.standaloneSetup(sessionController, auditController)
                .setControllerAdvice(new GlobalExceptionHandler("agent-runtime-test", null)).build();
    }
}
