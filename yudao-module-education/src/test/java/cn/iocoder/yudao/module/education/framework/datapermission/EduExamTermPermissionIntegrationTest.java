package cn.iocoder.yudao.module.education.framework.datapermission;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.datapermission.core.aop.DataPermissionContextHolder;
import cn.iocoder.yudao.framework.datapermission.core.db.DataPermissionRuleHandler;
import cn.iocoder.yudao.framework.datapermission.core.rule.DataPermissionRuleFactoryImpl;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.config.TenantProperties;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.db.TenantDatabaseInterceptor;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.EduExamMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduExamScoreMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWrongQuestionMapper;
import cn.iocoder.yudao.module.education.service.EduAssessmentService;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.DataPermissionInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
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
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** Real SQL permission + tenant + pagination plugins; synthetic H2 only, no application or model calls. */
class EduExamTermPermissionIntegrationTest {

    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private SqlSession session;
    private ProbeMapper probe;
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
        useScope(identity());

        var datasource = new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (var connection = datasource.getConnection(); var statement = connection.createStatement()) {
            for (String table : List.of("edu_campus", "edu_subject")) {
                statement.execute("CREATE TABLE " + table + " (id BIGINT PRIMARY KEY, tenant_id BIGINT, school_id BIGINT, status INT, deleted BOOLEAN)");
            }
            statement.execute("CREATE TABLE edu_grade (id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,campus_id BIGINT,status INT,deleted BOOLEAN)");
            statement.execute("CREATE TABLE edu_class (id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,campus_id BIGINT,grade_id BIGINT,status INT,deleted BOOLEAN)");
            statement.execute("CREATE TABLE edu_school_year (id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,start_date DATE,end_date DATE,status INT,deleted BOOLEAN)");
            statement.execute("CREATE TABLE edu_semester (id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,school_year_id BIGINT,semester_no INT,start_date DATE,end_date DATE,status INT,deleted BOOLEAN)");
            statement.execute("""
                    CREATE TABLE edu_exam (
                      id BIGINT PRIMARY KEY, tenant_id BIGINT, school_id BIGINT, semester_id BIGINT,
                      code VARCHAR(64), exam_name VARCHAR(100), exam_type INT, grade_id BIGINT, class_id BIGINT, subject_id BIGINT,
                      start_date DATE, end_date DATE, publish_status INT, archive_status INT, organizer VARCHAR(100),
                      remark VARCHAR(100),
                      creator VARCHAR(64), updater VARCHAR(64), create_time TIMESTAMP, update_time TIMESTAMP,
                      deleted BOOLEAN DEFAULT FALSE)
                    """);
            statement.execute("""
                    CREATE TABLE edu_exam_score (
                      id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,exam_id BIGINT,exam_subject_id BIGINT,
                      subject_id BIGINT,student_id BIGINT,grade_id BIGINT,class_id BIGINT,objective_score DECIMAL(10,2),
                      subjective_score DECIMAL(10,2),final_score DECIMAL(10,2),absent_flag BOOLEAN DEFAULT FALSE,
                      review_status INT,review_user_id BIGINT,review_time TIMESTAMP,remark VARCHAR(100),
                      creator VARCHAR(64),updater VARCHAR(64),create_time TIMESTAMP,update_time TIMESTAMP,
                      deleted BOOLEAN DEFAULT FALSE)
                    """);
            for (String table : List.of("edu_exam_question_record", "edu_exam_rank_snapshot")) {
                statement.execute("CREATE TABLE " + table + " (id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,exam_id BIGINT,subject_id BIGINT,student_id BIGINT,grade_id BIGINT,class_id BIGINT,deleted BOOLEAN)");
            }
            statement.execute("CREATE TABLE edu_wrong_question (id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,student_id BIGINT,subject_id BIGINT,grade_id BIGINT,class_id BIGINT,source_type INT,source_id BIGINT,wrong_count INT,deleted BOOLEAN,question_id BIGINT,latest_wrong_time TIMESTAMP,master_status INT DEFAULT 0,update_time TIMESTAMP)");
            statement.execute("CREATE TABLE edu_exam_subject (id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,exam_id BIGINT,subject_id BIGINT,deleted BOOLEAN)");
            statement.execute("INSERT INTO edu_campus VALUES (50,1,7,0,FALSE),(51,1,7,0,FALSE)");
            statement.execute("INSERT INTO edu_subject VALUES (60,1,7,0,FALSE),(61,1,7,0,FALSE)");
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
                    INSERT INTO edu_exam
                      (id,tenant_id,school_id,semester_id,exam_name,exam_type,grade_id,class_id,subject_id,start_date,end_date,publish_status,deleted) VALUES
                      (1,1,7,101,'SYNTHETIC-1',1,40,30,60,'2026-10-01','2026-10-01',1,FALSE),
                      (2,1,7,102,'SYNTHETIC-2',1,40,30,60,'2027-03-01','2027-03-01',1,FALSE),
                      (3,1,7,101,'SYNTHETIC-3',1,40,30,61,'2026-10-01','2026-10-01',1,FALSE),
                      (4,1,7,101,'SYNTHETIC-4',1,40,31,60,'2026-10-01','2026-10-01',1,FALSE),
                      (5,1,7,101,'SYNTHETIC-5',1,40,NULL,60,'2026-10-02','2026-10-02',1,FALSE),
                      (6,1,7,101,'SYNTHETIC-6',1,41,32,60,'2026-10-01','2026-10-01',1,FALSE),
                      (7,1,7,102,'SYNTHETIC-7',1,40,31,61,'2027-03-01','2027-03-01',1,FALSE),
                      (8,1,7,101,'SYNTHETIC-8',1,40,31,61,'2026-10-01','2026-10-01',1,FALSE),
                      (9,1,7,102,'SYNTHETIC-9',1,40,30,61,'2027-03-01','2027-03-01',1,FALSE),
                      (10,1,7,NULL,'SYNTHETIC-10',1,40,30,60,'2026-10-01','2026-10-01',1,FALSE),
                      (11,1,7,999,'SYNTHETIC-11',1,40,30,60,'2026-10-01','2026-10-01',1,FALSE),
                      (12,1,7,201,'SYNTHETIC-12',1,40,30,60,'2024-10-01','2024-10-01',1,FALSE),
                      (13,1,8,101,'SYNTHETIC-13',1,40,30,60,'2026-10-01','2026-10-01',1,FALSE),
                      (14,2,7,101,'SYNTHETIC-14',1,40,30,60,'2026-10-01','2026-10-01',1,FALSE),
                      (15,1,7,101,'SYNTHETIC-15',1,40,30,60,'2026-10-01','2026-10-01',1,TRUE)
                    """);
            statement.execute("""
                    INSERT INTO edu_exam_score
                      (id,tenant_id,school_id,exam_id,subject_id,student_id,grade_id,class_id,final_score,deleted) VALUES
                      (101,1,7,1,60,501,40,30,70,FALSE),(201,1,7,2,60,501,40,30,999,FALSE),
                      (301,1,7,3,61,501,40,30,900,FALSE),(401,1,7,4,60,502,40,31,800,FALSE),
                      (501,1,7,5,60,501,40,30,80,FALSE),(502,1,7,5,60,502,40,31,700,FALSE),
                      (601,1,7,6,60,503,41,32,600,FALSE),(701,1,7,7,61,502,40,31,90,FALSE),
                      (801,1,7,8,61,502,40,31,800,FALSE),(901,1,7,9,61,501,40,30,900,FALSE),
                      (1001,1,7,10,60,501,40,30,1000,FALSE),(1101,1,7,11,60,501,40,30,1100,FALSE),
                      (1201,1,7,12,60,501,40,30,60,FALSE),
                      (1301,1,8,1,60,501,40,30,9999,FALSE),(1401,2,7,1,60,501,40,30,9999,FALSE),
                      (1501,1,7,1,60,501,40,30,9999,TRUE),
                      (1601,1,7,1,61,501,40,30,9999,FALSE),(1701,1,7,1,60,502,40,31,9999,FALSE),
                      (1801,1,7,1,60,501,41,30,9999,FALSE),(1901,1,7,999,60,501,40,30,9999,FALSE),
                      (2001,1,7,15,60,501,40,30,9999,FALSE)
                    """);
            for (String table : List.of("edu_exam_question_record", "edu_exam_rank_snapshot")) {
                statement.execute("INSERT INTO " + table + " SELECT id,tenant_id,school_id,exam_id,subject_id,student_id,grade_id,class_id,deleted FROM edu_exam_score");
            }
            statement.execute("INSERT INTO edu_exam_rank_snapshot VALUES (9991,1,7,5,NULL,501,40,30,FALSE)");
            statement.execute("""
                    INSERT INTO edu_wrong_question (id,tenant_id,school_id,student_id,subject_id,grade_id,class_id,source_type,source_id,wrong_count,deleted) VALUES
                      (100,1,7,501,60,40,30,1,1,99,FALSE),
                      (101,1,7,501,60,40,30,1,2,100,FALSE),
                      (102,1,7,502,61,40,31,2,1,200,FALSE),
                      (103,2,7,501,60,40,30,1,1,999,FALSE),
                      (104,1,8,501,60,40,30,1,1,999,FALSE)
                    """);
            statement.execute("UPDATE edu_wrong_question SET question_id=id+500,latest_wrong_time='2026-10-10 10:00:00'");
            statement.execute("INSERT INTO edu_exam_subject SELECT id*100+1,tenant_id,school_id,id,subject_id,deleted FROM edu_exam");
        }
        var configuration = new MybatisConfiguration();
        configuration.setEnvironment(new Environment("test", new JdbcTransactionFactory(), datasource));
        var assistant = new MapperBuilderAssistant(configuration, "term-permission-fixture");
        for (Class<?> type : List.of(EduCampusDO.class, EduGradeDO.class, EduClassDO.class, EduSubjectDO.class,
                EduAcademicYearDO.class, EduSemesterDO.class, EduExamQuestionRecordDO.class,
                EduWrongQuestionDO.class, EduExamRankSnapshotDO.class, EduExamSubjectDO.class)) {
            TableInfoHelper.initTableInfo(assistant, type);
        }
        var plugins = new MybatisPlusInterceptor();
        plugins.addInnerInterceptor(new DataPermissionInterceptor(new DataPermissionRuleHandler(
                new DataPermissionRuleFactoryImpl(List.of(new EduDataPermissionRule(scopes))))));
        plugins.addInnerInterceptor(new TenantLineInnerInterceptor(new TenantDatabaseInterceptor(new TenantProperties())));
        plugins.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        configuration.addInterceptor(plugins);
        configuration.addMapper(EduExamMapper.class);
        configuration.addMapper(EduExamScoreMapper.class);
        configuration.addMapper(EduWrongQuestionMapper.class);
        configuration.addMapper(ProbeMapper.class);
        session = new MybatisSqlSessionFactoryBuilder().build(configuration).openSession();
        probe = session.getMapper(ProbeMapper.class);
    }

    @AfterEach
    void cleanup() {
        if (session != null) session.close();
        if (security != null) security.close();
        TenantContextHolder.clear();
        DataPermissionContextHolder.clear();
    }

    @Test
    void teacherDirectoryAndAllThreeExamBoundScoreTablesUseTheSameExactGrant() {
        useScope(teacher());
        assertThat(probe.exams()).containsExactly(1L, 5L);
        assertThat(probe.scores()).containsExactly(101L, 501L);
        assertThat(probe.records()).containsExactly(101L, 501L);
        assertThat(probe.ranks()).containsExactly(101L, 501L);
        assertThat(probe.examSubjects()).containsExactly(101L, 501L);
        assertThat(session.getMapper(EduExamMapper.class).selectById(1L)).isNotNull();
        assertThat(session.getMapper(EduExamMapper.class).selectById(2L)).isNull();
        assertThat(session.getMapper(EduExamScoreMapper.class).selectById(201L)).isNull();
    }

    @Test
    void secondGrantDoesNotCreateSemesterSubjectClassCartesianProducts() {
        var teacher = teacher();
        teacher.getTeachingExamGrants().add(grant(102L, 50L, 40L, 31L, 61L));
        useScope(teacher);
        assertThat(probe.exams()).containsExactly(1L, 5L, 7L);
        assertThat(probe.scores()).containsExactly(101L, 501L, 701L);
        assertThat(probe.records()).containsExactly(101L, 501L, 701L);
        assertThat(probe.ranks()).containsExactly(101L, 501L, 701L);
    }

    @Test
    void historicExplicitGrantIsNotReplacedByCurrentSemesterOrTodaysDates() {
        var historic = identity();
        historic.getTeachingExamGrants().add(grant(201L, 50L, 40L, 30L, 60L));
        useScope(historic);
        assertThat(probe.exams()).containsExactly(12L);
        assertThat(probe.scores()).containsExactly(1201L);
    }

    @Test
    void oldReferenceSetsAndTermlessPairsNeverSubstituteForAnExplicitExamGrant() {
        var reference = identity().setBroadTeachingContent(true);
        reference.getClassIds().add(30L);
        reference.getGradeIds().add(40L);
        reference.getCampusIds().add(50L);
        reference.getSubjectIds().add(60L);
        reference.getStudentIds().add(501L);
        reference.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(60L, 30L));
        reference.getTeachingSubjectGradePairs().add(new EduDataScope.SubjectGradePair(60L, 40L));
        useScope(reference);
        assertThat(probe.exams()).isEmpty();
        assertThat(probe.scores()).isEmpty();
        assertThat(probe.records()).isEmpty();
        assertThat(probe.ranks()).isEmpty();
    }

    @Test
    void actualExamAndScorePagesCountOnlyAuthorizedRowsBeforeLimit() {
        useScope(teacher());
        var request = page();
        request.setPageSize(1);
        var exams = session.getMapper(EduExamMapper.class);
        var scores = session.getMapper(EduExamScoreMapper.class);
        assertThat(exams.selectPage(request).getTotal()).isEqualTo(2);
        assertThat(exams.selectPage(request).getList()).extracting(EduExamDO::getId).containsExactly(5L);
        assertThat(scores.selectPage(request).getTotal()).isEqualTo(2);
        assertThat(scores.selectPage(request).getList()).extracting(EduExamScoreDO::getId).containsExactly(501L);
        request.setPageNo(2);
        assertThat(exams.selectPage(request).getList()).extracting(EduExamDO::getId).containsExactly(1L);
        assertThat(scores.selectPage(request).getList()).extracting(EduExamScoreDO::getId).containsExactly(101L);
        request.setPageNo(3);
        assertThat(exams.selectPage(request).getTotal()).isEqualTo(2);
        assertThat(exams.selectPage(request).getList()).isEmpty();
        assertThat(scores.selectPage(request).getTotal()).isEqualTo(2);
        assertThat(scores.selectPage(request).getList()).isEmpty();
    }

    @Test
    void aggregateCountSumAverageAndJoinExcludeEveryExtremeForeignTermOrMismatchedRow() {
        useScope(teacher());
        Map<String, Object> aggregate = probe.scoreStats();
        assertThat(((Number) aggregate.get("ROW_COUNT")).longValue()).isEqualTo(2);
        assertThat(new BigDecimal(aggregate.get("TOTAL_SCORE").toString())).isEqualByComparingTo("150");
        assertThat(new BigDecimal(aggregate.get("AVERAGE_SCORE").toString())).isEqualByComparingTo("75");
        assertThat(probe.joinedScoreIds()).containsExactly(101L, 501L);
    }

    @Test
    void aliasesIncludingThePrivateHelperAliasAreCorrelatedSafelyWithoutRecursiveExpansion() {
        useScope(teacher());
        assertThat(probe.examAliasCollision()).containsExactly(1L, 5L);
        assertThat(probe.scoreAliasCollision()).containsExactly(101L, 501L);
        assertThat(probe.wrongAliasCollision()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"term-disabled", "term-deleted", "term-foreign-school", "term-foreign-tenant",
            "term-missing-year", "term-reversed", "term-outside-year", "year-disabled", "year-deleted",
            "class-disabled", "class-deleted", "class-campus-mismatch", "grade-disabled", "grade-campus-mismatch",
            "campus-disabled", "subject-disabled", "exam-outside-term", "exam-reversed", "exam-null-date"})
    void unusableUnderlyingMetadataFailsClosedInsteadOfTreatingAStoredGrantAsSufficient(String invalid) throws Exception {
        useScope(teacher());
        String sql = switch (invalid) {
            case "term-disabled" -> "UPDATE edu_semester SET status=1 WHERE id=101";
            case "term-deleted" -> "UPDATE edu_semester SET deleted=TRUE WHERE id=101";
            case "term-foreign-school" -> "UPDATE edu_semester SET school_id=8 WHERE id=101";
            case "term-foreign-tenant" -> "UPDATE edu_semester SET tenant_id=2 WHERE id=101";
            case "term-missing-year" -> "UPDATE edu_semester SET school_year_id=999 WHERE id=101";
            case "term-reversed" -> "UPDATE edu_semester SET start_date='2027-02-01' WHERE id=101";
            case "term-outside-year" -> "UPDATE edu_semester SET start_date='2026-01-01' WHERE id=101";
            case "year-disabled" -> "UPDATE edu_school_year SET status=1 WHERE id=10";
            case "year-deleted" -> "UPDATE edu_school_year SET deleted=TRUE WHERE id=10";
            case "class-disabled" -> "UPDATE edu_class SET status=1 WHERE id=30";
            case "class-deleted" -> "UPDATE edu_class SET deleted=TRUE WHERE id=30";
            case "class-campus-mismatch" -> "UPDATE edu_class SET campus_id=51 WHERE id=30";
            case "grade-disabled" -> "UPDATE edu_grade SET status=1 WHERE id=40";
            case "grade-campus-mismatch" -> "UPDATE edu_grade SET campus_id=51 WHERE id=40";
            case "campus-disabled" -> "UPDATE edu_campus SET status=1 WHERE id=50";
            case "subject-disabled" -> "UPDATE edu_subject SET status=1 WHERE id=60";
            case "exam-outside-term" -> "UPDATE edu_exam SET end_date='2028-01-01' WHERE id IN (1,5)";
            case "exam-reversed" -> "UPDATE edu_exam SET start_date='2027-01-01',end_date='2026-09-01' WHERE id IN (1,5)";
            case "exam-null-date" -> "UPDATE edu_exam SET start_date=NULL WHERE id IN (1,5)";
            default -> throw new IllegalArgumentException(invalid);
        };
        execute(sql);
        assertThat(probe.exams()).isEmpty();
        assertThat(probe.scores()).isEmpty();
        assertThat(probe.records()).isEmpty();
        assertThat(probe.ranks()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"null-term", "zero-term", "foreign-school", "foreign-tenant"})
    void malformedOrOtherIdentityGrantCannotAuthorizeRows(String invalid) {
        var value = identity();
        value.getTeachingExamGrants().add(switch (invalid) {
            case "null-term" -> grant(null, 50L, 40L, 30L, 60L);
            case "zero-term" -> grant(0L, 50L, 40L, 30L, 60L);
            case "foreign-school" -> new EduDataScope.TeachingExamGrant(1L, 8L, 101L, 50L, 40L, 30L, 60L);
            case "foreign-tenant" -> new EduDataScope.TeachingExamGrant(2L, 7L, 101L, 50L, 40L, 30L, 60L);
            default -> throw new IllegalArgumentException(invalid);
        });
        useScope(value);
        assertThat(probe.exams()).isEmpty();
        assertThat(probe.scores()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-school", "missing-tenant", "zero-school", "zero-tenant"})
    void evenAllSchoolCannotBypassMissingScopeIdentity(String invalid) {
        var value = identity().setAllSchool(true);
        switch (invalid) {
            case "missing-school" -> value.setSchoolId(null);
            case "missing-tenant" -> value.setTenantId(null);
            case "zero-school" -> value.setSchoolId(0L);
            case "zero-tenant" -> value.setTenantId(0L);
            default -> throw new IllegalArgumentException(invalid);
        }
        useScope(value);
        assertThat(probe.exams()).isEmpty();
        assertThat(probe.scores()).isEmpty();
        assertThat(probe.examSubjects()).isEmpty();
        assertThat(probe.wrong()).isEmpty();
    }

    @Test
    void allSchoolStillHasSchoolTenantDeletedAndSourceRelationBaseline() {
        useScope(identity().setAllSchool(true));
        assertThat(probe.exams()).containsExactly(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L, 12L);
        assertThat(probe.scores()).containsExactly(101L, 201L, 301L, 401L, 501L, 502L, 601L, 701L,
                801L, 901L, 1001L, 1101L, 1201L);
        assertThat(probe.ranks()).contains(9991L).doesNotContain(1301L, 1401L, 1501L, 1601L, 1701L, 1801L, 1901L, 2001L);
        assertThat(probe.wrong()).containsExactly(100L, 101L, 102L);
    }

    @Test
    void subjectManagementSpansTermsButNeverOtherSubjectsOrNullSubjectTotalRanks() {
        var value = identity();
        value.getManagedSubjectIds().add(60L);
        useScope(value);
        assertThat(probe.exams()).containsExactly(1L, 2L, 4L, 5L, 6L, 10L, 11L, 12L);
        assertThat(probe.scores()).containsExactly(101L, 201L, 401L, 501L, 502L, 601L, 1001L, 1101L, 1201L);
        assertThat(probe.ranks()).doesNotContain(9991L, 301L, 701L, 801L, 901L);
        assertThat(probe.wrong()).containsExactly(100L, 101L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"campus", "grade", "class"})
    void explicitWholeSubjectLocationManagementKeepsItsOwnScopeAndGradeExamStudentSlice(String kind) {
        var value = identity().setBroadTeachingContent(true);
        if ("campus".equals(kind)) value.getManagedCampusIds().add(50L);
        if ("grade".equals(kind)) value.getManagedGradeIds().add(40L);
        if ("class".equals(kind)) {
            value.getManagedClassIds().add(30L);
            value.getManagedClassLocations().add(new EduDataScope.ManagedClassLocation(50L, 40L, 30L));
        }
        useScope(value);
        assertThat(probe.exams()).contains(1L, 2L, 3L, 5L, 9L, 12L).doesNotContain(6L, 13L, 14L, 15L);
        assertThat(probe.ranks()).contains(9991L);
        if ("class".equals(kind)) {
            assertThat(probe.exams()).doesNotContain(4L, 7L, 8L);
            assertThat(probe.scores()).doesNotContain(401L, 502L, 701L, 801L);
        } else {
            assertThat(probe.scores()).contains(401L, 502L, 701L, 801L);
        }
        // Cumulative wrong counters are not a term-scoped evidence projection.
        assertThat(probe.wrong()).isEmpty();
    }

    @Test
    void mixedCampusManagementAndOtherCampusOwnTeachingRemainAUnionNotWholeClassExpansion() {
        var value = teacher().setBroadTeachingContent(true);
        value.getManagedCampusIds().add(51L);
        value.getCampusIds().addAll(List.of(50L, 51L));
        value.getGradeIds().add(40L);
        value.getClassIds().add(30L);
        value.getReferenceGradeIds().add(40L);
        useScope(value);
        assertThat(probe.exams()).containsExactly(1L, 5L, 6L);
        assertThat(probe.scores()).containsExactly(101L, 501L, 601L);
        assertThat(probe.exams()).doesNotContain(2L, 3L, 9L);
    }

    @Test
    void selfOrVerifiedChildHistoricalScoresNeedNoTeacherGrantOrCurrentClassAndGiveNoStaffDirectory() {
        var value = identity();
        value.getSelfStudentIds().add(501L);
        value.getReferenceClassIds().add(999L); // Current class is deliberately unrelated to the historical rows.
        useScope(value);
        assertThat(probe.exams()).isEmpty();
        assertThat(probe.examSubjects()).isEmpty();
        assertThat(probe.scores()).containsExactly(101L, 201L, 301L, 501L, 901L, 1001L, 1101L, 1201L);
        assertThat(probe.records()).containsExactly(101L, 201L, 301L, 501L, 901L, 1001L, 1101L, 1201L);
        assertThat(probe.ranks()).contains(9991L).doesNotContain(401L, 502L, 601L, 701L);
        assertThat(probe.wrong()).containsExactly(100L, 101L);
    }

    @Test
    void publishedPortalReferenceLookupCanIgnoreStaffDirectoryWithoutSuppressingSelfScoreAuthorization() {
        var value = identity();
        value.getSelfStudentIds().add(501L);
        useScope(value);
        assertThat(probe.exams()).isEmpty();
        assertThat(DataPermissionUtils.executeIgnore(() -> probe.publishedReferencedExams(501L)))
                .contains(1L, 2L, 3L, 5L, 9L, 10L, 11L, 12L);
        assertThat(probe.scores()).doesNotContain(401L, 502L, 601L, 701L);
        assertThat(DataPermissionContextHolder.get()).isNull();
        // This is a reference lookup contract only; actual publication remains a portal/service decision.
    }

    @Test
    void partialTeacherCannotReadRawWrongCountersEvenWhenSourceIdLooksLikeAnAuthorizedExam() {
        useScope(teacher());
        assertThat(probe.wrong()).isEmpty();
        var classManager = identity();
        classManager.getManagedClassIds().add(30L);
        useScope(classManager);
        assertThat(probe.wrong()).isEmpty();
    }

    @Test
    void authorizedGradingMaintainsLifetimeCounterWithoutOpeningRawCounterReads() {
        useScope(teacher());
        when(scopes.resolveCurrent()).thenReturn(scope);
        var mapper = session.getMapper(EduWrongQuestionMapper.class);
        var service = new EduAssessmentService();
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", mapper);
        var exam = session.getMapper(EduExamMapper.class).selectById(1L).setCampusId(50L);
        var student = new EduStudentDO().setId(501L).setSchoolId(7L).setCampusId(50L).setGradeId(40L).setClassId(30L);
        student.setTenantId(1L);
        var answer = new EduExamQuestionRecordDO().setExamId(1L).setSchoolId(7L).setStudentId(501L)
                .setSubjectId(60L).setQuestionId(600L).setIsCorrect(false);
        assertThat(probe.wrong()).isEmpty();
        ReflectionTestUtils.invokeMethod(service, "syncWrongQuestion", exam, student, answer, null);
        var updated = DataPermissionUtils.executeIgnore(() -> mapper.selectAggregateForUpdate(1L, 7L, 501L, 600L, 60L));
        assertThat(updated.getWrongCount()).isEqualTo(100);
        ReflectionTestUtils.invokeMethod(service, "syncWrongQuestion", exam, student, answer, answer);
        var repeated = DataPermissionUtils.executeIgnore(() -> mapper.selectAggregateForUpdate(1L, 7L, 501L, 600L, 60L));
        assertThat(repeated.getWrongCount()).isEqualTo(100);
        assertThat(repeated.getLastWrongTime()).isEqualTo(updated.getLastWrongTime());
        assertThat(probe.wrong()).isEmpty();
        assertThat(DataPermissionContextHolder.get()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"tenant", "school", "student", "question", "subject"})
    void internalAggregateUpdateNeverUsesAnIdWithoutAllIdentityKeys(String dimension) {
        useScope(teacher());
        var mapper = session.getMapper(EduWrongQuestionMapper.class);
        var update = new EduWrongQuestionDO().setId(100L).setSchoolId(7L).setStudentId(501L)
                .setQuestionId(600L).setSubjectId(60L).setGradeId(40L).setClassId(30L).setWrongCount(999);
        Long tenant = 1L;
        switch (dimension) {
            case "tenant" -> tenant = 2L;
            case "school" -> update.setSchoolId(8L);
            case "student" -> update.setStudentId(502L);
            case "question" -> update.setQuestionId(601L);
            case "subject" -> update.setSubjectId(61L);
        }
        Long requestedTenant = tenant;
        assertThat(DataPermissionUtils.executeIgnore(() -> mapper.updateAggregate(requestedTenant, update))).isZero();
        assertThat(DataPermissionUtils.executeIgnore(() -> mapper.selectAggregateForUpdate(1L, 7L, 501L, 600L, 60L))
                .getWrongCount()).isEqualTo(99);
        assertThat(probe.wrong()).isEmpty();
    }

    @Test
    void unauthorizedStudentIsRejectedBeforeAnyInternalAggregateBypass() {
        useScope(teacher());
        when(scopes.resolveCurrent()).thenReturn(scope);
        var mapper = mock(EduWrongQuestionMapper.class);
        var service = new EduAssessmentService();
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", mapper);
        var exam = session.getMapper(EduExamMapper.class).selectById(5L).setCampusId(50L);
        var student = new EduStudentDO().setId(502L).setSchoolId(7L).setCampusId(50L).setGradeId(40L).setClassId(31L);
        student.setTenantId(1L);
        var answer = new EduExamQuestionRecordDO().setExamId(5L).setSchoolId(7L).setStudentId(502L)
                .setSubjectId(60L).setQuestionId(600L).setIsCorrect(false);
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(service, "syncWrongQuestion", exam, student, answer, null))
                .isInstanceOf(cn.iocoder.yudao.framework.common.exception.ServiceException.class);
        verifyNoInteractions(mapper);
        assertThat(DataPermissionContextHolder.get()).isNull();
    }

    private EduDataScope identity() {
        return new EduDataScope().setUserId(99L).setTenantId(1L).setSchoolId(7L);
    }

    private EduDataScope teacher() {
        var value = identity();
        value.getTeachingExamGrants().add(grant(101L, 50L, 40L, 30L, 60L));
        return value;
    }

    private EduDataScope.TeachingExamGrant grant(Long term, Long campus, Long grade, Long clazz, Long subject) {
        return new EduDataScope.TeachingExamGrant(1L, 7L, term, campus, grade, clazz, subject);
    }

    private void useScope(EduDataScope next) {
        scope = next;
        // New request identity avoids reusing LoginUser's request-local scope snapshot after a simulated change.
        login = new LoginUser().setId(99L).setUserType(UserTypeEnum.ADMIN.getValue()).setTenantId(1L);
        if (session != null) session.clearCache();
    }

    private EduPageReqVO page() {
        var request = new EduPageReqVO();
        request.setSchoolId(7L);
        request.setPageNo(1);
        request.setPageSize(100);
        return request;
    }

    private void execute(String sql) throws Exception {
        try (var statement = session.getConnection().createStatement()) { statement.executeUpdate(sql); }
        session.clearCache();
    }

    interface ProbeMapper {
        @Select("SELECT e.id FROM edu_exam e ORDER BY e.id")
        List<Long> exams();
        @Select("SELECT s.id FROM edu_exam_score s ORDER BY s.id")
        List<Long> scores();
        @Select("SELECT r.id FROM edu_exam_question_record r ORDER BY r.id")
        List<Long> records();
        @Select("SELECT r.id FROM edu_exam_rank_snapshot r ORDER BY r.id")
        List<Long> ranks();
        @Select("SELECT w.id FROM edu_wrong_question w ORDER BY w.id")
        List<Long> wrong();
        @Select("SELECT es.id FROM edu_exam_subject es ORDER BY es.id")
        List<Long> examSubjects();
        @Select("SELECT COUNT(*) AS row_count,COALESCE(SUM(s.final_score),0) AS total_score,AVG(s.final_score) AS average_score FROM edu_exam_score s")
        Map<String, Object> scoreStats();
        @Select("SELECT s.id FROM edu_exam_score s JOIN edu_exam e ON e.id=s.exam_id AND e.tenant_id=s.tenant_id AND e.school_id=s.school_id ORDER BY s.id")
        List<Long> joinedScoreIds();
        @Select("SELECT `__edu_acl_teacher_class`.id FROM edu_exam `__edu_acl_teacher_class` ORDER BY `__edu_acl_teacher_class`.id")
        List<Long> examAliasCollision();
        @Select("SELECT `__edu_acl_exam`.id FROM edu_exam_score `__edu_acl_exam` ORDER BY `__edu_acl_exam`.id")
        List<Long> scoreAliasCollision();
        @Select("SELECT `__edu_acl_exam`.id FROM edu_wrong_question `__edu_acl_exam` ORDER BY `__edu_acl_exam`.id")
        List<Long> wrongAliasCollision();
        @Select("SELECT e.id FROM edu_exam e WHERE e.publish_status=1 AND e.school_id=7 AND e.deleted=0 AND e.id IN (SELECT s.exam_id FROM edu_exam_score s WHERE s.student_id=#{studentId} AND s.school_id=7 AND s.deleted=0) ORDER BY e.id")
        List<Long> publishedReferencedExams(@Param("studentId") Long studentId);
    }
}
