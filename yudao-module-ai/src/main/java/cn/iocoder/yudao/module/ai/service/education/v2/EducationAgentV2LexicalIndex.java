package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDocumentDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeSegmentDO;
import cn.iocoder.yudao.module.ai.dal.mysql.knowledge.AiKnowledgeSegmentMapper;
import org.apache.lucene.analysis.core.WhitespaceAnalyzer;
import org.apache.lucene.document.*;
import org.apache.lucene.index.*;
import org.apache.lucene.search.*;
import org.apache.lucene.search.similarities.BM25Similarity;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.util.BytesRef;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * V2 的可重建本地关键词索引。每次以授权文档全集同步，只有变化分段重新分词；
 * 游标批量扫描没有总量截断。索引不保存正文，命中 ID 必须回数据库二次鉴权。
 * 每个实例使用独立本地目录，不使用 NFS/多实例共享目录；异常不返回旧索引结果。
 */
@Service
public class EducationAgentV2LexicalIndex {
    private final AiKnowledgeSegmentMapper mapper;
    private final EducationAgentV2RagProperties properties;

    public EducationAgentV2LexicalIndex(AiKnowledgeSegmentMapper mapper, EducationAgentV2RagProperties properties) {
        this.mapper = mapper;
        this.properties = properties;
    }

    // 串行同步避免同进程同时争用 writer。实例横向扩展使用各自的可重建缓存。
    public synchronized List<Hit> search(String query, int topK, Map<Long, AiKnowledgeDocumentDO> authorized) {
        if (authorized.isEmpty()) return List.of();
        Long tenant = TenantContextHolder.getTenantId();
        if (tenant == null || tenant < 0) throw new IllegalStateException("关键词检索缺少租户上下文");
        List<String> terms = EducationAgentV2HybridRagService.tokenize(query).stream().distinct().toList();
        if (terms.isEmpty()) return List.of();
        if (terms.size() > 512) throw new IllegalArgumentException("检索词过长，请缩短问题后重试");
        Path root = Path.of(properties.getLexicalIndexPath()).toAbsolutePath().normalize();
        Path path = root.resolve("tenant-" + tenant + "-v1");
        try {
            privateDirectory(root);
            privateDirectory(path);
            try (var directory = FSDirectory.open(path); var analyzer = new WhitespaceAnalyzer();
                 var writer = new IndexWriter(directory, new IndexWriterConfig(analyzer)
                         .setSimilarity(new BM25Similarity((float) properties.getBm25K1(), (float) properties.getBm25B()))
                         .setCommitOnClose(false))) {
                var filter = new TermInSetQuery("document", authorized.keySet().stream().map(id -> new BytesRef(id.toString())).toList());
                Map<String, String> previous = fingerprints(writer, filter);
                List<Long> ids = authorized.keySet().stream().sorted().toList();
                for (int start = 0; start < ids.size(); start += 500) {
                    List<Long> chunk = ids.subList(start, Math.min(ids.size(), start + 500));
                    long cursor = 0;
                    while (true) {
                        List<AiKnowledgeSegmentDO> batch = mapper.selectLexicalBatch(chunk, cursor, properties.getLexicalBatchSize());
                        if (batch.isEmpty()) break;
                        long next = cursor;
                        for (AiKnowledgeSegmentDO segment : batch) {
                            if (segment.getId() == null || segment.getId() <= next) throw new IllegalStateException("关键词索引游标无进展");
                            next = segment.getId();
                            AiKnowledgeDocumentDO document = authorized.get(segment.getDocumentId());
                            if (document == null || !chunk.contains(segment.getDocumentId())
                                    || !Objects.equals(document.getKnowledgeId(), segment.getKnowledgeId())
                                    || !Objects.equals(segment.getStatus(), 0) || segment.getContent() == null || segment.getContent().isBlank()) continue;
                            String id = segment.getId().toString();
                            String fingerprint = fingerprint(segment);
                            if (!fingerprint.equals(previous.remove(id))) {
                                var record = new org.apache.lucene.document.Document();
                                record.add(new StringField("id", id, Field.Store.YES));
                                record.add(new StringField("document", segment.getDocumentId().toString(), Field.Store.NO));
                                record.add(new StoredField("hash", fingerprint));
                                // 正文不写入 stored fields；只有倒排词项和 ID/hash 元数据。
                                record.add(new TextField("content", String.join(" ", EducationAgentV2HybridRagService.tokenize(segment.getContent())), Field.Store.NO));
                                writer.updateDocument(new Term("id", id), record);
                            }
                        }
                        cursor = next;
                    }
                }
                for (String stale : previous.keySet()) writer.deleteDocuments(new Term("id", stale));
                writer.commit();
                try (var reader = DirectoryReader.open(writer)) {
                    var searcher = new IndexSearcher(reader);
                    searcher.setSimilarity(new BM25Similarity((float) properties.getBm25K1(), (float) properties.getBm25B()));
                    var keywords = new BooleanQuery.Builder();
                    terms.forEach(term -> keywords.add(new TermQuery(new Term("content", term)), BooleanClause.Occur.SHOULD));
                    var search = new BooleanQuery.Builder().add(keywords.build(), BooleanClause.Occur.MUST)
                            .add(filter, BooleanClause.Occur.FILTER).build();
                    List<Hit> hits = new ArrayList<>();
                    for (var hit : searcher.search(search, Math.clamp(topK, 1, properties.getMaxTopK())).scoreDocs) {
                        var stored = searcher.storedFields().document(hit.doc);
                        hits.add(new Hit(Long.parseLong(stored.get("id")), hit.score, stored.get("hash")));
                    }
                    return hits;
                }
            }
        } catch (IOException ex) {
            // 不把基础设施故障伪装成“没有知识”，也不返回未同步的过期索引。
            throw new IllegalStateException("关键词索引同步或读取失败，请检查索引目录及磁盘后重试", ex);
        }
    }

    private static Map<String, String> fingerprints(IndexWriter writer, Query scope) throws IOException {
        Map<String, String> result = new HashMap<>();
        try (var reader = DirectoryReader.open(writer)) {
            var searcher = new IndexSearcher(reader);
            ScoreDoc after = null;
            while (true) {
                var page = searcher.searchAfter(after, scope, 1000);
                if (page.scoreDocs.length == 0) break;
                for (var hit : page.scoreDocs) {
                    var record = searcher.storedFields().document(hit.doc);
                    result.put(record.get("id"), record.get("hash"));
                }
                after = page.scoreDocs[page.scoreDocs.length - 1];
            }
        }
        return result;
    }

    private static void privateDirectory(Path path) throws IOException {
        Files.createDirectories(path);
        if (Files.getFileStore(path).supportsFileAttributeView("posix"))
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"));
    }

    private static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }

    static String fingerprint(AiKnowledgeSegmentDO segment) {
        return hash(segment.getKnowledgeId() + ":" + segment.getDocumentId() + ":" + segment.getContent());
    }

    public record Hit(Long segmentId, double score, String fingerprint) {}
}
