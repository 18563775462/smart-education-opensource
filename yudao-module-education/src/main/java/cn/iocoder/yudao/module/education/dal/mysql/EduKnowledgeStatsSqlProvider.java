package cn.iocoder.yudao.module.education.dal.mysql;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Emits parameter placeholders only; IDs never become SQL text. */
public final class EduKnowledgeStatsSqlProvider {
    private EduKnowledgeStatsSqlProvider() {}

    public static String snapshotStats(Map<String, Object> parameters) {
        Object value = parameters.get("knowledgePointIds");
        if (!(value instanceof List<?> ids) || ids.isEmpty()) {
            return "SELECT NULL AS knowledgePointId, 0 AS answerCount, 0 AS wrongCount, NULL AS accuracyRate WHERE 1=0";
        }
        if (ids.size() > 500 || ids.stream().anyMatch(id -> !(id instanceof Long number) || number <= 0)) {
            throw new IllegalArgumentException("知识点统计需要1至500个有效编号");
        }
        String points = IntStream.range(0, ids.size())
                .mapToObj(index -> "SELECT #{knowledgePointIds[" + index + "]} AS id")
                .collect(Collectors.joining(" UNION ALL "));
        // Keep real r/pq/p/e tables in the AST so tenant and SCORE interceptors
        // still apply. Do not replace historical attribution with current relations.
        String records = EduQuestionKnowledgeRelMapper.VERIFIED_SNAPSHOT_RECORDS
                .replace("WHERE r.deleted = 0", "JOIN (" + points + ") points ON 1=1 WHERE r.deleted = 0")
                .replace("#{knowledgePointId}", "points.id");
        return "SELECT points.id AS knowledgePointId, COUNT(*) AS answerCount, "
                + "SUM(CASE WHEN r.student_score < r.full_score THEN 1 ELSE 0 END) AS wrongCount, "
                + "ROUND(AVG(CASE WHEN r.student_score = r.full_score THEN 100 ELSE 0 END), 2) AS accuracyRate"
                + records + " GROUP BY points.id";
    }
}
