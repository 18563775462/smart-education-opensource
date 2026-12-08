package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamPaperQuestionDO.Knowledge;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionKnowledgeRelMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.sql.*;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

/**
 * Opt-in real MySQL JSON/hash/aggregation verification. Connection-local temporary
 * tables shadow the four names used by the mapper; no persistent table is altered.
 * HTTP tests separately verify tenant/RBAC interceptors, which are not present here.
 */
@EnabledIfEnvironmentVariable(named = "EDU_SNAPSHOT_MYSQL_TEST", matches = "1")
class EduSnapshotMysqlTest {
    private Connection connection;
    private String json;

    @BeforeEach
    void setup() throws SQLException {
        connection = DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/ruoyi-vue-pro?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8",
                "root", System.getenv("EDU_TEST_MYSQL_PASSWORD"));
        assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
        execute("CREATE TEMPORARY TABLE edu_exam (id BIGINT, tenant_id BIGINT, school_id BIGINT, subject_id BIGINT, deleted INT)");
        execute("CREATE TEMPORARY TABLE edu_exam_paper (id BIGINT, exam_id BIGINT, tenant_id BIGINT, school_id BIGINT, subject_id BIGINT, grade_id BIGINT, exam_subject_id BIGINT, deleted INT)");
        execute("CREATE TEMPORARY TABLE edu_exam_paper_question (id BIGINT, paper_id BIGINT, question_id BIGINT, tenant_id BIGINT, school_id BIGINT, score DECIMAL(10,2), question_snapshot_json LONGTEXT, snapshot_hash VARCHAR(64), snapshot_version INT, snapshot_captured_at DATETIME, deleted INT)");
        execute("CREATE TEMPORARY TABLE edu_exam_question_record (id BIGINT, paper_question_id BIGINT, question_id BIGINT, exam_id BIGINT, exam_subject_id BIGINT, subject_id BIGINT, tenant_id BIGINT, school_id BIGINT, full_score DECIMAL(10,2), student_score DECIMAL(10,2), review_status INT, deleted INT)");
        execute("INSERT INTO edu_exam VALUES (3,1,7,8,0)");
        execute("INSERT INTO edu_exam_paper VALUES (2,3,1,7,8,9,4,0)");
        json = JsonUtils.toJsonString(new EduExamQuestionSnapshotService.Snapshot(1, 2L, 7L, 5L, 8L, 9L,
                6, 1, "冻结题干", null, "5", "解析", "合成MySQL测试", null,
                List.of(new Knowledge(11L, "原知识点", "K", BigDecimal.ONE, true)), List.of()));
        try (var insert = connection.prepareStatement("INSERT INTO edu_exam_paper_question VALUES (10,2,5,1,7,100,?,?,1,NOW(),0)")) {
            insert.setString(1, json);
            insert.setString(2, EduExamQuestionSnapshotService.hash(json));
            insert.executeUpdate();
        }
        execute("INSERT INTO edu_exam_question_record VALUES (1,10,5,3,4,8,1,7,100,60,1,0)");
    }

    @AfterEach
    void close() throws SQLException { if (connection != null) connection.close(); }

    private void execute(String sql) throws SQLException {
        try (var statement = connection.createStatement()) { statement.execute(sql); }
    }

    private BigDecimal aggregate(String projection, long knowledgeId) throws SQLException {
        String sql = projection + EduQuestionKnowledgeRelMapper.VERIFIED_SNAPSHOT_RECORDS.replace("#{knowledgePointId}", "?");
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, knowledgeId); statement.setLong(2, knowledgeId);
            try (var result = statement.executeQuery()) { assertThat(result.next()).isTrue(); return result.getBigDecimal(1); }
        }
    }

    private void assertStats(int count, int wrong, String accuracy) throws SQLException {
        assertThat(aggregate("SELECT COUNT(*)", 11)).isEqualByComparingTo(BigDecimal.valueOf(count));
        assertThat(aggregate("SELECT COALESCE(SUM(CASE WHEN r.student_score < r.full_score THEN 1 ELSE 0 END), 0)", 11))
                .isEqualByComparingTo(BigDecimal.valueOf(wrong));
        BigDecimal rate = aggregate("SELECT ROUND(AVG(CASE WHEN r.student_score = r.full_score THEN 100 ELSE 0 END), 2)", 11);
        if (accuracy == null) assertThat(rate).isNull(); else assertThat(rate).isEqualByComparingTo(accuracy);
    }

    private void replaceSnapshot(String value) throws SQLException {
        try (var update = connection.prepareStatement("UPDATE edu_exam_paper_question SET question_snapshot_json=?, snapshot_hash=?")) {
            update.setString(1, value); update.setString(2, EduExamQuestionSnapshotService.hash(value)); update.executeUpdate();
        }
    }

    @Test
    void reviewedScoresIncludeRealZeroAndNoSampleIsNull() throws SQLException {
        assertStats(1, 1, "0");
        execute("UPDATE edu_exam_question_record SET student_score=0");
        assertStats(1, 1, "0");
        execute("UPDATE edu_exam_question_record SET student_score=100");
        assertStats(1, 0, "100");
        assertThat(aggregate("SELECT COUNT(*)", 12)).isZero();
        assertThat(aggregate("SELECT AVG(r.student_score)", 12)).isNull();
    }

    @Test
    void malformedAndIncompleteJsonNeverCrashOrCountAsEvidence() throws SQLException {
        for (String value : List.of("not-json", "null", "{}", "[]", json.replace("冻结题干", "   "),
                json.replace("\"questionType\":6", "\"questionType\":99"),
                json.replace("\"subjectId\":8", "\"subjectId\":88"),
                json.replace("\"gradeId\":9", "\"gradeId\":99"),
                json.replace("\"paperId\":2", "\"paperId\":22"))) {
            assertThat(value).isNotEqualTo(json);
            replaceSnapshot(value);
            assertStats(0, 0, null);
        }
    }

    @Test
    void exactHashAndCompleteMetadataAreRequired() throws SQLException {
        execute("UPDATE edu_exam_paper_question SET snapshot_hash=UPPER(snapshot_hash)");
        assertStats(0, 0, null);
        replaceSnapshot(json);
        execute("UPDATE edu_exam_paper_question SET snapshot_captured_at=NULL");
        assertStats(0, 0, null);
        execute("UPDATE edu_exam_paper_question SET snapshot_captured_at=NOW(), snapshot_version=2");
        assertStats(0, 0, null);
    }

    @Test
    void invalidScoresAndUnreviewedRowsAreNotSamples() throws SQLException {
        for (String assignment : List.of("student_score=-1", "student_score=101", "student_score=NULL",
                "full_score=0", "full_score=99", "review_status=0")) {
            execute("UPDATE edu_exam_question_record SET student_score=60, full_score=100, review_status=1");
            execute("UPDATE edu_exam_question_record SET " + assignment);
            assertStats(0, 0, null);
        }
    }

    @Test
    void foreignRelationsAreExcludedEvenWhenSnapshotHashIsValid() throws SQLException {
        for (String assignment : List.of("tenant_id=2", "school_id=9", "subject_id=9", "exam_subject_id=9", "exam_id=9", "question_id=9")) {
            execute("UPDATE edu_exam_question_record SET tenant_id=1, school_id=7, subject_id=8, exam_subject_id=4, exam_id=3, question_id=5");
            execute("UPDATE edu_exam_question_record SET " + assignment);
            assertStats(0, 0, null);
        }
    }
}
