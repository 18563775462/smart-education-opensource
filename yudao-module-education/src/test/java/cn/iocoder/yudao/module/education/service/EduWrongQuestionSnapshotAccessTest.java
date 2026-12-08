package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.datapermission.core.aop.DataPermissionContextHolder;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Only the parent-paper lookup may bypass CONTENT after a real SCORE-scoped record lookup. */
class EduWrongQuestionSnapshotAccessTest {
    private final EduAssessmentService service = new EduAssessmentService();
    private final EduExamQuestionRecordMapper records = mock(EduExamQuestionRecordMapper.class);
    private final EduExamPaperMapper papers = mock(EduExamPaperMapper.class);
    private final EduExamPaperQuestionMapper questions = mock(EduExamPaperQuestionMapper.class);
    private EduWrongQuestionDO wrong;
    private EduExamQuestionRecordDO record;
    private EduExamPaperQuestionDO question;

    @BeforeEach void setup() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), EduExamPaperDO.class);
        var management = mock(EduManagementService.class);
        var attempts = mock(EduWrongQuestionAttemptMapper.class);
        var students = mock(EduStudentMapper.class);
        var subjects = mock(EduSubjectMapper.class);
        Map.of("managementService", management, "wrongQuestionAttemptMapper", attempts,
                "studentMapper", students, "subjectMapper", subjects, "questionRecordMapper", records,
                "paperMapper", papers, "paperQuestionMapper", questions,
                "questionSnapshotService", new EduExamQuestionSnapshotService()).forEach(
                (field, value) -> ReflectionTestUtils.setField(service, field, value));
        when(management.getCurrentSchoolId()).thenReturn(7L);
        when(attempts.selectReviewEvidence(anyLong(), anyList())).thenReturn(List.of());
        when(students.selectBatchIds(anyCollection())).thenReturn(List.of());
        when(subjects.selectBatchIds(anyCollection())).thenReturn(List.of());
        wrong = new EduWrongQuestionDO().setId(1L).setSchoolId(7L).setStudentId(10L).setQuestionId(20L).setSubjectId(8L);
        record = new EduExamQuestionRecordDO().setId(2L).setSchoolId(7L).setStudentId(10L).setQuestionId(20L)
                .setPaperQuestionId(30L).setExamId(40L).setSubjectId(8L);
        question = new EduExamPaperQuestionDO().setId(30L).setSchoolId(7L).setQuestionId(20L).setPaperId(50L);
        new EduExamQuestionSnapshotService().capture(question, new EduQuestionDO().setId(20L).setSchoolId(7L)
                .setSubjectId(8L).setGradeId(9L).setQuestionType(6).setStem("本人历史冻结题干").setAnswer("secret"));
    }

    private void enrich() { ReflectionTestUtils.invokeMethod(service, "enrichWrongQuestions", List.of(wrong)); }

    @Test void noAuthorizedRecordNeverAttemptsPrivilegedParentLookup() {
        when(records.selectLatestWrongByStudentAndQuestion(10L, 20L)).thenAnswer(invocation -> {
            assertThat(DataPermissionContextHolder.get()).isNull();
            return null;
        });
        enrich();
        assertThat(wrong.getSnapshotStatus()).isEqualTo("LEGACY_UNVERIFIED");
        verifyNoInteractions(papers, questions);
    }

    @Test void mismatchingStudentSchoolOrQuestionNeverAttemptsParentLookup() {
        when(records.selectLatestWrongByStudentAndQuestion(10L, 20L)).thenReturn(record);
        for (String field : List.of("studentId", "schoolId", "questionId")) {
            Object previous = ReflectionTestUtils.getField(record, field);
            ReflectionTestUtils.setField(record, field, 999L);
            enrich();
            ReflectionTestUtils.setField(record, field, previous);
            assertThat(wrong.getQuestionStem()).isNull();
        }
        verifyNoInteractions(papers, questions);
    }

    @Test void exactParentLookupIsBoundedAndOnlyFrozenStemIsProjected() {
        when(records.selectLatestWrongByStudentAndQuestion(10L, 20L)).thenReturn(record);
        when(questions.selectById(30L)).thenReturn(question);
        when(papers.selectOne(any(Wrapper.class))).thenAnswer(invocation -> {
            assertThat(DataPermissionContextHolder.get()).isNotNull();
            assertThat(DataPermissionContextHolder.get().enable()).isFalse();
            LambdaQueryWrapper<EduExamPaperDO> query = invocation.getArgument(0);
            assertThat(query.getSqlSegment()).contains("id =", "school_id =", "exam_id =", "subject_id =");
            assertThat(query.getParamNameValuePairs().values()).containsExactlyInAnyOrder(50L, 7L, 40L, 8L);
            return new EduExamPaperDO().setId(50L).setSchoolId(7L).setExamId(40L).setSubjectId(8L).setGradeId(9L);
        });
        enrich();
        assertThat(wrong.getSnapshotStatus()).isEqualTo("CAPTURED");
        assertThat(wrong.getQuestionStem()).isEqualTo("本人历史冻结题干");
        assertThat(wrong.getSourcePaperQuestionId()).isEqualTo(30L);
        assertThat(DataPermissionContextHolder.get()).isNull();
    }
}
