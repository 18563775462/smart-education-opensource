package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileDailyQuizAnswerReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileDailyQuizAnswerRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileDailyQuizRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduDailyQuizDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduDailyQuizItemDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionBankDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionKnowledgeRelDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentPracticeAttemptDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduDailyQuizItemMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduDailyQuizMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduGradeMapper;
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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduMobileDailyQuizServiceTest {

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, EduDailyQuizDO.class);
        TableInfoHelper.initTableInfo(assistant, EduDailyQuizItemDO.class);
        TableInfoHelper.initTableInfo(assistant, EduQuestionDO.class);
        TableInfoHelper.initTableInfo(assistant, EduQuestionBankDO.class);
        TableInfoHelper.initTableInfo(assistant, EduQuestionKnowledgeRelDO.class);
        TableInfoHelper.initTableInfo(assistant, EduSubjectDO.class);
        TableInfoHelper.initTableInfo(assistant, EduWrongQuestionDO.class);
        TableInfoHelper.initTableInfo(assistant, EduStudentPracticeAttemptDO.class);
    }

    @Test
    void correctAnswerIsRecordedAndNextQuestionIsReturned() {
        EduMobileDailyQuizService service = new EduMobileDailyQuizService();
        EduDailyQuizMapper quizMapper = mock(EduDailyQuizMapper.class);
        EduDailyQuizItemMapper itemMapper = mock(EduDailyQuizItemMapper.class);
        EduStudentPracticeAttemptMapper attemptMapper =
                mock(EduStudentPracticeAttemptMapper.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        ReflectionTestUtils.setField(service, "quizMapper", quizMapper);
        ReflectionTestUtils.setField(service, "itemMapper", itemMapper);
        ReflectionTestUtils.setField(service, "practiceAttemptMapper", attemptMapper);
        ReflectionTestUtils.setField(service, "transactionTemplate", transactionTemplate);
        doAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            java.util.function.Consumer<org.springframework.transaction.TransactionStatus> action =
                    invocation.getArgument(0);
            action.accept(mock(org.springframework.transaction.TransactionStatus.class));
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());

        LocalDate today = LocalDate.now();
        EduDailyQuizDO quiz = new EduDailyQuizDO().setId(8L).setSchoolId(7L).setStudentId(1L)
                .setQuizDate(today).setQuestionCount(5).setAnsweredCount(0).setCorrectCount(0)
                .setStatus(0);
        EduDailyQuizItemDO answered = new EduDailyQuizItemDO().setId(9L).setQuizId(8L)
                .setStudentId(1L).setSchoolId(7L).setSeqNo(1).setSourceType(2)
                .setQuestionId(10L).setSubjectId(300L).setSubjectName("数学")
                .setQuestionType(1).setStem("题干").setCorrectAnswer("A")
                .setAnsweredTime(LocalDateTime.now()).setStudentAnswer("A").setCorrectFlag(true);
        EduDailyQuizItemDO next = new EduDailyQuizItemDO().setId(11L).setQuizId(8L)
                .setStudentId(1L).setSchoolId(7L).setSeqNo(2);
        EduDailyQuizDO updated = new EduDailyQuizDO().setId(8L).setSchoolId(7L).setStudentId(1L)
                .setQuizDate(today).setQuestionCount(5).setAnsweredCount(1).setCorrectCount(1)
                .setStatus(0);
        when(quizMapper.selectByStudentAndDate(anyLong(), any())).thenReturn(quiz);
        when(itemMapper.selectByQuizIdAndId(8L, 9L)).thenReturn(new EduDailyQuizItemDO()
                .setId(9L).setQuizId(8L).setStudentId(1L).setSchoolId(7L).setSeqNo(1)
                .setQuestionId(10L).setSubjectId(300L)
                .setQuestionType(1).setCorrectAnswer("A"));
        when(itemMapper.selectByQuizId(8L)).thenReturn(List.of(answered, next));
        when(quizMapper.selectById(8L)).thenReturn(updated);
        when(quizMapper.selectCompletedBeforeOrOn(anyLong(), any(), any(Integer.class)))
                .thenReturn(List.of());
        when(quizMapper.selectCompletedCount(1L)).thenReturn(1L);
        when(itemMapper.markAnsweredIfPending(anyLong(), any(), any(), any(), any()))
                .thenReturn(1);

        EduMobileDailyQuizAnswerRespVO result = service.answer(student(), request());

        assertThat(result.getCorrectFlag()).isTrue();
        assertThat(result.getCorrectAnswer()).isEqualTo("A");
        assertThat(result.getAnsweredCount()).isEqualTo(1);
        assertThat(result.getCorrectCount()).isEqualTo(1);
        assertThat(result.getCompleted()).isFalse();
        assertThat(result.getNextItemId()).isEqualTo(11L);
        ArgumentCaptor<EduStudentPracticeAttemptDO> captor =
                ArgumentCaptor.forClass(EduStudentPracticeAttemptDO.class);
        verify(attemptMapper).insert(captor.capture());
        assertThat(captor.getValue().getQuestionId()).isEqualTo(10L);
        assertThat(captor.getValue().getCorrectFlag()).isTrue();
        assertThat(captor.getValue().getAutoJudged()).isTrue();
        verify(quizMapper).incrementAnswered(eq(8L), eq(1), any());
    }

    @Test
    void notStartedQuizExposesStreakWithoutQuestions() {
        EduMobileDailyQuizService service = new EduMobileDailyQuizService();
        EduDailyQuizMapper quizMapper = mock(EduDailyQuizMapper.class);
        ReflectionTestUtils.setField(service, "quizMapper", quizMapper);
        LocalDate today = LocalDate.now();
        when(quizMapper.selectByStudentAndDate(1L, today)).thenReturn(null);
        when(quizMapper.selectCompletedBeforeOrOn(1L, today, 60)).thenReturn(List.of(
                new EduDailyQuizDO().setId(1L).setStudentId(1L).setQuizDate(today.minusDays(1))
                        .setStatus(1),
                new EduDailyQuizDO().setId(2L).setStudentId(1L).setQuizDate(today.minusDays(2))
                        .setStatus(1)));
        when(quizMapper.selectCompletedCount(1L)).thenReturn(2L);

        EduMobileDailyQuizRespVO result = service.getToday(student());

        assertThat(result.getStatus()).isEqualTo(EduMobileDailyQuizRespVO.STATUS_NOT_STARTED);
        assertThat(result.getQuestionCount()).isEqualTo(5);
        assertThat(result.getStreakDays()).isEqualTo(2);
        assertThat(result.getTotalCompletedDays()).isEqualTo(2);
        assertThat(result.getItems()).isEmpty();
    }

    private static EduStudentDO student() {
        return new EduStudentDO().setId(1L).setSchoolId(7L).setGradeId(20L).setClassId(30L);
    }

    private static EduMobileDailyQuizAnswerReqVO request() {
        EduMobileDailyQuizAnswerReqVO request = new EduMobileDailyQuizAnswerReqVO();
        request.setQuizId(8L);
        request.setItemId(9L);
        request.setAnswer("A");
        request.setDurationSeconds(15);
        return request;
    }
}
