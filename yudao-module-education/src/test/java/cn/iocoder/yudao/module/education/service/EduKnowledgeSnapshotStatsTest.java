package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.dal.dataobject.EduKnowledgePointDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduGradeMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionKnowledgeRelMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduSubjectMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** SQL形状/解析器与服务映射契约测试，不冒充真实MySQL JSON函数或权限拦截器验收。 */
class EduKnowledgeSnapshotStatsTest {
    private static String statement(String method) throws Exception {
        return String.join(" ", EduQuestionKnowledgeRelMapper.class.getMethod(method, Long.class)
                .getAnnotation(Select.class).value());
    }

    @Test
    void snapshotAggregatesKeepRealRecordAndOwnershipJoinsVisibleToSqlInterceptors() throws Exception {
        for (String method : List.of("selectAnswerCountByKnowledgePointId", "selectWrongCountByKnowledgePointId", "selectAccuracyRateByKnowledgePointId")) {
            String sql = statement(method);
            assertThat(CCJSqlParserUtil.parse(sql.replace("#{knowledgePointId}", "12")).toString())
                    .contains("edu_exam_question_record", "edu_exam_paper_question", "edu_exam_paper", "edu_exam");
            assertThat(sql).contains("pq.id = r.paper_question_id", "pq.question_id = r.question_id",
                    "p.id = pq.paper_id", "p.exam_id = r.exam_id", "e.id = r.exam_id",
                    "pq.tenant_id = r.tenant_id", "p.tenant_id = r.tenant_id", "e.tenant_id = r.tenant_id",
                    "pq.school_id = r.school_id", "p.school_id = r.school_id", "e.school_id = r.school_id",
                    "p.exam_subject_id = r.exam_subject_id", "p.subject_id = r.subject_id");
            assertThat(sql).doesNotContain("edu_question_knowledge_rel", "edu_wrong_question", "JSON_TABLE");
        }
    }

    @Test
    void snapshotValidationAndJsonArgumentsFailClosedWithoutDependingOnWhereOrder() throws Exception {
        String sql = statement("selectAnswerCountByKnowledgePointId");
        assertThat(sql).contains("pq.snapshot_version = 1", "pq.snapshot_captured_at IS NOT NULL",
                "CAST(pq.snapshot_hash AS BINARY) = CAST(SHA2(pq.question_snapshot_json, 256) AS BINARY)",
                "CASE WHEN JSON_VALID(pq.question_snapshot_json) = 1 THEN pq.question_snapshot_json ELSE '{}' END",
                "'$.paperId'", "'$.schoolId'", "'$.questionId'", "'$.knowledgePoints'", "= 'ARRAY'",
                "'$.subjectId')) = CAST(p.subject_id AS CHAR)", "'$.gradeId')) = CAST(p.grade_id AS CHAR)",
                "'$.questionType')) IN ('1','2','3','4','5','6','7')",
                "'$.stem')) = 'STRING'", "REGEXP_LIKE", "'[^[:space:]]'",
                "r.review_status = 1", "r.full_score > 0", "r.full_score = pq.score",
                "r.student_score >= 0", "r.student_score <= r.full_score");
        assertThat(sql).contains("JSON_OBJECT('id', #{knowledgePointId})",
                "JSON_OBJECT('id', CAST(#{knowledgePointId} AS CHAR))");
    }

    @Test
    void wrongCountUsesReviewedWrongScoringRowsAndEmptyAccuracyDoesNotCoalesceToZero() throws Exception {
        assertThat(statement("selectWrongCountByKnowledgePointId")).contains("r.student_score < r.full_score")
                .doesNotContain("wrong_count");
        assertThat(statement("selectAccuracyRateByKnowledgePointId"))
                .contains("AVG(CASE WHEN r.student_score = r.full_score THEN 100 ELSE 0 END)")
                .doesNotContain("COALESCE", "r.correct_flag");
    }

    @Test
    void noVerifiedAnswerSamplesStayUnknownRatherThanZeroPercent() {
        var mapper = mock(EduQuestionKnowledgeRelMapper.class);
        when(mapper.selectAnswerCountByKnowledgePointId(8L)).thenReturn(0L);
        when(mapper.selectWrongCountByKnowledgePointId(8L)).thenReturn(0L);
        when(mapper.selectAccuracyRateByKnowledgePointId(8L)).thenReturn(null);
        var point = enrich(mapper);
        assertThat(point.getAnswerCount()).isZero();
        assertThat(point.getWrongCount()).isZero();
        assertThat(point.getAccuracyRate()).isNull();
        assertThat(point.getStatsBasis()).isEqualTo("VERIFIED_EXAM_SNAPSHOTS");
        assertThat(point.getStatsCoverageNote()).contains("缺失或损坏", "无样本正确率为空");
    }

    @Test
    void servicePreservesVerifiedAggregateValuesWithoutMixingCurrentCatalogCounts() {
        var mapper = mock(EduQuestionKnowledgeRelMapper.class);
        when(mapper.selectAnswerCountByKnowledgePointId(8L)).thenReturn(3L);
        when(mapper.selectWrongCountByKnowledgePointId(8L)).thenReturn(2L);
        when(mapper.selectAccuracyRateByKnowledgePointId(8L)).thenReturn(new BigDecimal("33.33"));
        var point = enrich(mapper);
        assertThat(point.getQuestionCount()).isZero(); // 当前关系为空，历史快照仍可以有证据。
        assertThat(point.getAnswerCount()).isEqualTo(3L);
        assertThat(point.getWrongCount()).isEqualTo(2L);
        assertThat(point.getAccuracyRate()).isEqualByComparingTo("33.33");
    }

    private static EduKnowledgePointDO enrich(EduQuestionKnowledgeRelMapper mapper) {
        var service = new EduQuestionBankService();
        ReflectionTestUtils.setField(service, "relationMapper", mapper);
        ReflectionTestUtils.setField(service, "subjectMapper", mock(EduSubjectMapper.class));
        ReflectionTestUtils.setField(service, "gradeMapper", mock(EduGradeMapper.class));
        var scopes = mock(EduDataScopeService.class);
        when(scopes.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(true));
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
        EduKnowledgePointDO point = new EduKnowledgePointDO().setId(8L).setSubjectId(4L).setGradeId(2L);
        return ReflectionTestUtils.invokeMethod(service, "enrichKnowledgePoint", point);
    }
}
