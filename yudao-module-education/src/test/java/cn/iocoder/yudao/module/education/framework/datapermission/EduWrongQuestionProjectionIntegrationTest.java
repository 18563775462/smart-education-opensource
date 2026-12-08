package cn.iocoder.yudao.module.education.framework.datapermission;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.datapermission.core.aop.DataPermissionContextHolder;
import cn.iocoder.yudao.framework.datapermission.core.db.DataPermissionRuleHandler;
import cn.iocoder.yudao.framework.datapermission.core.rule.DataPermissionRuleFactoryImpl;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.config.TenantProperties;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.db.TenantDatabaseInterceptor;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionViewPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.EduWrongQuestionProjectionMapper;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.DataPermissionInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Real H2 SQL plus the production SCORE, tenant and pagination plugins; only scope resolution is mocked. */
class EduWrongQuestionProjectionIntegrationTest {

    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private SqlSession session;
    private EduWrongQuestionProjectionMapper mapper;
    private MockedStatic<SecurityFrameworkUtils> security;
    private LoginUser login;
    private EduDataScope scope;

    @BeforeEach
    void setup() throws Exception {
        TenantContextHolder.setTenantId(1L);
        TenantContextHolder.setIgnore(false);
        DataPermissionContextHolder.clear();
        security = mockStatic(SecurityFrameworkUtils.class, CALLS_REAL_METHODS);
        security.when(SecurityFrameworkUtils::getLoginUser).thenAnswer(ignored -> login);
        when(scopes.resolve(99L)).thenAnswer(ignored -> scope);
        useScope(teacher());

        var datasource = createDataSource();
        try (var connection = datasource.getConnection(); var statement = connection.createStatement()) {
            for (String table : List.of("edu_campus", "edu_subject")) {
                statement.execute("CREATE TABLE " + table + " (id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,status INT,deleted BOOLEAN)");
            }
            statement.execute("CREATE TABLE edu_grade (id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,campus_id BIGINT,status INT,deleted BOOLEAN)");
            statement.execute("CREATE TABLE edu_class (id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,campus_id BIGINT,grade_id BIGINT,status INT,deleted BOOLEAN)");
            statement.execute("CREATE TABLE edu_school_year (id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,start_date DATE,end_date DATE,status INT,deleted BOOLEAN)");
            statement.execute("CREATE TABLE edu_semester (id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,school_year_id BIGINT,semester_no INT,start_date DATE,end_date DATE,status INT,deleted BOOLEAN)");
            statement.execute("""
                    CREATE TABLE edu_exam (
                      id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,semester_id BIGINT,
                      grade_id BIGINT,class_id BIGINT,subject_id BIGINT,start_date DATE,end_date DATE,deleted BOOLEAN)
                    """);
            statement.execute("""
                    CREATE TABLE edu_exam_subject (
                      id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,exam_id BIGINT,subject_id BIGINT,
                      full_score DECIMAL(10,2),deleted BOOLEAN)
                    """);
            statement.execute("""
                    CREATE TABLE edu_exam_score (
                      id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,exam_id BIGINT,exam_subject_id BIGINT,
                      student_id BIGINT,subject_id BIGINT,grade_id BIGINT,class_id BIGINT,
                      final_score DECIMAL(10,2),absent_flag BOOLEAN,deleted BOOLEAN)
                    """);
            statement.execute("""
                    CREATE TABLE edu_exam_question_record (
                      id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,exam_id BIGINT,exam_subject_id BIGINT,
                      student_id BIGINT,subject_id BIGINT,grade_id BIGINT,class_id BIGINT,question_id BIGINT,
                      paper_question_id BIGINT,record_revision BIGINT,review_status INT,graded_time TIMESTAMP,
                      student_score DECIMAL(10,2),full_score DECIMAL(10,2),deleted BOOLEAN)
                    """);
            // Intentionally no edu_wrong_question, current question bank or current student table.
            statement.execute("INSERT INTO edu_campus VALUES (50,1,7,0,FALSE),(51,1,7,0,FALSE)");
            statement.execute("INSERT INTO edu_subject VALUES (60,1,7,0,FALSE),(61,1,7,0,FALSE),(62,1,7,0,FALSE)");
            statement.execute("INSERT INTO edu_grade VALUES (40,1,7,50,0,FALSE),(41,1,7,51,0,FALSE)");
            statement.execute("INSERT INTO edu_class VALUES (30,1,7,50,40,0,FALSE),(31,1,7,50,40,0,FALSE),(32,1,7,51,41,0,FALSE)");
            statement.execute("INSERT INTO edu_school_year VALUES (10,1,7,'2026-08-01','2027-07-31',0,FALSE),(20,1,7,'2024-08-01','2025-07-31',0,FALSE)");
            statement.execute("""
                    INSERT INTO edu_semester VALUES
                      (101,1,7,10,1,'2026-09-01','2027-01-31',0,FALSE),
                      (102,1,7,10,2,'2027-02-01','2027-06-30',0,FALSE),
                      (201,1,7,20,1,'2024-09-01','2025-01-31',0,FALSE)
                    """);
            statement.execute("""
                    INSERT INTO edu_exam VALUES
                      (1,1,7,101,40,30,60,'2026-10-01','2026-10-01',FALSE),
                      (2,1,7,102,40,30,60,'2027-03-01','2027-03-01',FALSE),
                      (3,1,7,101,40,31,60,'2026-10-01','2026-10-01',FALSE),
                      (4,1,7,101,40,30,61,'2026-10-01','2026-10-01',FALSE),
                      (5,1,7,102,40,31,61,'2027-03-01','2027-03-01',FALSE),
                      (6,1,7,101,40,31,61,'2026-10-01','2026-10-01',FALSE),
                      (7,1,7,102,40,30,61,'2027-03-01','2027-03-01',FALSE),
                      (8,1,7,101,41,32,62,'2026-10-01','2026-10-01',FALSE),
                      (9,2,7,101,40,30,60,'2026-10-01','2026-10-01',FALSE),
                      (10,1,8,101,40,30,60,'2026-10-01','2026-10-01',FALSE),
                      (11,1,7,101,40,NULL,60,'2026-10-01','2026-10-01',FALSE),
                      (12,1,7,201,40,30,60,'2024-10-01','2024-10-01',FALSE),
                      (13,1,7,101,40,30,60,'2026-10-02','2026-10-02',FALSE)
                    """);
            statement.execute("INSERT INTO edu_exam_subject SELECT id*100,tenant_id,school_id,id,subject_id,100,deleted FROM edu_exam");
        }
        var configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.setEnvironment(new Environment("projection-test", new JdbcTransactionFactory(), datasource));
        var assistant = new MapperBuilderAssistant(configuration, "wrong-projection-fixture");
        for (Class<?> type : List.of(EduCampusDO.class, EduGradeDO.class, EduClassDO.class, EduSubjectDO.class,
                EduAcademicYearDO.class, EduSemesterDO.class, EduExamDO.class, EduExamScoreDO.class,
                EduExamQuestionRecordDO.class, EduExamSubjectDO.class)) {
            TableInfoHelper.initTableInfo(assistant, type);
        }
        var plugins = new MybatisPlusInterceptor();
        plugins.addInnerInterceptor(new DataPermissionInterceptor(new DataPermissionRuleHandler(
                new DataPermissionRuleFactoryImpl(List.of(new EduDataPermissionRule(scopes))))));
        plugins.addInnerInterceptor(new TenantLineInnerInterceptor(new TenantDatabaseInterceptor(new TenantProperties())));
        plugins.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        configuration.addInterceptor(plugins);
        configuration.addMapper(EduWrongQuestionProjectionMapper.class);
        session = new MybatisSqlSessionFactoryBuilder().build(configuration).openSession();
        mapper = session.getMapper(EduWrongQuestionProjectionMapper.class);
    }

