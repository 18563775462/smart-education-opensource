package cn.iocoder.yudao.module.ai.service.education.v2;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class EducationAgentV2LocalRerankerTest {
    @TempDir Path directory;
    private final EducationAgentV2RagProperties properties = new EducationAgentV2RagProperties();
    private final AtomicInteger calls = new AtomicInteger();
    private HttpServer server;
    private EducationAgentV2LocalReranker client;
    private String response = "{\"results\":[{\"id\":\"2\",\"score\":0.9}]}";
    private int status = 200;
    private long delay;
    private final List<Document> documents = List.of(new Document("1", "first private candidate", Map.of()),
            new Document("2", "second authorized candidate", Map.of()));

    @BeforeEach void setup() throws Exception {
        Path token = Files.createFile(directory.resolve("token"), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.writeString(token, "a".repeat(64));
        properties.setLocalRerankEnabled(true);
        properties.setLocalRerankTokenFile(token.toString());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/rerank", exchange -> {
            calls.incrementAndGet();
            assertThat(exchange.getRequestHeaders().getFirst("X-Rerank-Token")).isEqualTo("a".repeat(64));
            String request = new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertThat(request).contains("query", "first private candidate", "topN");
            try { Thread.sleep(delay); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            byte[] bytes = response.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Location", "http://example.invalid/private");
            try { exchange.sendResponseHeaders(status, bytes.length); exchange.getResponseBody().write(bytes); }
            finally { exchange.close(); }
        });
        server.start();
        properties.setLocalRerankUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/rerank");
        client = new EducationAgentV2LocalReranker(properties);
    }
    @AfterEach void stop() { client.close(); server.stop(0); }

    @Test void authenticatedHttpResponseUsesOnlyOriginalCandidateContent() {
        var result = client.call("query", documents, 1);
        assertThat(result.getResults()).hasSize(1);
        assertThat(result.getResult().getOutput().getText()).isEqualTo("second authorized candidate");
        assertThat(result.getResult().getScore()).isEqualTo(0.9);
    }
    @Test void unknownDuplicatePartialNullOrOutOfRangeResultsAreRejected() {
        for (String invalid : List.of("{\"results\":[{\"id\":\"foreign\",\"score\":0.9}]}",
                "{\"results\":[]}", "{\"results\":[null]}",
                "{\"results\":[{\"id\":\"2\",\"score\":null}]}", "{\"results\":[{\"id\":\"2\",\"score\":2.0}]}")) {
            response = invalid;
            assertThatThrownBy(() -> client.call("query", documents, 1)).isInstanceOf(IllegalStateException.class);
        }
        response = "{\"results\":[{\"id\":\"2\",\"score\":0.9},{\"id\":\"2\",\"score\":0.8}]}";
        assertThatThrownBy(() -> client.call("query", documents, 2)).hasMessageContaining("Invalid");
    }
    @Test void networkErrorsRedirectsAndMalformedJsonDoNotExposeBodies() {
        response = "secret-provider-body";
        assertThatThrownBy(() -> client.call("query", documents, 1)).hasMessageNotContaining("secret-provider-body");
        for (int code : List.of(401, 503, 307)) {
            status = code;
            assertThatThrownBy(() -> client.call("query", documents, 1)).hasMessage("Local reranker unavailable");
        }
    }
    @Test void responseSizeAndDeadlineAreBounded() {
        response = "x".repeat(65_537);
        assertThatThrownBy(() -> client.call("query", documents, 1)).hasMessage("Local reranker communication failed");
        response = "{}";
        properties.setLocalRerankTimeoutSeconds(1);
        delay = 1400;
        assertThatThrownBy(() -> client.call("query", documents, 1)).hasMessage("Local reranker communication failed");
    }
    @Test void unsafeEndpointAndPublicTokenFileAreRejectedBeforeSendingData() throws Exception {
        String original = properties.getLocalRerankUrl();
        for (String invalid : List.of("http://example.com/v1/rerank", original + "?token=bad", "file:///tmp/data")) {
            properties.setLocalRerankUrl(invalid);
            assertThatThrownBy(() -> client.call("query", documents, 1)).hasMessageContaining("endpoint");
        }
        properties.setLocalRerankUrl(original);
        Files.setPosixFilePermissions(Path.of(properties.getLocalRerankTokenFile()), PosixFilePermissions.fromString("rw-r--r--"));
        assertThatThrownBy(() -> client.call("query", documents, 1)).hasMessageContaining("must be private");
        assertThat(calls.get()).isZero();
    }
    @Test void oversizedOrDuplicateInputsAreRejectedBeforeNetwork() {
        assertThatThrownBy(() -> client.call("q".repeat(4001), documents, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.call("query", List.of(documents.getFirst(), documents.getFirst()), 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(calls.get()).isZero();
    }
}
