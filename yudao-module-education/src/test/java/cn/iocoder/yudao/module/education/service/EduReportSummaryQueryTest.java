package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.datapermission.core.db.DataPermissionRuleHandler;
import cn.iocoder.yudao.framework.datapermission.core.rule.DataPermissionRuleFactoryImpl;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.config.TenantProperties;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.db.TenantDatabaseInterceptor;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.EduReportSummaryMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataPermissionRule;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.DataPermissionInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Actual fixed mapper SQL + production row/tenant plugins on isolated H2, not a live database. */
class EduReportSummaryQueryTest {
    @AfterEach
    void cleanup() {
        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();
    }

    private EduDataScope teacherScope() {
        var scope = new EduDataScope().setUserId(99L).setTenantId(1L).setSchoolId(7L).setContentManagementAllowed(true);
        scope.getTeacherIds().add(70L);
        scope.getClassIds().add(30L);
        scope.getSubjectIds().add(60L);
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 101L, 50L, 40L, 30L, 60L));
        return scope;
    }

    private SqlSession database(EduDataScope scope) throws Exception {
        TenantContextHolder.setTenantId(1L);
        var user = new LoginUser().setId(99L).setTenantId(1L).setUserType(UserTypeEnum.ADMIN.getValue());
        SecurityFrameworkUtils.setLoginUser(user, new MockHttpServletRequest());
        var ds = new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (var connection = ds.getConnection(); var statement = connection.createStatement()) {
            for (String ddl : List.of(
                    "CREATE TABLE edu_campus(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,status INT,deleted INT)",
                    "CREATE TABLE edu_grade(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,campus_id BIGINT,status INT,deleted INT)",
                    "CREATE TABLE edu_class(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,campus_id BIGINT,grade_id BIGINT,status INT,deleted INT)",
                    "CREATE TABLE edu_student_profile(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,campus_id BIGINT,grade_id BIGINT,class_id BIGINT,deleted INT)",
                    "CREATE TABLE edu_teacher_profile(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,campus_id BIGINT,user_id BIGINT,deleted INT)",
                    "CREATE TABLE edu_subject(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,subject_name VARCHAR(100),status INT,deleted INT)",
                    "CREATE TABLE edu_school_year(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,status INT,start_date DATE,end_date DATE,deleted INT)",
                    "CREATE TABLE edu_semester(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,school_year_id BIGINT,semester_no INT,status INT,start_date DATE,end_date DATE,deleted INT)",
                    "CREATE TABLE edu_exam(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,semester_id BIGINT,subject_id BIGINT,grade_id BIGINT,class_id BIGINT,start_date DATE,end_date DATE,deleted INT)",
                    "CREATE TABLE edu_exam_subject(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,exam_id BIGINT,subject_id BIGINT,full_score DECIMAL(20,2),deleted INT)",
                    "CREATE TABLE edu_exam_score(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,exam_id BIGINT,exam_subject_id BIGINT,subject_id BIGINT,grade_id BIGINT,class_id BIGINT,student_id BIGINT,final_score DECIMAL(20,2),absent_flag INT,deleted INT)")) statement.execute(ddl);
            statement.execute("INSERT INTO edu_campus VALUES(50,1,7,0,0),(51,1,7,0,0)");
            statement.execute("INSERT INTO edu_grade VALUES(40,1,7,50,0,0),(41,1,7,51,0,0)");
            statement.execute("INSERT INTO edu_class VALUES(30,1,7,50,40,0,0),(31,1,7,50,40,0,0),(32,1,7,51,41,0,0),(33,1,8,50,40,0,0),(34,2,7,50,40,0,0),(35,1,7,50,40,0,1)");
            statement.execute("INSERT INTO edu_student_profile VALUES(1,1,7,50,40,30,0),(2,1,7,50,40,31,0),(3,1,8,50,40,30,0),(4,2,7,50,40,30,0),(5,1,7,50,40,30,1)");
            statement.execute("INSERT INTO edu_teacher_profile VALUES(70,1,7,50,99,0),(71,1,7,50,100,0),(72,1,8,50,99,0),(73,2,7,50,99,0),(74,1,7,50,99,1)");
            statement.execute("INSERT INTO edu_subject VALUES(60,1,7,'合成数学',0,0),(61,1,7,'合成语文',0,0)");
            statement.execute("INSERT INTO edu_school_year VALUES(10,1,7,0,'2026-01-01','2026-12-31',0)");
            statement.execute("INSERT INTO edu_semester VALUES(101,1,7,10,1,0,'2026-01-01','2026-06-30',0),(102,1,7,10,2,0,'2026-07-01','2026-12-31',0)");
            statement.execute("""
                    INSERT INTO edu_exam VALUES
                    (1,1,7,101,60,40,30,'2026-05-01','2026-05-01',0),
                    (2,1,7,102,60,40,30,'2026-10-01','2026-10-01',0),
                    (3,1,7,101,60,40,31,'2026-05-01','2026-05-01',0),
                    (4,1,7,101,61,40,30,'2026-05-01','2026-05-01',0),
                    (5,1,8,101,60,40,30,'2026-05-01','2026-05-01',0),
                    (6,2,7,101,60,40,30,'2026-05-01','2026-05-01',0),
                    (7,1,7,NULL,60,40,30,'2026-05-01','2026-05-01',0),
                    (8,1,7,101,60,40,NULL,'2026-05-01','2026-05-01',0),
                    (9,1,7,101,60,40,30,'2026-05-01','2026-05-01',1)
                    """);
            statement.execute("INSERT INTO edu_exam_subject VALUES(1,1,7,1,60,100,0),(2,1,7,2,60,1000000,0),(3,1,7,3,60,100,0),(4,1,7,4,61,100,0),(5,1,8,5,60,100,0),(6,2,7,6,60,100,0),(7,1,7,7,60,100,0),(8,1,7,8,60,100,0),(9,1,7,9,60,100,0),(10,1,7,1,60,0,0),(11,1,7,1,60,100,1)");
            statement.execute("""
                    INSERT INTO edu_exam_score VALUES
                    (1,1,7,1,1,60,40,30,1,60,0,0),(2,1,7,1,1,60,40,30,1,80,NULL,0),
                    (3,1,7,2,2,60,40,30,1,999999,0,0),
                    (4,1,7,3,3,60,40,31,2,95,0,0),(5,1,7,4,4,61,40,30,1,90,0,0),
                    (6,1,8,5,5,60,40,30,1,90,0,0),(7,2,7,6,6,60,40,30,1,90,0,0),
                    (8,1,7,7,7,60,40,30,1,90,0,0),
                    (9,1,7,1,1,60,40,30,1,0,1,0),(10,1,7,1,1,60,40,30,1,NULL,0,0),
                    (11,1,7,1,1,60,40,30,1,-1,0,0),(12,1,7,1,1,60,40,30,1,101,0,0),
                    (13,1,7,1,10,60,40,30,1,0,0,0),(14,1,7,1,11,60,40,30,1,90,0,0),
                    (15,1,7,1,1,60,40,30,1,90,0,1),
                    (16,1,7,999,1,60,40,30,1,90,0,0),(17,1,7,1,4,60,40,30,1,90,0,0),
                    (18,1,7,8,8,60,40,31,2,95,0,0),(19,1,7,9,9,60,40,30,1,90,0,0)
                    """);
        }
        var configuration = new MybatisConfiguration();
        configuration.setEnvironment(new Environment("report-test", new JdbcTransactionFactory(), ds));
        var assistant = new MapperBuilderAssistant(configuration, "report-query-test");
        for (Class<?> entity : List.of(EduCampusDO.class, EduGradeDO.class, EduClassDO.class, EduStudentDO.class,
                EduTeacherDO.class, EduSubjectDO.class, EduAcademicYearDO.class, EduSemesterDO.class, EduExamDO.class,
                EduExamSubjectDO.class, EduExamScoreDO.class)) TableInfoHelper.initTableInfo(assistant, entity);
        var scopes = mock(EduDataScopeService.class);
        when(scopes.resolve(99L)).thenReturn(scope);
        var plugins = new MybatisPlusInterceptor();
        plugins.addInnerInterceptor(new DataPermissionInterceptor(new DataPermissionRuleHandler(
                new DataPermissionRuleFactoryImpl(List.of(new EduDataPermissionRule(scopes))))));
        plugins.addInnerInterceptor(new TenantLineInnerInterceptor(new TenantDatabaseInterceptor(new TenantProperties())));
        configuration.addInterceptor(plugins);
        configuration.addMapper(EduReportSummaryMapper.class);
        return new MybatisSqlSessionFactoryBuilder().build(configuration).openSession();
    }

    @Test
    void forbiddenTermExtremeScoreCannotPolluteActualCountAverageOrSubjectGroup() throws Exception {
        try (var session = database(teacherScope())) {
            var mapper = session.getMapper(EduReportSummaryMapper.class);
            assertSamples(mapper, 2, "70.00");
            var subjects = mapper.selectSubjectAggregates(1L, 7L);
            assertThat(subjects).hasSize(1);
            assertThat(subjects.get(0).getSubjectId()).isEqualTo(60L);
            assertThat(subjects.get(0).getName()).isEqualTo("合成数学");
            assertThat(subjects.get(0).getValue()).isEqualByComparingTo("70.00");
            assertThat(subjects.get(0).getSampleCount()).isEqualTo(2L);
        }
    }

    @Test
    void operationCountsUseActualRowPermissionsAndExplicitSchoolTenantDeletedFilters() throws Exception {
        try (var session = database(teacherScope())) {
            var mapper = session.getMapper(EduReportSummaryMapper.class);
            assertThat(mapper.countStudents(1L, 7L)).isEqualTo(1L);
            assertThat(mapper.countTeachers(1L, 7L)).isEqualTo(1L);
            assertThat(mapper.countClasses(1L, 7L)).isEqualTo(1L);
            // Own class exam and grade-wide exam directory are visible, not other term/class/subject.
            assertThat(mapper.countExams(1L, 7L)).isEqualTo(2L);
        }
    }

    @Test
    void emptyTeachingGrantDoesNotBorrowLegacyPairOrCurrentClassForScores() throws Exception {
        var scope = teacherScope();
        scope.getTeachingExamGrants().clear();
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(60L, 30L));
        try (var session = database(scope)) {
            var aggregate = session.getMapper(EduReportSummaryMapper.class).selectScoreAggregate(1L, 7L);
            assertThat(aggregate.getSampleCount()).isZero();
            assertThat(aggregate.getAverageScore()).isNull();
            assertThat(session.getMapper(EduReportSummaryMapper.class).selectSubjectAggregates(1L, 7L)).isEmpty();
        }
    }

    @Test
    void allSchoolManagementIsNotNarrowedByTeachersOwnTermButStillCannotReadOtherSchoolOrTenant() throws Exception {
        var scope = teacherScope().setAllSchool(true);
        try (var session = database(scope)) {
            var mapper = session.getMapper(EduReportSummaryMapper.class);
            // Includes valid second-term, other-class, other-subject, legacy-term and grade-wide rows.
            assertSamples(mapper, 7, "142929.86");
            assertThat(mapper.countStudents(1L, 7L)).isEqualTo(2L);
            assertThat(mapper.countTeachers(1L, 7L)).isEqualTo(2L);
            assertThat(mapper.countClasses(1L, 7L)).isEqualTo(3L);
            assertThat(mapper.countExams(1L, 7L)).isEqualTo(6L);
        }
    }

    @Test
    void explicitSubjectManagerKeepsOtherTermsButDoesNotReceiveOtherSubjects() throws Exception {
        var scope = teacherScope();
        scope.getTeachingExamGrants().clear();
        scope.getManagedSubjectIds().add(60L);
        try (var session = database(scope)) {
            var mapper = session.getMapper(EduReportSummaryMapper.class);
            var result = mapper.selectScoreAggregate(1L, 7L);
            assertThat(result.getSampleCount()).isEqualTo(6L);
            assertThat(mapper.selectSubjectAggregates(1L, 7L)).extracting(EduReportSummaryMapper.SubjectAggregate::getSubjectId)
                    .containsExactly(60L);
        }
    }

    private void assertSamples(EduReportSummaryMapper mapper, long count, String average) {
        var result = mapper.selectScoreAggregate(1L, 7L);
        assertThat(result.getSampleCount()).isEqualTo(count);
        assertThat(result.getAverageScore()).isEqualByComparingTo(new BigDecimal(average));
    }
}
