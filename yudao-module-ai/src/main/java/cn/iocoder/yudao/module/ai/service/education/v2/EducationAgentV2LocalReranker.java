package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import com.alibaba.cloud.ai.document.DocumentWithScore;
import com.alibaba.cloud.ai.model.RerankResponse;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;

/** 仅调用固定本机sidecar；不接受用户URL、不重定向、不回传供应商正文或密钥。 */
@Component
public class EducationAgentV2LocalReranker {
    private final EducationAgentV2RagProperties properties;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER).proxy(new java.net.ProxySelector() {
                public List<java.net.Proxy> select(URI uri) { return List.of(java.net.Proxy.NO_PROXY); }
                public void connectFailed(URI uri, java.net.SocketAddress address, java.io.IOException error) { }
            }).build();

    public EducationAgentV2LocalReranker(EducationAgentV2RagProperties properties) { this.properties = properties; }
    @jakarta.annotation.PreDestroy public void close() { client.shutdownNow(); }
    public boolean enabled() { return properties.isLocalRerankEnabled(); }
    public record Input(String id, String text) { }
    public record Request(String query, List<Input> documents, int topN) { }
    public record Result(String id, Double score) { }
    public record Response(List<Result> results) { }

    public RerankResponse call(String query, List<Document> documents, int topN) {
        if (!enabled()) throw new IllegalStateException("Local reranker disabled");
        URI uri = URI.create(properties.getLocalRerankUrl());
        if (!"http".equals(uri.getScheme()) || !"127.0.0.1".equals(uri.getHost()) || uri.getPort() <= 0
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !"/v1/rerank".equals(uri.getPath())) throw new IllegalStateException("Invalid local reranker endpoint");
        if (query == null || query.isBlank() || query.length() > 2000 || documents.isEmpty() || documents.size() > 100
                || topN < 1 || topN > 20 || topN > documents.size()) throw new IllegalArgumentException("Invalid rerank input");
        if (documents.stream().mapToLong(doc -> doc.getText() == null ? 0 : doc.getText().length()).sum() > 120_000)
            throw new IllegalArgumentException("Rerank input too large");
        Map<String, Document> byId = new LinkedHashMap<>();
        for (Document doc : documents) {
            if (doc.getId() == null || doc.getText() == null || doc.getText().isBlank() || doc.getText().length() > 20_000
                    || byId.putIfAbsent(doc.getId(), doc) != null) throw new IllegalArgumentException("Invalid rerank document");
        }
        try {
            Path path = Path.of(properties.getLocalRerankTokenFile());
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > 256)
                throw new IllegalStateException("Invalid reranker token file");
            try {
                var permissions = Files.getPosixFilePermissions(path);
                if (permissions.stream().anyMatch(permission -> permission.name().startsWith("GROUP_")
                        || permission.name().startsWith("OTHERS_"))) throw new IllegalStateException("Reranker token file must be private");
            } catch (UnsupportedOperationException ignored) { /* 非POSIX平台由部署权限保护。 */ }
            String token = Files.readString(path).strip();
            if (!token.matches("[A-Za-z0-9_-]{32,128}")) throw new IllegalStateException("Invalid reranker token");
            var body = new Request(query, documents.stream().map(doc -> new Input(doc.getId(), doc.getText())).toList(), topN);
            var request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(Math.clamp(properties.getLocalRerankTimeoutSeconds(), 1, 60)))
                    .header("Content-Type", "application/json").header("X-Rerank-Token", token)
                    .POST(HttpRequest.BodyPublishers.ofString(JsonUtils.toJsonString(body))).build();
            var response = client.send(request, HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofString(), 65_536));
            if (response.statusCode() != 200) throw new IllegalStateException("Local reranker unavailable");
            // 不使用会打印整个失败JSON的通用parseObject，供应商响应不能泄漏进日志。
            Response result;
            try { result = JsonUtils.getObjectMapper().readValue(response.body(), Response.class); }
            catch (tools.jackson.core.JacksonException malformed) { throw new IllegalStateException("Invalid local reranker response"); }
            if (result == null || result.results() == null || result.results().isEmpty()
                    || result.results().size() > topN)
                throw new IllegalStateException("Invalid reranker result count");
            Set<String> seen = new HashSet<>();
            List<DocumentWithScore> ranked = new ArrayList<>();
            for (Result item : result.results()) {
                if (item == null || !byId.containsKey(item.id()) || !seen.add(item.id()) || item.score() == null
                        || !Double.isFinite(item.score()) || item.score() < 0 || item.score() > 1)
                    throw new IllegalStateException("Invalid reranker result");
                var value = new DocumentWithScore();
                value.setDocument(byId.get(item.id()));
                value.setScore(item.score());
                ranked.add(value);
            }
            ranked.sort(Comparator.comparing(DocumentWithScore::getScore).reversed());
            return new RerankResponse(ranked);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Local reranker interrupted");
        } catch (java.io.IOException error) {
            throw new IllegalStateException("Local reranker communication failed");
        }
    }
}
