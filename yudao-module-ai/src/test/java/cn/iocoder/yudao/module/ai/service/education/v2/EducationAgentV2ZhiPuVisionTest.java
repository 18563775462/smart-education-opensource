package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.module.ai.enums.model.AiPlatformEnum;
import cn.iocoder.yudao.module.ai.framework.ai.config.AiAutoConfiguration;
import cn.iocoder.yudao.module.ai.framework.ai.config.YudaoAiProperties;
import cn.iocoder.yudao.module.ai.framework.ai.core.model.zhipu.ZhiPuChatModel;
import cn.iocoder.yudao.module.ai.util.AiUtils;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.util.MimeTypeUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class EducationAgentV2ZhiPuVisionTest {

    private static final String API_KEY = "test-zhipu-key";
    private static final String ANSWER = "y=3x+2";
    private static final String PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/l78AAAAASUVORK5CYII=";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private record Request(String method, String path, String authorization, JsonNode body) {}

    private final LinkedBlockingQueue<Request> requests = new LinkedBlockingQueue<>();
    private HttpServer server;
    private ZhiPuChatModel model;

    @BeforeEach
    void startProvider() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                JsonNode body = JSON.readTree(exchange.getRequestBody().readAllBytes());
                requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                        exchange.getRequestHeaders().getFirst("Authorization"), body));
                boolean streaming = body.path("stream").asBoolean();
                String reply = streaming ? """
                        data: {"id":"test","object":"chat.completion.chunk","created":1,"model":"fixture","choices":[{"index":0,"delta":{"role":"assistant","content":"y=3x+2"},"finish_reason":null}]}

                        data: {"id":"test","object":"chat.completion.chunk","created":1,"model":"fixture","choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}

                        data: [DONE]

                        """ : """
                        {"id":"test","object":"chat.completion","created":1,"model":"fixture","choices":[{"index":0,"message":{"role":"assistant","content":"y=3x+2"},"finish_reason":"stop"}],"usage":{"prompt_tokens":3,"completion_tokens":5,"total_tokens":8}}
                        """;
                byte[] response = reply.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", streaming ? "text/event-stream" : "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        YudaoAiProperties.ZhiPu properties = new YudaoAiProperties.ZhiPu();
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/api/paas/v4");
        properties.setApiKey(API_KEY);
        properties.setModel("glm-5.3-flash");
        properties.setTopP(0.8);
        model = new AiAutoConfiguration().buildZhiPuChatClient(properties);
    }

    @AfterEach
    void stopProvider() {
        server.stop(0);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void sendsOriginalImageBytesToZhiPu(boolean streaming) {
        Media image = Media.builder().mimeType(MimeTypeUtils.IMAGE_PNG)
                .data(new ByteArrayResource(Base64.getDecoder().decode(PNG))).build();
        UserMessage selection = UserMessage.builder().text("识别选区").media(List.of(image)).build();
        Prompt prompt = new Prompt(List.of(selection, AssistantMessage.builder().content("请继续").build(),
                new UserMessage("按原样转写")),
                AiUtils.buildChatOptions(AiPlatformEnum.ZHI_PU, "glm-4.6v-flash", 0.2, 128));

        assertThat(answer(prompt, streaming)).isEqualTo(ANSWER);
        JsonNode request = verifiedRequest();
        assertThat(request.path("model").asString()).isEqualTo("glm-4.6v-flash");
        assertThat(request.path("max_tokens").asInt()).isEqualTo(128);
        assertThat(request.path("temperature").asDouble()).isEqualTo(0.2);
        assertThat(request.path("top_p").asDouble()).isEqualTo(0.8);
        JsonNode parts = request.path("messages").get(0).path("content");
        assertThat(parts).anySatisfy(part -> {
            assertThat(part.path("type").asString()).isEqualTo("image_url");
            assertThat(part.path("image_url").path("url").asString()).isEqualTo("data:image/png;base64," + PNG);
        }).anySatisfy(part -> {
            assertThat(part.path("type").asString()).isEqualTo("text");
            assertThat(part.path("text").asString()).isEqualTo("识别选区");
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void keepsTextRequestsOnTheExistingTransport(boolean streaming) {
        assertThat(answer(new Prompt(new UserMessage("纯文字")), streaming)).isEqualTo(ANSWER);
        JsonNode request = verifiedRequest();
        assertThat(request.path("model").asString()).isEqualTo("glm-5.3-flash");
        assertThat(request.path("messages").get(0).path("content").asString()).isEqualTo("纯文字");
    }

    private JsonNode verifiedRequest() {
        assertThat(requests).hasSize(1);
        Request request = requests.remove();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.path()).isEqualTo("/api/paas/v4/chat/completions");
        assertThat(request.authorization()).isEqualTo("Bearer " + API_KEY);
        return request.body();
    }

    private String answer(Prompt prompt, boolean streaming) {
        if (!streaming) {
            return model.call(prompt).getResult().getOutput().getText();
        }
        return model.stream(prompt).mapNotNull(response -> response.getResult().getOutput().getText())
                .collect(Collectors.joining()).block(Duration.ofSeconds(5));
    }
}
