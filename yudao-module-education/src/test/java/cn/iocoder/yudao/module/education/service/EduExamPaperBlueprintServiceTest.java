package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamPaperBlueprintReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamPaperBlueprintRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamSubjectDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduKnowledgePointDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduExamSubjectMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduKnowledgePointMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EduExamPaperBlueprintServiceTest {

    private EduExamPaperBlueprintService service;
    private EduExamSubjectMapper examSubjectMapper;
    private EduKnowledgePointMapper knowledgePointMapper;
    private EduManagementService managementService;
    private EduQuestionBankService questionBankService;

    @BeforeEach
    void setUp() {
        service = new EduExamPaperBlueprintService();
        examSubjectMapper = mock(EduExamSubjectMapper.class);
        knowledgePointMapper = mock(EduKnowledgePointMapper.class);
        managementService = mock(EduManagementService.class);
        questionBankService = mock(EduQuestionBankService.class);
        ReflectionTestUtils.setField(service, "examSubjectMapper", examSubjectMapper);
        ReflectionTestUtils.setField(service, "knowledgePointMapper", knowledgePointMapper);
        ReflectionTestUtils.setField(service, "managementService", managementService);
        ReflectionTestUtils.setField(service, "questionBankService", questionBankService);
        ReflectionTestUtils.setField(service, "questionSnapshotService", new EduExamQuestionSnapshotService());

        EduExamDO exam = new EduExamDO().setId(900L).setSchoolId(7L).setSubjectId(300L).setGradeId(20L);
        when(managementService.getExam(900L)).thenReturn(exam);
        when(examSubjectMapper.selectByExamAndSubject(900L, 300L))
                .thenReturn(new EduExamSubjectDO().setId(1L).setFullScore(BigDecimal.valueOf(30)));
    }

    @Test
    void difficultyTargetsAreFilledAndScoreIsMatched() {
        when(questionBankService.listGeneratableQuestions(anyLong(), anyLong(), any(), anyInt()))
                .thenReturn(List.of(
                        question(1L, 1, 1), question(2L, 1, 1), question(3L, 1, 1),
                        question(4L, 1, 2), question(5L, 1, 2), question(6L, 1, 2),
                        question(7L, 1, 3), question(8L, 1, 3), question(9L, 1, 3)));

        EduExamPaperBlueprintRespVO result = service.preview(request(section("单选题", 1, 3, "10", 1, 1, 1)));

        assertThat(result.getQuestions()).hasSize(3);
        assertThat(result.getQuestions()).extracting("difficultyLevel")
                .containsExactlyInAnyOrder(1, 2, 3);
        assertThat(result.getScoreMatched()).isTrue();
        assertThat(result.getCountMatched()).isTrue();
        assertThat(result.getQuestions()).allMatch(item -> item.getContentFingerprint().length() == 64);
        assertThat(result.getWarnings()).isEmpty();
        assertThat(result.getSections().get(0).getFallbackUsed()).isFalse();
    }

    @Test
    void difficultyShortageFallsBackWithWarnings() {
        when(questionBankService.listGeneratableQuestions(anyLong(), anyLong(), any(), anyInt()))
                .thenReturn(List.of(
                        question(1L, 1, 1), question(2L, 1, 1), question(3L, 1, 1), question(4L, 1, 1)));
        when(examSubjectMapper.selectByExamAndSubject(900L, 300L))
                .thenReturn(new EduExamSubjectDO().setId(1L).setFullScore(BigDecimal.valueOf(100)));

        EduExamPaperBlueprintRespVO result = service.preview(request(section("单选题", 1, 3, "10", 1, 1, 1)));

        assertThat(result.getQuestions()).hasSize(3);
        assertThat(result.getSections().get(0).getFallbackUsed()).isTrue();
        assertThat(result.getWarnings()).anyMatch(text -> text.contains("难度题量不足"))
                .anyMatch(text -> text.contains("总分"));
    }

    @Test
    void knowledgePointPreferenceCoversRequestedPoints() {
        EduKnowledgePointDO point101 = new EduKnowledgePointDO().setId(101L)
                .setSchoolId(7L).setSubjectId(300L).setGradeId(20L).setName("集合");
        EduKnowledgePointDO point102 = new EduKnowledgePointDO().setId(102L)
                .setSchoolId(7L).setSubjectId(300L).setGradeId(20L).setName("函数");
        when(knowledgePointMapper.selectBatchIds(any()))
                .thenReturn(List.of(point101, point102));
        when(questionBankService.listGeneratableQuestions(anyLong(), anyLong(), any(), anyInt()))
                .thenReturn(List.of(
                        questionWithPoints(1L, List.of(101L)),
                        questionWithPoints(2L, List.of(101L)),
                        questionWithPoints(3L, List.of(102L)),
                        questionWithPoints(4L, List.of(102L))));

        EduExamPaperBlueprintReqVO.Section section = section("单选题", 1, 2, "10", null, null, null);
        section.setKnowledgePointIds(List.of(101L, 102L));
        EduExamPaperBlueprintRespVO result = service.preview(request(section));

        Set<Long> coveredPoints = result.getQuestions().stream()
                .flatMap(item -> item.getKnowledgePointIds().stream())
                .collect(Collectors.toSet());
        assertThat(coveredPoints).contains(101L, 102L);
        assertThat(result.getKnowledgeCoverage()).allMatch(item -> item.getMatchedCount() > 0);
    }

    @Test
    void knowledgePointShortageDoesNotSelectOutsideTheRequestedScope() {
        EduKnowledgePointDO point101 = new EduKnowledgePointDO().setId(101L)
                .setSchoolId(7L).setSubjectId(300L).setGradeId(20L).setName("集合");
        when(knowledgePointMapper.selectBatchIds(any())).thenReturn(List.of(point101));
        when(questionBankService.listGeneratableQuestions(anyLong(), anyLong(), any(), anyInt()))
                .thenReturn(List.of(
                        questionWithPoints(1L, List.of(101L)),
                        questionWithPoints(2L, List.of(101L)),
                        questionWithPoints(3L, List.of())));

        EduExamPaperBlueprintReqVO.Section section = section("单选题", 1, 3, "10", null, null, null);
        section.setKnowledgePointIds(List.of(101L));
        EduExamPaperBlueprintRespVO result = service.preview(request(section));

        assertThat(result.getQuestions()).hasSize(2);
        assertThat(result.getCountMatched()).isFalse();
        assertThat(result.getWarnings()).anyMatch(text -> text.contains("缺 1 题")
                && text.contains("未选用指定知识点以外的题目"));
        assertThat(result.getKnowledgeCoverage().get(0).getMatchedCount()).isEqualTo(2);
        assertThat(result.getSections().getFirst().getKnowledgeCoverage())
                .extracting(EduExamPaperBlueprintRespVO.KnowledgeCoverage::getMatchedCount).containsExactly(2);
    }

    @Test
    void actualScoreCanMatchWhileBlueprintIsIncomplete() {
        when(questionBankService.listGeneratableQuestions(anyLong(), anyLong(), any(), anyInt()))
                .thenReturn(List.of(question(1L, 1, 1), question(2L, 1, 2), question(3L, 1, 3)));

        var result = service.preview(request(section("单选题", 1, 4, "10", null, null, null)));

        assertThat(result.getScoreMatched()).isTrue();
        assertThat(result.getCountMatched()).isFalse();
        assertThat(result.getPlannedTotalScore()).isEqualByComparingTo("40");
        assertThat(result.getWarnings()).anyMatch(text -> text.contains("缺 1 题"));
    }

    @Test
    void overlappingSectionsReassignQuestionsToAvoidAnArtificialShortage() {
        when(knowledgePointMapper.selectBatchIds(any())).thenReturn(List.of(
                new EduKnowledgePointDO().setId(101L).setSchoolId(7L).setSubjectId(300L).setGradeId(20L).setName("集合"),
                new EduKnowledgePointDO().setId(102L).setSchoolId(7L).setSubjectId(300L).setGradeId(20L).setName("函数")));
        when(questionBankService.listGeneratableQuestions(anyLong(), anyLong(), any(), anyInt()))
                .thenReturn(List.of(questionWithPoints(1L, List.of(101L, 102L)),
                        questionWithPoints(2L, List.of(101L)), questionWithPoints(3L, List.of(102L))));
        var a = section("集合题", 1, 1, "10", null, null, null).setKnowledgePointIds(List.of(101L));
        var b = section("函数题", 1, 2, "10", null, null, null).setKnowledgePointIds(List.of(102L));

        for (int seed = 0; seed < 12; seed++) {
            var result = service.preview(request(a, b).setRandomSeed(seed));
            assertThat(result.getCountMatched()).isTrue();
            assertThat(result.getQuestions()).extracting(EduExamPaperBlueprintRespVO.QuestionItem::getSectionName)
                    .containsExactly("集合题", "函数题", "函数题");
            assertThat(result.getQuestions().getFirst().getQuestionId()).isEqualTo(2L);
        }
    }

    @Test
    void questionsAreNotReusedAcrossSections() {
        when(questionBankService.listGeneratableQuestions(anyLong(), anyLong(), any(), anyInt()))
                .thenReturn(List.of(
                        question(1L, 1, 1), question(2L, 1, 1),
                        question(3L, 2, 1), question(4L, 2, 1)));
        when(examSubjectMapper.selectByExamAndSubject(900L, 300L))
                .thenReturn(new EduExamSubjectDO().setId(1L).setFullScore(BigDecimal.valueOf(40)));

        EduExamPaperBlueprintRespVO result = service.preview(request(
                section("单选题", 1, 2, "10", null, null, null),
                section("多选题", 2, 2, "10", null, null, null)));

        assertThat(result.getQuestions()).hasSize(4);
        assertThat(result.getQuestions().stream().map(EduExamPaperBlueprintRespVO.QuestionItem::getQuestionId)
                .collect(Collectors.toSet())).hasSize(4);
    }

    @Test
    void difficultyTargetSumMustEqualCount() {
        when(questionBankService.listGeneratableQuestions(anyLong(), anyLong(), any(), anyInt()))
                .thenReturn(new ArrayList<>());

        assertThatThrownBy(() -> service.preview(request(
                section("单选题", 1, 3, "10", 1, 1, 2))))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("易/中/难数量之和必须等于题数");
    }

    private EduExamPaperBlueprintReqVO request(EduExamPaperBlueprintReqVO.Section... sections) {
        EduExamPaperBlueprintReqVO request = new EduExamPaperBlueprintReqVO();
        request.setExamId(900L);
        request.setSections(List.of(sections));
        request.setRandomSeed(7);
        return request;
    }

    private EduExamPaperBlueprintReqVO.Section section(String name, int type, int count, String score,
            Integer easy, Integer medium, Integer hard) {
        EduExamPaperBlueprintReqVO.Section section = new EduExamPaperBlueprintReqVO.Section();
        section.setSectionName(name);
        section.setQuestionType(type);
        section.setCount(count);
        section.setScore(new BigDecimal(score));
        section.setEasyCount(easy);
        section.setMediumCount(medium);
        section.setHardCount(hard);
        return section;
    }

    private EduQuestionDO question(Long id, int type, int difficulty) {
        return new EduQuestionDO().setId(id).setSchoolId(7L).setSubjectId(300L).setGradeId(20L)
                .setQuestionType(type).setDifficultyLevel(difficulty)
                .setStem("题干" + id).setStatus(0).setAuditStatus(2).setKnowledgePointIds(List.of());
    }

    private EduQuestionDO questionWithPoints(Long id, List<Long> pointIds) {
        return question(id, 1, 1).setKnowledgePointIds(pointIds);
    }
}
