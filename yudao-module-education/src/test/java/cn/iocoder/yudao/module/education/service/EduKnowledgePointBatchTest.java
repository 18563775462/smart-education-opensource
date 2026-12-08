package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.controller.admin.vo.EduKnowledgePointListReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EduKnowledgePointBatchTest {
    @Test
    void oneHundredPointsUseFourBatchQueriesAndKeepUnknownAccuracyNull() {
        var service = new EduQuestionBankService();
        var points = mock(EduKnowledgePointMapper.class);
        var subjects = mock(EduSubjectMapper.class);
        var grades = mock(EduGradeMapper.class);
        var relations = mock(EduQuestionKnowledgeRelMapper.class);
        var scopes = mock(EduDataScopeService.class);
        ReflectionTestUtils.setField(service, "knowledgePointMapper", points);
        ReflectionTestUtils.setField(service, "subjectMapper", subjects);
        ReflectionTestUtils.setField(service, "gradeMapper", grades);
        ReflectionTestUtils.setField(service, "relationMapper", relations);
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
        when(scopes.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(true).setContentManagementAllowed(true));
        var ids = LongStream.rangeClosed(1, 100).boxed().toList();
        when(points.selectList(any(EduKnowledgePointListReqVO.class), any(EduDataScope.class))).thenReturn(ids.stream().map(id -> new EduKnowledgePointDO()
                .setId(id).setSubjectId(4L).setGradeId(2L)).toList());
        when(subjects.selectBatchIds(Set.of(4L))).thenReturn(List.of(new EduSubjectDO().setId(4L).setName("数学")));
        when(grades.selectBatchIds(Set.of(2L))).thenReturn(List.of(new EduGradeDO().setId(2L).setName("七年级")));
        when(relations.selectQuestionCountsByKnowledgePointIds(ids)).thenReturn(List.of(new EduKnowledgePointStats()
                .setKnowledgePointId(2L).setQuestionCount(3L)));
        when(relations.selectSnapshotStatsByKnowledgePointIds(ids)).thenReturn(List.of(new EduKnowledgePointStats()
                .setKnowledgePointId(1L).setAnswerCount(3L).setWrongCount(2L).setAccuracyRate(new BigDecimal("33.33"))));

        var result = service.getKnowledgePointList(new EduKnowledgePointListReqVO());

        assertThat(result).hasSize(100).allSatisfy(row -> {
            assertThat(row.getSubjectName()).isEqualTo("数学");
            assertThat(row.getGradeName()).isEqualTo("七年级");
            assertThat(row.getStatsBasis()).isEqualTo("VERIFIED_EXAM_SNAPSHOTS");
        });
        assertThat(result.getFirst().getQuestionCount()).isZero();
        assertThat(result.getFirst().getAnswerCount()).isEqualTo(3L);
        assertThat(result.getFirst().getWrongCount()).isEqualTo(2L);
        assertThat(result.getFirst().getAccuracyRate()).isEqualByComparingTo("33.33");
        assertThat(result.get(1).getQuestionCount()).isEqualTo(3L);
        assertThat(result.get(1).getAnswerCount()).isZero();
        assertThat(result.get(1).getAccuracyRate()).isNull();
        verify(subjects).selectBatchIds(Set.of(4L));
        verify(grades).selectBatchIds(Set.of(2L));
        verify(relations).selectQuestionCountsByKnowledgePointIds(ids);
        verify(relations).selectSnapshotStatsByKnowledgePointIds(ids);
        verifyNoMoreInteractions(subjects, grades, relations);
        verify(scopes, times(2)).resolveCurrent(); // Once for scope, once for edit capability, independent of list size.
    }

    @Test
    void batchSqlRetainsRealTablesAndParsesThroughTheProductionSqlParser() throws Exception {
        var ids = LongStream.rangeClosed(1, 100).boxed().toList();
        String sql = EduKnowledgeStatsSqlProvider.snapshotStats(Map.of("knowledgePointIds", ids));
        String parsed = CCJSqlParserUtil.parse(sql.replaceAll("#\\{knowledgePointIds\\[\\d+\\]}", "1")).toString();
        assertThat(parsed).contains("edu_exam_question_record", "edu_exam_paper_question", "edu_exam_paper", "edu_exam", "GROUP BY points.id");
        assertThat(sql).doesNotContain("edu_question_knowledge_rel", "edu_wrong_question");
        assertThat(sql).contains("JSON_OBJECT('id', points.id)", "JSON_OBJECT('id', CAST(points.id AS CHAR))");
        assertThat(EduKnowledgeStatsSqlProvider.snapshotStats(Map.of("knowledgePointIds", List.of())))
                .contains("WHERE 1=0").doesNotContain("edu_exam_question_record");
        assertThatThrownBy(() -> EduKnowledgeStatsSqlProvider.snapshotStats(Map.of("knowledgePointIds", List.of(-1L))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EduKnowledgeStatsSqlProvider.snapshotStats(Map.of("knowledgePointIds", List.of("1 OR 1=1"))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
