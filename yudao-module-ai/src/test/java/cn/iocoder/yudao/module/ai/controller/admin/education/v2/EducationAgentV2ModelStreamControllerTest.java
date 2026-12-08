package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2ModelProxyService;
import jakarta.validation.Valid;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EducationAgentV2ModelStreamControllerTest {

    private final EducationAgentV2ModelProxyService service = mock(EducationAgentV2ModelProxyService.class);
    private final EducationAgentV2ModelProxyController controller = new EducationAgentV2ModelProxyController();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "proxyService", service);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void keepsPermissionValidationAndNamedSseEndpointContract() throws Exception {
        assertThat(EducationAgentV2ModelProxyController.class.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("@ss.hasPermission('edu:agent:use')");
        var method = EducationAgentV2ModelProxyController.class.getMethod("chatStream", EducationAgentV2ModelChatReqVO.class);
        assertThat(method.getAnnotation(PostMapping.class).value()).containsExactly("/chat-stream");
        assertThat(method.getAnnotation(PostMapping.class).produces()).containsExactly(MediaType.TEXT_EVENT_STREAM_VALUE);
        assertThat(method.getParameters()[0].isAnnotationPresent(Valid.class)).isTrue();
    }

    @Test
    void refusesMalformedRequestBeforeAnyModelCall() throws Exception {
        mvc.perform(post("/ai/education-agent-v2/model/chat-stream")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"messages\":[]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/ai/education-agent-v2/model/chat-stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"messages\":[{\"role\":\"\",\"content\":\"x\"}]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/ai/education-agent-v2/model/chat-stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"messages\":[{\"role\":\"user\",\"content\":\"x\"}],\"attachmentIds\":[-1]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void obtainsIdentityFromSecurityContextNotRequestBodyAndWritesTokenResultSseFrames() throws Exception {
        var token = new EducationAgentV2ModelStreamFrameVO.Token("第一段\n第二行", 3L, "DeepSeek", "deepseek-chat");
        var result = new EducationAgentV2ModelChatRespVO(3L, "DeepSeek", "deepseek-chat",
                token.content(), null, List.of(), 4, 3, 7);
        when(service.chatStream(any(), eq(99L))).thenReturn(Flux.just(
                ServerSentEvent.builder((Object) token).event("token").build(),
                ServerSentEvent.builder((Object) result).event("result").build()));
        MvcResult pending;
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(99L);
            pending = mvc.perform(post("/ai/education-agent-v2/model/chat-stream")
                            .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM)
                            .content("{\"modelId\":3,\"messages\":[{\"role\":\"user\",\"content\":\"最终答案\"}],\"attachmentIds\":[31]}"))
                    .andExpect(request().asyncStarted()).andReturn();
        }
        pending.getAsyncResult(3_000);
        String body = mvc.perform(asyncDispatch(pending)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(body).contains("event:token\n", "event:result\n", "data:", "\"content\":\"第一段\\n第二行\"")
                .doesNotContain("event:done", "event:error", "apiKey", "toolCallbacks");
        assertThat(body.indexOf("event:token")).isLessThan(body.indexOf("event:result"));
        ArgumentCaptor<EducationAgentV2ModelChatReqVO> captor = ArgumentCaptor.forClass(EducationAgentV2ModelChatReqVO.class);
        verify(service).chatStream(captor.capture(), eq(99L));
        assertThat(captor.getValue().getModelId()).isEqualTo(3L);
        assertThat(captor.getValue().getAttachmentIds()).containsExactly(31L);
    }

    @Test
    void serializesOnlyPublicSafeErrorProperties() {
        assertThat(JsonUtils.toJsonString(new EducationAgentV2ModelStreamFrameVO.Error("模型生成失败，请稍后重试", 502)))
                .contains("\"message\":\"模型生成失败，请稍后重试\"", "\"code\":502")
                .doesNotContain("exception", "cause", "stackTrace", "apiKey");
    }

    @Test
    void methodSecurityDeniesMissingPermissionBeforeInvokingModelService() {
        try (var context = new AnnotationConfigApplicationContext()) {
            // 外部单例只用于验证权限拦截，不触发真实服务的 @Resource 依赖注入。
            context.getBeanFactory().registerSingleton("proxyService", service);
            context.register(MethodSecurityConfiguration.class);
            context.refresh();
            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated("operator", "unused", List.of()));
            var securedController = context.getBean(EducationAgentV2ModelProxyController.class);
            var request = new EducationAgentV2ModelChatReqVO();
            assertThatThrownBy(() -> securedController.chatStream(request)).isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(context.getBean(EducationAgentV2ModelProxyService.class));
            assertThat(context.getBean(DenyPermissionService.class).permission).isEqualTo("edu:agent:use");
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    static class MethodSecurityConfiguration {
        @Bean
        EducationAgentV2ModelProxyController proxyController(EducationAgentV2ModelProxyService proxyService) {
            var controller = new EducationAgentV2ModelProxyController();
            ReflectionTestUtils.setField(controller, "proxyService", proxyService);
            return controller;
        }

        @Bean(name = "ss")
        DenyPermissionService permissionService() {
            return new DenyPermissionService();
        }
    }

    public static class DenyPermissionService {
        private String permission;

        public boolean hasPermission(String permission) {
            this.permission = permission;
            return false;
        }
    }
}