    @AfterEach
    void cleanup() {
        try {
            if (session != null) {
                try {
                    if (retainFixture()) session.commit(true);
                } finally {
                    session.close();
                }
            }
        } finally {
            if (security != null) security.close();
            TenantContextHolder.clear();
            DataPermissionContextHolder.clear();
        }
    }

    protected DataSource createDataSource() throws Exception {
        return new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
    }

    protected boolean retainFixture() {
        return false;
    }

    @Test
    void unauthorizedLatestEvidenceCannotAffectCountOrReplaceTheLatestAuthorizedSource() throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        evidence(130, 13, 501, 600, "2026-10-10 10:00:00");
        // Same logical question in a different term, class, subject, tenant and school.
        for (long exam : List.of(2L, 3L, 4L, 9L, 10L, 12L)) {
            evidence(exam * 1000, exam, 501, 600, "2028-01-01 10:00:00");
        }
        var result = page(new EduWrongQuestionViewPageReqVO(), 1, 20);
        assertThat(result.getTotal()).isEqualTo(1);
        assertThat(result.getRecords()).singleElement().satisfies(row -> {
            assertThat(row.getWrongCount()).isEqualTo(2L);
            assertThat(row.getSourceRecordId()).isEqualTo(130L); // Stable id tie-breaker.
            assertThat(row.getSourceRecordRevision()).isEqualTo(0L);
            assertThat(row.getSourceExamId()).isEqualTo(13L);
            assertThat(row.getSourceExamSubjectId()).isEqualTo(1300L);
            assertThat(row.getSourcePaperQuestionId()).isEqualTo(1130L);
            assertThat(row.getTenantId()).isEqualTo(1L);
            assertThat(row.getSchoolId()).isEqualTo(7L);
            assertThat(row.getStudentId()).isEqualTo(501L);
            assertThat(row.getSubjectId()).isEqualTo(60L);
            assertThat(row.getQuestionId()).isEqualTo(600L);
            assertThat(row.getGradeId()).isEqualTo(40L);
            assertThat(row.getClassId()).isEqualTo(30L);
            assertThat(row.getSourceScore()).isEqualByComparingTo("2");
            assertThat(row.getSourceFullScore()).isEqualByComparingTo("10");
            assertThat(row.getLatestReviewedTime()).isEqualTo(LocalDateTime.of(2026, 10, 10, 10, 0));
        });
        assertThat(DataPermissionContextHolder.get()).isNull();
    }

    @Test
    void actualPaginationCountsGroupsBeforeLimitAndHasStableOrderingAndEmptyLastPage() throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        evidence(130, 13, 501, 600, "2026-10-11 10:00:00");
        evidence(140, 1, 501, 601, "2026-10-10 10:00:00");
        evidence(150, 1, 502, 600, "2026-10-10 10:00:00");
        evidence(200, 2, 501, 602, "2028-01-01 10:00:00");
        var request = new EduWrongQuestionViewPageReqVO();
        for (int number = 1; number <= 3; number++) {
            var result = page(request, number, 1);
            assertThat(result.getTotal()).isEqualTo(3);
            assertThat(result.getRecords()).extracting(EduWrongQuestionProjectionRow::getSourceRecordId)
                    .containsExactly(List.of(130L, 140L, 150L).get(number - 1));
        }
        var exhausted = page(request, 4, 1);
        assertThat(exhausted.getTotal()).isEqualTo(3);
        assertThat(exhausted.getRecords()).isEmpty();
    }

    @Test
    void optionalFiltersApplyBeforeGroupingAndUseTheOriginalExamAndHistoricalRecordLocation() throws Exception {
        useScope(identity().setAllSchool(true));
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        evidence(200, 2, 501, 600, "2027-03-10 10:00:00");
        evidence(300, 3, 501, 600, "2026-10-11 10:00:00");
        evidence(400, 4, 502, 601, "2026-10-10 10:00:00");
        evidence(800, 8, 503, 602, "2026-10-10 10:00:00");
        var request = new EduWrongQuestionViewPageReqVO();
        request.setStudentId(501L);
        request.setSubjectId(60L);
        request.setGradeId(40L);
        request.setClassId(30L);
        request.setSemesterId(101L);
        assertThat(page(request, 1, 20).getRecords()).singleElement().satisfies(row -> {
            assertThat(row.getSourceRecordId()).isEqualTo(100L);
            assertThat(row.getWrongCount()).isEqualTo(1L);
        });
        request.setSemesterId(null);
        assertThat(page(request, 1, 20).getRecords()).singleElement().satisfies(row -> {
            assertThat(row.getSourceRecordId()).isEqualTo(200L);
            assertThat(row.getWrongCount()).isEqualTo(2L);
        });
        request.setExamId(1L);
        assertThat(page(request, 1, 20).getRecords()).extracting(EduWrongQuestionProjectionRow::getSourceRecordId)
                .containsExactly(100L);
        request.setSemesterId(102L);
        assertThat(page(request, 1, 20).getTotal()).isZero();
        request.setExamId(null);
        request.setSemesterId(null);
        request.setClassId(999L); // No current-class lookup is available or allowed in this fixture.
        assertThat(page(request, 1, 20).getTotal()).isZero();
    }

    @Test
    void revisionZeroAndZeroStudentAndFinalScoresAreValidReviewedLossEvidence() throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        execute("UPDATE edu_exam_question_record SET student_score=0,record_revision=0 WHERE id=100");
        execute("UPDATE edu_exam_score SET final_score=0 WHERE id=100");
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getRecords()).singleElement().satisfies(row -> {
            assertThat(row.getSourceScore()).isEqualByComparingTo("0");
            assertThat(row.getSourceRecordRevision()).isZero();
            assertThat(row.getWrongCount()).isEqualTo(1L);
        });
    }

    @Test
    void regradingUpdatesTheSourceButDoesNotCreateAnotherObservation() throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        evidence(130, 13, 501, 600, "2026-10-11 10:00:00");
        execute("UPDATE edu_exam_question_record SET record_revision=3,graded_time='2026-10-12 10:00:00' WHERE id=100");
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getRecords()).singleElement().satisfies(row -> {
            assertThat(row.getWrongCount()).isEqualTo(2L);
            assertThat(row.getSourceRecordId()).isEqualTo(100L);
            assertThat(row.getSourceRecordRevision()).isEqualTo(3L);
        });
    }

    @Test
    void regradedFullCreditAndNewlyAbsentScoresDisappearFromBothCountAndSource() throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        evidence(130, 13, 501, 600, "2026-10-11 10:00:00");
        execute("UPDATE edu_exam_question_record SET student_score=full_score,record_revision=1 WHERE id=130");
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getRecords()).singleElement().satisfies(row -> {
            assertThat(row.getWrongCount()).isEqualTo(1L);
            assertThat(row.getSourceRecordId()).isEqualTo(100L);
        });
        execute("UPDATE edu_exam_score SET absent_flag=TRUE WHERE id=100");
        var result = page(new EduWrongQuestionViewPageReqVO(), 1, 20);
        assertThat(result.getTotal()).isZero();
        assertThat(result.getRecords()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"campus", "grade", "class"})
    void explicitLocationManagersStayInsideTheirOwnManagedBoundary(String kind) throws Exception {
        var manager = identity();
        switch (kind) {
            case "campus" -> manager.getManagedCampusIds().add(50L);
            case "grade" -> manager.getManagedGradeIds().add(40L);
            case "class" -> manager.getManagedClassIds().add(30L);
        }
        useScope(manager);
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        evidence(200, 3, 502, 600, "2026-10-10 10:00:00");
        evidence(300, 8, 503, 600, "2026-10-11 10:00:00");
        evidence(400, 4, 501, 600, "2026-10-10 10:00:00");
        var result = page(new EduWrongQuestionViewPageReqVO(), 1, 20);
        var expected = "class".equals(kind) ? List.of(100L, 400L) : List.of(100L, 200L, 400L);
        assertThat(result.getTotal()).isEqualTo(expected.size());
        assertThat(result.getRecords()).extracting(EduWrongQuestionProjectionRow::getSourceRecordId)
                .containsExactlyInAnyOrderElementsOf(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"review_status=0", "review_status=2", "review_status=NULL", "record_revision=-1",
            "record_revision=NULL", "graded_time=NULL", "full_score=0", "full_score=-1", "full_score=NULL",
            "student_score=-1", "student_score=10", "student_score=11", "student_score=NULL", "full_score=101",
            "question_id=0", "question_id=NULL", "paper_question_id=0", "paper_question_id=NULL", "deleted=TRUE"})
    void invalidRecordEvidenceIsExcludedFromBothCountAndLatestSource(String invalid) throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        evidence(130, 13, 501, 600, "2026-10-11 10:00:00");
        execute("UPDATE edu_exam_question_record SET " + invalid + " WHERE id=130");
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getRecords()).singleElement().satisfies(row -> {
            assertThat(row.getSourceRecordId()).isEqualTo(100L);
            assertThat(row.getWrongCount()).isEqualTo(1L);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"absent_flag=TRUE", "absent_flag=NULL", "final_score=-1", "final_score=NULL", "final_score=101",
            "deleted=TRUE", "exam_id=2", "exam_subject_id=200", "student_id=502", "subject_id=61",
            "grade_id=41", "class_id=31", "tenant_id=2", "school_id=8"})
    void scoreMustExistAndMatchEveryRecordIdentityDimension(String invalid) throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        execute("UPDATE edu_exam_score SET " + invalid + " WHERE id=100");
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getTotal()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"tenant_id=2", "school_id=8", "exam_id=2", "subject_id=61", "deleted=TRUE",
            "full_score=NULL", "full_score=0", "full_score=-1", "full_score=9"})
    void actualExamSubjectMustMatchRecordIdentityExamAndSubject(String invalid) throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        execute("UPDATE edu_exam_subject SET " + invalid + " WHERE id=100");
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getTotal()).isZero();
    }

    @Test
    void matchingForeignExamSubjectOnBothRecordAndScoreCannotBorrowAnotherExamTotal() throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        execute("UPDATE edu_exam_question_record SET exam_subject_id=200 WHERE id=100");
        execute("UPDATE edu_exam_score SET exam_subject_id=200 WHERE id=100");
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getTotal()).isZero();
    }

    @Test
    void anotherValidExamSubjectOfTheSameExamCannotProvideTheMissingMatchingScore() throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        execute("INSERT INTO edu_exam_subject VALUES (101,1,7,1,60,100,FALSE)");
        execute("UPDATE edu_exam_score SET exam_subject_id=101 WHERE id=100");
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getTotal()).isZero();
    }

    @Test
    void missingScoreOrExamSubjectOrOriginalExamFailsClosed() throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        evidence(130, 13, 501, 601, "2026-10-10 10:00:00");
        evidence(110, 11, 501, 602, "2026-10-10 10:00:00");
        execute("DELETE FROM edu_exam_score WHERE id=100");
        execute("DELETE FROM edu_exam_subject WHERE id=1300");
        execute("DELETE FROM edu_exam WHERE id=11");
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getTotal()).isZero();
    }

    @Test
    void subjectManagerAndExactTeacherGrantRemainAUnionWithoutTermClassSubjectCartesianProducts() throws Exception {
        var mixed = identity();
        mixed.getManagedSubjectIds().add(60L);
        mixed.getTeachingExamGrants().add(grant(102L, 31L, 61L));
        useScope(mixed);
        for (long exam : List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 12L)) {
            evidence(exam * 100, exam, 501, 600, "2026-10-10 10:00:00");
        }
        var result = page(new EduWrongQuestionViewPageReqVO(), 1, 20);
        assertThat(result.getTotal()).isEqualTo(2);
        assertThat(result.getRecords()).extracting(EduWrongQuestionProjectionRow::getSubjectId).containsExactly(60L, 61L);
        assertThat(result.getRecords().get(0).getWrongCount()).isEqualTo(4L);
        assertThat(result.getRecords().get(0).getSourceRecordId()).isEqualTo(1200L);
        assertThat(result.getRecords().get(1).getWrongCount()).isEqualTo(1L);
        assertThat(result.getRecords().get(1).getSourceRecordId()).isEqualTo(500L);
    }

    @Test
    void twoTeacherGrantsKeepTheirOwnSemesterClassAndSubjectTuples() throws Exception {
        var two = teacher();
        two.getTeachingExamGrants().add(grant(102L, 31L, 61L));
        useScope(two);
        for (long exam : List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L)) {
            evidence(exam * 100, exam, 501, 600, "2026-10-10 10:00:00");
        }
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getRecords())
                .extracting(EduWrongQuestionProjectionRow::getSourceRecordId).containsExactly(100L, 500L);
    }

    @Test
    void originalGradeExamUsesTheRecordHistoricalClassInsteadOfOpeningEveryClass() throws Exception {
        evidence(100, 11, 501, 600, "2026-10-10 10:00:00");
        evidence(200, 11, 502, 600, "2026-10-11 10:00:00");
        execute("UPDATE edu_exam_question_record SET class_id=31 WHERE id=200");
        execute("UPDATE edu_exam_score SET class_id=31 WHERE id=200");
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getRecords())
                .extracting(EduWrongQuestionProjectionRow::getSourceRecordId).containsExactly(100L);
    }

    @Test
    void explicitHistoricGrantWorksAndCurrentReferenceSetsDoNotAuthorizeAnything() throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        evidence(1200, 12, 501, 600, "2024-10-10 10:00:00");
        var historic = identity();
        historic.getTeachingExamGrants().add(grant(201L, 30L, 60L));
        useScope(historic);
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getRecords())
                .extracting(EduWrongQuestionProjectionRow::getSourceRecordId).containsExactly(1200L);
        var references = identity().setBroadTeachingContent(true);
        references.getClassIds().add(30L);
        references.getGradeIds().add(40L);
        references.getSubjectIds().add(60L);
        references.getStudentIds().add(501L);
        references.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(60L, 30L));
        useScope(references);
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getTotal()).isZero();
    }

    @Test
    void realTenantInterceptorStillRejectsContradictoryExplicitTenantEvenWithAllSchoolScope() throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        useScope(identity().setAllSchool(true));
        TenantContextHolder.setTenantId(2L);
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getTotal()).isZero();
    }

    @Test
    void revokedMetadataAndMissingScopeIdentityDenyBeforeGrouping() throws Exception {
        evidence(100, 1, 501, 600, "2026-10-10 10:00:00");
        execute("UPDATE edu_semester SET status=1 WHERE id=101");
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getTotal()).isZero();
        useScope(identity().setAllSchool(true).setSchoolId(null));
        assertThat(page(new EduWrongQuestionViewPageReqVO(), 1, 20).getTotal()).isZero();
    }

    private IPage<EduWrongQuestionProjectionRow> page(EduWrongQuestionViewPageReqVO request, long number, long size) {
        return mapper.selectPage(new Page<>(number, size), 1L, 7L, request);
    }

    private EduDataScope identity() {
        return new EduDataScope().setUserId(99L).setTenantId(1L).setSchoolId(7L);
    }

    private EduDataScope teacher() {
        var value = identity();
        value.getTeachingExamGrants().add(grant(101L, 30L, 60L));
        return value;
    }

    private EduDataScope.TeachingExamGrant grant(Long term, Long clazz, Long subject) {
        return new EduDataScope.TeachingExamGrant(1L, 7L, term, 50L, 40L, clazz, subject);
    }

    private void useScope(EduDataScope next) {
        scope = next;
        login = new LoginUser().setId(99L).setUserType(UserTypeEnum.ADMIN.getValue()).setTenantId(1L);
        if (session != null) session.clearCache();
    }

    private void evidence(long id, long exam, long student, long question, String gradedTime) throws Exception {
        execute("INSERT INTO edu_exam_score SELECT " + id + ",e.tenant_id,e.school_id,e.id,e.id*100," + student
                + ",e.subject_id,e.grade_id,COALESCE(e.class_id,30),70,FALSE,FALSE FROM edu_exam e WHERE e.id=" + exam
                + " AND NOT EXISTS (SELECT 1 FROM edu_exam_score s WHERE s.exam_id=e.id AND s.student_id=" + student + ")");
        execute("INSERT INTO edu_exam_question_record SELECT " + id + ",e.tenant_id,e.school_id,e.id,e.id*100," + student
                + ",e.subject_id,e.grade_id,COALESCE(e.class_id,30)," + question + "," + (id + 1000)
                + ",0,1,TIMESTAMP '" + gradedTime + "',2,10,FALSE FROM edu_exam e WHERE e.id=" + exam);
    }

    private void execute(String sql) throws Exception {
        try (var statement = session.getConnection().createStatement()) {
            statement.executeUpdate(sql);
        }
        session.clearCache();
    }
}
