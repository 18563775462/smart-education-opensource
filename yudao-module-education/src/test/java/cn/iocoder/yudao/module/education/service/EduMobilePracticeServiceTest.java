package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobilePracticeSubmitReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobilePracticeSubmitRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduKnowledgePointDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionBankDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionKnowledgeRelDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentPracticeAttemptDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduKnowledgePointMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionBankMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionKnowledgeRelMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentPracticeAttemptMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduSubjectMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWrongQuestionMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduMobilePracticeServiceTest {

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, EduQuestionDO.class);
        TableInfoHelper.initTableInfo(assistant, EduQuestionBankDO.class);
        TableInfoHelper.initTableInfo(assistant, EduKnowledgePointDO.class);
        TableInfoHelper.initTableInfo(assistant, EduWrongQuestionDO.class);
        TableInfoHelper.initTableInfo(assistant, EduQuestionKnowledgeRelDO.class);
    }

    @Test
    void objectiveAnswerIsAutoJudgedAndRecordedForCurrentStudent() {
        EduMobilePracticeService service = new EduMobilePracticeService();
        EduQuestionMapper questionMapper = mock(EduQuestionMapper.class);
        EduQuestionBankMapper bankMapper = mock(EduQuestionBankMapper.class);
        EduStudentPracticeAttemptMapper attemptMapper = mock(EduStudentPracticeAttemptMapper.class);
        ReflectionTestUtils.setField(service, "questionMapper", questionMapper);
        ReflectionTestUtils.setField(service, "questionBankMapper", bankMapper);
        ReflectionTestUtils.setField(service, "attemptMapper", attemptMapper);
        when(questionMapper.selectById(1L)).thenReturn(question(1, 1, "A"));
        when(bankMapper.selectById(100L)).thenReturn(bank());
        when(attemptMapper.insert(any(EduStudentPracticeAttemptDO.class))).thenAnswer(invocation -> {
            EduStudentPracticeAttemptDO row = invocation.getArgument(0);
            row.setId(50L);
            return 1;
        });

        EduMobilePracticeSubmitRespVO result = service.submit(student(), request(1L, "a"));

        assertThat(result.getAttemptId()).isEqualTo(50L);
        assertThat(result.getAutoJudged()).isTrue();
        assertThat(result.getCorrectFlag()).isTrue();
        assertThat(result.getCorrectAnswer()).isEqualTo("A");
        ArgumentCaptor<EduStudentPracticeAttemptDO> captor =
                ArgumentCaptor.forClass(EduStudentPracticeAttemptDO.class);
        verify(attemptMapper).insert(captor.capture());
        assertThat(captor.getValue().getStudentId()).isEqualTo(1L);
        assertThat(captor.getValue().getQuestionId()).isEqualTo(1L);
        assertThat(captor.getValue().getSchoolId()).isEqualTo(7L);
        assertThat(captor.getValue().getCorrectFlag()).isTrue();
        assertThat(captor.getValue().getAutoJudged()).isTrue();
        assertThat(captor.getValue().getDurationSeconds()).isEqualTo(12);
    }

    @Test
    void subjectiveAnswerIsNotAutoJudgedButStillShowsReference() {
        EduMobilePracticeService service = new EduMobilePracticeService();
        EduQuestionMapper questionMapper = mock(EduQuestionMapper.class);
        EduQuestionBankMapper bankMapper = mock(EduQuestionBankMapper.class);
        EduStudentPracticeAttemptMapper attemptMapper = mock(EduStudentPracticeAttemptMapper.class);
        ReflectionTestUtils.setField(service, "questionMapper", questionMapper);
        ReflectionTestUtils.setField(service, "questionBankMapper", bankMapper);
        ReflectionTestUtils.setField(service, "attemptMapper", attemptMapper);
        EduQuestionDO question = question(2, 5, "参考答案");
        question.setAnalysis("解析内容");
        when(questionMapper.selectById(2L)).thenReturn(question);
        when(bankMapper.selectById(100L)).thenReturn(bank());
        when(attemptMapper.insert(any(EduStudentPracticeAttemptDO.class))).thenAnswer(invocation -> {
            EduStudentPracticeAttemptDO row = invocation.getArgument(0);
            row.setId(51L);
            return 1;
        });

        EduMobilePracticeSubmitRespVO result = service.submit(student(), request(2L, "我的解答"));

        assertThat(result.getAutoJudged()).isFalse();
        assertThat(result.getCorrectFlag()).isNull();
        assertThat(result.getCorrectAnswer()).isEqualTo("参考答案");
        assertThat(result.getAnalysis()).isEqualTo("解析内容");
    }

    @Test
    void questionFromAnotherGradeIsRejected() {
        EduMobilePracticeService service = new EduMobilePracticeService();
        EduQuestionMapper questionMapper = mock(EduQuestionMapper.class);
        ReflectionTestUtils.setField(service, "questionMapper", questionMapper);
        EduQuestionDO question = question(3, 1, "A");
        question.setGradeId(21L);
        when(questionMapper.selectById(3L)).thenReturn(question);

        assertThatThrownBy(() -> service.submit(student(), request(3L, "A")))
                .hasMessageContaining("无权访问");
    }

    @Test
    void questionFromPersonalBankIsRejected() {
        EduMobilePracticeService service = new EduMobilePracticeService();
        EduQuestionMapper questionMapper = mock(EduQuestionMapper.class);
        EduQuestionBankMapper bankMapper = mock(EduQuestionBankMapper.class);
        ReflectionTestUtils.setField(service, "questionMapper", questionMapper);
        ReflectionTestUtils.setField(service, "questionBankMapper", bankMapper);
        when(questionMapper.selectById(4L)).thenReturn(question(4, 1, "A"));
        EduQuestionBankDO bank = bank();
        bank.setBankType(2);
        when(bankMapper.selectById(100L)).thenReturn(bank);

        assertThatThrownBy(() -> service.submit(student(), request(4L, "A")))
                .hasMessageContaining("无权访问");
    }

    @Test
    void recommendationsUseWrongQuestionKnowledgePointsAndExcludeWrongQuestion() {
        EduMobilePracticeService service = new EduMobilePracticeService();
        EduWrongQuestionMapper wrongQuestionMapper = mock(EduWrongQuestionMapper.class);
        EduQuestionKnowledgeRelMapper relationMapper = mock(EduQuestionKnowledgeRelMapper.class);
        EduKnowledgePointMapper pointMapper = mock(EduKnowledgePointMapper.class);
        EduQuestionBankMapper bankMapper = mock(EduQuestionBankMapper.class);
        EduQuestionMapper questionMapper = mock(EduQuestionMapper.class);
        EduSubjectMapper subjectMapper = mock(EduSubjectMapper.class);
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", wrongQuestionMapper);
        ReflectionTestUtils.setField(service, "knowledgeRelMapper", relationMapper);
        ReflectionTestUtils.setField(service, "knowledgePointMapper", pointMapper);
        ReflectionTestUtils.setField(service, "questionBankMapper", bankMapper);
        ReflectionTestUtils.setField(service, "questionMapper", questionMapper);
        ReflectionTestUtils.setField(service, "subjectMapper", subjectMapper);

        EduWrongQuestionDO wrong = new EduWrongQuestionDO().setId(1L).setSchoolId(7L)
                .setStudentId(1L).setQuestionId(10L).setSubjectId(300L).setWrongCount(3);
        when(wrongQuestionMapper.selectList(any())).thenReturn(List.of(wrong));
        when(relationMapper.selectListByQuestionIds(any())).thenReturn(List.of(
                relation(10L, 100L), relation(11L, 100L)));
        EduKnowledgePointDO point = new EduKnowledgePointDO().setId(100L).setSchoolId(7L)
                .setGradeId(20L).setSubjectId(300L).setStatus(0).setName("一元一次方程");
        when(pointMapper.selectBatchIds(any())).thenReturn(List.of(point));
        when(relationMapper.selectListByKnowledgePointIds(any())).thenReturn(List.of(
                relation(10L, 100L), relation(11L, 100L)));
        when(bankMapper.selectList(any())).thenReturn(List.of(bank()));
        EduQuestionDO recommended = question(11, 1, "B");
        when(questionMapper.selectList(any())).thenReturn(List.of(recommended));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(
                new EduSubjectDO().setId(300L).setSchoolId(7L).setName("数学").setStatus(0)));

        List<cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobilePracticeQuestionRespVO>
                result = service.getRecommendations(student(), 300L);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo(11L);
        assertThat(result.get(0).getKnowledgePointNames()).contains("一元一次方程");
    }

    private static EduQuestionKnowledgeRelDO relation(Long questionId, Long pointId) {
        return new EduQuestionKnowledgeRelDO().setQuestionId(questionId)
                .setKnowledgePointId(pointId).setSchoolId(7L);
    }

    private static EduStudentDO student() {
        return new EduStudentDO().setId(1L).setSchoolId(7L).setGradeId(20L).setClassId(30L);
    }

    private static EduQuestionBankDO bank() {
        return new EduQuestionBankDO().setId(100L).setSchoolId(7L).setGradeId(20L)
                .setStatus(0).setBankType(1).setName("公共题库");
    }

    private static EduQuestionDO question(long id, int type, String answer) {
        return new EduQuestionDO().setId(id).setSchoolId(7L).setGradeId(20L)
                .setSubjectId(300L).setBankId(100L).setQuestionType(type)
                .setStatus(0).setAuditStatus(2).setStem("题干")
                .setAnswer(answer);
    }

    private static EduMobilePracticeSubmitReqVO request(long questionId, String answer) {
        EduMobilePracticeSubmitReqVO request = new EduMobilePracticeSubmitReqVO();
        request.setQuestionId(questionId);
        request.setAnswerResult(answer);
        request.setDurationSeconds(12);
        return request;
    }
}
