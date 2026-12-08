package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.datapermission.core.aop.DataPermissionContextHolder;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EduWrongQuestionViewServiceTest {
    private final EduWrongQuestionViewService service = new EduWrongQuestionViewService();
    private final EduWrongQuestionProjectionMapper projection = mock(EduWrongQuestionProjectionMapper.class);
    private final EduWrongQuestionMapper wrongQuestions = mock(EduWrongQuestionMapper.class);
    private final EduClassMapper classes = mock(EduClassMapper.class);
    private final EduGradeMapper grades = mock(EduGradeMapper.class);
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private final EduManagementService management = mock(EduManagementService.class);
    private final EduAssessmentService assessment = mock(EduAssessmentService.class);
    private final SecurityFrameworkService permissions = mock(SecurityFrameworkService.class);
    private final EduStudentMapper students = mock(EduStudentMapper.class);
    private final EduGuardianMapper guardians = mock(EduGuardianMapper.class);
    private final EduSubjectMapper subjects = mock(EduSubjectMapper.class);
    private final EduExamPaperQuestionMapper questions = mock(EduExamPaperQuestionMapper.class);
    private final EduExamPaperMapper papers = mock(EduExamPaperMapper.class);
    private final EduDataScope scope = new EduDataScope().setUserId(99L).setTenantId(1L).setSchoolId(7L)
            .setContentManagementAllowed(true);
    private LoginUser user;
    private EduWrongQuestionProjectionRow row;
    private EduExamPaperQuestionDO question;
    private EduExamPaperDO paper;

    @BeforeEach void setup() {
        for (Class<?> entity : List.of(EduStudentDO.class, EduGuardianDO.class, EduSubjectDO.class,
                EduExamPaperQuestionDO.class, EduExamPaperDO.class)) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "view-test"), entity);
        }
        ReflectionTestUtils.setField(service, "projectionMapper", projection);
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", wrongQuestions);
        ReflectionTestUtils.setField(service, "classMapper", classes);
        ReflectionTestUtils.setField(service, "gradeMapper", grades);
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
        ReflectionTestUtils.setField(service, "managementService", management);
        ReflectionTestUtils.setField(service, "assessmentService", assessment);
        ReflectionTestUtils.setField(service, "securityFrameworkService", permissions);
        ReflectionTestUtils.setField(service, "studentMapper", students);
        ReflectionTestUtils.setField(service, "guardianMapper", guardians);
        ReflectionTestUtils.setField(service, "subjectMapper", subjects);
        ReflectionTestUtils.setField(service, "paperQuestionMapper", questions);
        ReflectionTestUtils.setField(service, "paperMapper", papers);
        ReflectionTestUtils.setField(service, "snapshotService", new EduExamQuestionSnapshotService());
        scope.getTeacherIds().add(70L);
        when(scopes.resolveCurrent()).thenReturn(scope);
        when(management.getCurrentSchoolId()).thenReturn(7L);
        when(students.selectCount(any())).thenReturn(0L);
        when(guardians.selectCount(any())).thenReturn(0L);
        when(students.selectList(any(Wrapper.class))).thenReturn(List.of());
        when(subjects.selectList(any(Wrapper.class))).thenReturn(List.of());
        when(permissions.hasAnyPermissions("edu:analysis:wrong-question:query")).thenReturn(true);
        TenantContextHolder.setTenantId(1L);
        user = new LoginUser().setId(99L).setTenantId(1L).setUserType(UserTypeEnum.ADMIN.getValue());
        SecurityFrameworkUtils.setLoginUser(user, new MockHttpServletRequest());
        row = new EduWrongQuestionProjectionRow().setTenantId(1L).setSchoolId(7L).setStudentId(101L)
                .setSubjectId(60L).setQuestionId(20L).setGradeId(40L).setClassId(30L).setWrongCount(2L)
                .setLatestReviewedTime(LocalDateTime.of(2026, 5, 1, 9, 0))
                .setSourceRecordId(201L).setSourceRecordRevision(0L).setSourceExamId(202L)
                .setSourceExamSubjectId(203L).setSourcePaperQuestionId(204L)
                .setSourceScore(BigDecimal.ZERO).setSourceFullScore(BigDecimal.TEN);
        when(projection.selectPage(any(), eq(1L), eq(7L), any())).thenAnswer(invocation -> {
            assertThat(DataPermissionContextHolder.get()).isNull();
            return new Page<EduWrongQuestionProjectionRow>(1, 10, 1).setRecords(List.of(row));
        });
        question = new EduExamPaperQuestionDO().setId(204L).setSchoolId(7L).setPaperId(205L)
                .setQuestionId(20L).setScore(BigDecimal.TEN);
        question.setTenantId(1L);
        new EduExamQuestionSnapshotService().capture(question, new EduQuestionDO().setId(20L).setSchoolId(7L)
                .setSubjectId(60L).setGradeId(40L).setQuestionType(6).setStem("授权冻结题干")
                .setAnswer("hidden-answer").setAnalysis("hidden-analysis"));
        paper = new EduExamPaperDO().setId(205L).setSchoolId(7L).setExamId(202L).setExamSubjectId(203L)
                .setSubjectId(60L).setGradeId(40L);
        paper.setTenantId(1L);
    }

    @AfterEach void cleanup() {
        TenantContextHolder.clear(); SecurityContextHolder.clearContext(); DataPermissionContextHolder.clear();
    }
    private EduWrongQuestionViewPageRespVO page() { return service.getPage(new EduWrongQuestionViewPageReqVO()); }

    @ParameterizedTest
    @ValueSource(strings = {"anonymous", "member", "foreign-tenant", "tenant-ignore", "row-ignore", "visit"})
    void rejectsUntrustedExecutionBeforeQuery(String type) {
        switch (type) {
            case "anonymous" -> SecurityContextHolder.clearContext();
            case "member" -> user.setUserType(UserTypeEnum.MEMBER.getValue());
            case "foreign-tenant" -> TenantContextHolder.setTenantId(2L);
            case "tenant-ignore" -> TenantContextHolder.setIgnore(true);
            case "row-ignore" -> DataPermissionUtils.addDisableDataPermission();
            case "visit" -> user.setVisitTenantId(2L);
        }
        assertThatThrownBy(this::page).isInstanceOf(ServiceException.class);
        verifyNoInteractions(projection, assessment, scopes, students, guardians);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "foreign-user", "foreign-tenant", "school-changed", "portal", "self", "not-staff"})
    void rejectsStaleOrPortalScope(String type) {
        switch (type) {
            case "missing" -> when(scopes.resolveCurrent()).thenReturn(null);
            case "foreign-user" -> scope.setUserId(100L);
            case "foreign-tenant" -> scope.setTenantId(2L);
            case "school-changed" -> when(management.getCurrentSchoolId()).thenReturn(8L);
            case "portal" -> scope.setContentManagementAllowed(false);
            case "self" -> scope.getSelfStudentIds().add(101L);
            case "not-staff" -> scope.getTeacherIds().clear();
        }
        assertThatThrownBy(this::page).isInstanceOf(ServiceException.class);
        verifyNoInteractions(projection, assessment, students, guardians);
    }

    @ParameterizedTest
    @ValueSource(strings = {"student", "guardian", "null-probe", "negative-probe", "permission"})
    void mixedPortalRolesAndUnusableProbesNeverGainAllSchoolView(String type) {
        scope.setAllSchool(true);
        switch (type) {
            case "student" -> when(students.selectCount(any())).thenReturn(1L);
            case "guardian" -> when(guardians.selectCount(any())).thenReturn(1L);
            case "null-probe" -> when(students.selectCount(any())).thenReturn(null);
            case "negative-probe" -> when(guardians.selectCount(any())).thenReturn(-1L);
            case "permission" -> when(permissions.hasAnyPermissions("edu:analysis:wrong-question:query")).thenReturn(false);
        }
        assertThatThrownBy(this::page).isInstanceOf(ServiceException.class);
        verifyNoInteractions(projection, assessment, questions, papers);
        assertThat(DataPermissionContextHolder.get()).isNull();
    }

    @Test void mixedSubjectManagerUsesScopedViewWithoutLifetimeCountersAndEmptyPageStillExplainsScope() {
        scope.getManagedSubjectIds().add(61L);
        var result = page();
        assertThat(result.dataScope()).isEqualTo("AUTHORIZED_EXAM_RECORDS");
        assertThat(result.canEditReview()).isFalse(); assertThat(result.canRecordAttempt()).isFalse();
        var value = result.list().getFirst();
        assertThat(value.getId()).isNull(); assertThat(value.getMasterStatus()).isNull();
        assertThat(value.getReviewEvidence()).isNull(); assertThat(value.getLastWrongTime()).isNull();
        assertThat(value.getWrongCount()).isEqualTo(2);
        assertThat(value.getLatestReviewedTime()).isEqualTo(row.getLatestReviewedTime());
        assertThat(value.getSourceRecordRevision()).isZero();
        when(projection.selectPage(any(), anyLong(), anyLong(), any()))
                .thenReturn(new Page<EduWrongQuestionProjectionRow>(1, 10, 0).setRecords(List.of()));
        result = page();
        assertThat(result.list()).isEmpty(); assertThat(result.dataScope()).isEqualTo("AUTHORIZED_EXAM_RECORDS");
        assertThat(result.scopeNote()).contains("不是学生全历史累计");
        verifyNoInteractions(assessment);
    }

    @Test void progressFilterAndInvalidPaginationAreExplicitErrorsNotEmptyResults() {
        var request = new EduWrongQuestionViewPageReqVO();
        request.setMasterStatus(0);
        assertThatThrownBy(() -> service.getPage(request)).isInstanceOf(ServiceException.class).hasMessageContaining("复练标记筛选");
        request.setMasterStatus(null); request.setPageSize(-1);
        assertThatThrownBy(() -> service.getPage(request)).isInstanceOf(ServiceException.class);
        request.setPageSize(201);
        assertThatThrownBy(() -> service.getPage(request)).isInstanceOf(ServiceException.class);
        request.setPageSize(10); request.setStudentId(-1L);
        assertThatThrownBy(() -> service.getPage(request)).isInstanceOf(ServiceException.class);
        verifyNoInteractions(projection, assessment);
    }

    @Test void allSchoolKeepsExistingCumulativeWorkflowAndFeaturePermission() {
        scope.setAllSchool(true);
        var evidence = new EduWrongQuestionEvidenceRespVO();
        var wrong = new EduWrongQuestionDO().setId(9L).setStudentId(101L).setSubjectId(60L).setQuestionId(20L)
                .setWrongCount(99).setMasterStatus(1).setReviewEvidence(evidence);
        when(assessment.getWrongQuestionPage(any())).thenReturn(new PageResult<>(List.of(wrong), 1L));
        var result = page();
        assertThat(result.dataScope()).isEqualTo("LIFETIME_AGGREGATE");
        assertThat(result.canEditReview()).isTrue(); assertThat(result.canRecordAttempt()).isFalse();
        assertThat(result.list().getFirst().getId()).isEqualTo(9);
        assertThat(result.list().getFirst().getReviewEvidence()).isSameAs(evidence);
        when(permissions.hasAnyPermissions("edu:analysis:wrong-question:attempt")).thenReturn(true);
        assertThat(page().list().getFirst().isCanRecordAttempt()).isTrue();
        var request = new EduWrongQuestionViewPageReqVO(); request.setSemesterId(101L);
        assertThatThrownBy(() -> service.getPage(request)).isInstanceOf(ServiceException.class).hasMessageContaining("累计视图");
        verifyNoInteractions(projection, questions, papers);
    }

    @Test void scopedGroupSummaryUsesProjectionAndNeverTurnsAggregateIntoWritableRows() {
        scope.getManagedSubjectIds().add(61L);
        var group = new EduWrongQuestionGroupRow().setGroupId(30L).setWrongCount(4L)
                .setStudentCount(2L).setQuestionCount(3L).setLatestTime(LocalDateTime.of(2026, 5, 2, 9, 0));
        when(projection.selectGroupSummary(eq(1L), eq(7L), eq("CLASS"), any())).thenReturn(List.of(group));
        var clazz = new EduClassDO().setId(30L).setName("一班").setGradeId(40L);
        clazz.setTenantId(1L); clazz.setSchoolId(7L);
        var grade = new EduGradeDO().setId(40L).setName("初一");
        grade.setTenantId(1L); grade.setSchoolId(7L);
        when(classes.selectBatchIds(any())).thenReturn(List.of(clazz));
        when(grades.selectBatchIds(any())).thenReturn(List.of(grade));
        var request = new EduWrongQuestionGroupSummaryReqVO(); request.setDimension(" class ");
        var result = service.getGroupSummary(request);
        assertThat(result.dataScope()).isEqualTo("AUTHORIZED_EXAM_RECORDS");
        assertThat(result.canEditReview()).isFalse();
        assertThat(result.list()).hasSize(1);
        var value = result.list().getFirst();
        assertThat(value.getDimension()).isEqualTo("CLASS");
        assertThat(value.getGroupName()).isEqualTo("初一 · 一班");
        assertThat(value.getWrongCount()).isEqualTo(4L);
        assertThat(value.getStudentCount()).isEqualTo(2);
        assertThat(value.getPendingCount()).isNull();
        request.setDimension("UNKNOWN");
        assertThatThrownBy(() -> service.getGroupSummary(request)).isInstanceOf(ServiceException.class)
                .hasMessageContaining("聚合维度");
        request.setDimension("CLASS"); request.setMasterStatus(0);
        assertThatThrownBy(() -> service.getGroupSummary(request)).isInstanceOf(ServiceException.class)
                .hasMessageContaining("复练标记筛选");
    }

    @Test void lifetimeGroupSummaryAggregatesCumulativeRecordsAndRejectsExamSplit() {
        scope.setAllSchool(true);
        var group = new EduWrongQuestionGroupRow().setGroupId(60L).setWrongCount(7L)
                .setStudentCount(3L).setQuestionCount(5L).setPendingCount(2L);
        when(wrongQuestions.selectGroupSummary(eq(1L), eq(7L), eq("SUBJECT"), any())).thenReturn(List.of(group));
        var subject = new EduSubjectDO().setName("数学");
        subject.setId(60L); subject.setTenantId(1L); subject.setSchoolId(7L);
        when(subjects.selectBatchIds(any())).thenReturn(List.of(subject));
        var request = new EduWrongQuestionGroupSummaryReqVO(); request.setDimension("SUBJECT");
        var result = service.getGroupSummary(request);
        assertThat(result.dataScope()).isEqualTo("LIFETIME_AGGREGATE");
        assertThat(result.canEditReview()).isTrue();
        var value = result.list().getFirst();
        assertThat(value.getGroupName()).isEqualTo("数学");
        assertThat(value.getWrongCount()).isEqualTo(7L);
        assertThat(value.getStudentCount()).isEqualTo(3);
        assertThat(value.getPendingCount()).isEqualTo(2);
        assertThat(value.getLatestTime()).isNull();
        request.setSemesterId(101L);
        assertThatThrownBy(() -> service.getGroupSummary(request)).isInstanceOf(ServiceException.class)
                .hasMessageContaining("累计视图");
        verifyNoInteractions(projection);
    }

    @Test void foreignProjectionNeverReachesPrivilegedLabelOrParentReads() {
        row.setTenantId(2L);
        assertThatThrownBy(this::page).isInstanceOf(ServiceException.class);
        verify(students, never()).selectList(any(Wrapper.class));
        verifyNoInteractions(subjects, questions, papers);
    }

    @Test void labelsAreLimitedToAuthorizedStudentsAndNeverExposeTheirContactOrCurrentLocation() {
        when(students.selectCount(any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<EduStudentDO> query = invocation.getArgument(0);
            assertThat(query.getSqlSegment()).contains("tenant_id =", "school_id =", "user_id =");
            assertThat(query.getParamNameValuePairs().values()).containsExactlyInAnyOrder(1L, 7L, 99L);
            assertThat(DataPermissionContextHolder.get().enable()).isFalse();
            assertThat(TenantContextHolder.isIgnore()).isFalse(); return 0L;
        });
        when(students.selectList(any(Wrapper.class))).thenAnswer(invocation -> {
            LambdaQueryWrapper<EduStudentDO> query = invocation.getArgument(0);
            assertThat(query.getSqlSelect()).doesNotContain("mobile", "id_card", "class_id");
            assertThat(query.getSqlSegment()).contains("tenant_id =", "school_id =", "id IN");
            assertThat(query.getParamNameValuePairs().values()).containsExactlyInAnyOrder(1L, 7L, 101L);
            assertThat(DataPermissionContextHolder.get().enable()).isFalse();
            var student = new EduStudentDO().setId(101L).setSchoolId(7L).setName("合成学生").setStudentNo("TEST-101");
            student.setTenantId(1L); return List.of(student);
        });
        assertThat(page().list().getFirst().getStudentName()).isEqualTo("合成学生");
        assertThat(DataPermissionContextHolder.get()).isNull();
    }

    @Test void onlyExactAuthorizedParentCanHydrateFrozenStemWithoutAnswersOrCumulativeMetadata() {
        when(questions.selectOne(any(Wrapper.class))).thenReturn(question);
        when(papers.selectOne(any(Wrapper.class))).thenAnswer(invocation -> {
            LambdaQueryWrapper<EduExamPaperDO> query = invocation.getArgument(0);
            assertThat(query.getSqlSegment()).contains("tenant_id =", "school_id =", "exam_id =", "exam_subject_id =", "subject_id =", "grade_id =");
            assertThat(query.getParamNameValuePairs().values()).containsExactlyInAnyOrder(205L, 1L, 7L, 202L, 203L, 60L, 40L);
            assertThat(DataPermissionContextHolder.get().enable()).isFalse();
            assertThat(TenantContextHolder.isIgnore()).isFalse(); return paper;
        });
        var value = page().list().getFirst();
        assertThat(value.getSnapshotStatus()).isEqualTo("CAPTURED");
        assertThat(value.getQuestionStem()).isEqualTo("授权冻结题干");
        assertThat(value.getSourcePaperQuestionId()).isEqualTo(204);
        assertThat(JsonUtils.toJsonString(value)).doesNotContain("hidden-answer", "hidden-analysis", "snapshotJson", "sourceId", "createTime");
        assertThat(DataPermissionContextHolder.get()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"tenantId", "schoolId", "examId", "examSubjectId", "subjectId", "gradeId", "id"})
    void incorrectParentNeverExposesSnapshotText(String field) {
        when(questions.selectOne(any(Wrapper.class))).thenReturn(question);
        ReflectionTestUtils.setField(paper, field, 999L);
        when(papers.selectOne(any(Wrapper.class))).thenReturn(paper);
        var value = page().list().getFirst();
        assertThat(value.getSnapshotStatus()).isEqualTo("CORRUPT");
        assertThat(value.getQuestionStem()).isNull();
    }

    @Test void missingSourceInvalidScoreAndCorruptSnapshotDoNotFallBackToQuestionBank() {
        assertThat(page().list().getFirst().getSnapshotStatus()).isEqualTo("LEGACY_UNVERIFIED");
        when(questions.selectOne(any(Wrapper.class))).thenReturn(question);
        question.setScore(BigDecimal.ONE);
        assertThat(page().list().getFirst().getSnapshotStatus()).isEqualTo("CORRUPT");
        verifyNoInteractions(papers);
        question.setScore(BigDecimal.TEN).setSnapshotHash("invalid");
        when(papers.selectOne(any(Wrapper.class))).thenReturn(paper);
        var value = page().list().getFirst();
        assertThat(value.getSnapshotStatus()).isEqualTo("CORRUPT"); assertThat(value.getQuestionStem()).isNull();
    }
}
