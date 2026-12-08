package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.tenant.config.TenantProperties;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.db.TenantDatabaseInterceptor;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduClassDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSemesterDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTeachingAssignmentDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduTeachingAssignmentMapper;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Actual mapper SQL, tenant and pagination plugins on isolated H2; not full term ACL or MySQL DDL proof. */
class EduTeachingAssignmentQueryTest {

    private static final LocalDate DATE = LocalDate.of(2026, 10, 27);

    @AfterEach
    void clearTenantContext() {
        TenantContextHolder.clear();
    }

    private SqlSession database(boolean seed) throws Exception {
        TenantContextHolder.setTenantId(1L);
        TenantContextHolder.setIgnore(false);
        var ds = new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (var connection = ds.getConnection(); var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE edu_class_teacher_rel (
                      id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, school_id BIGINT NOT NULL,
                      semester_id BIGINT NULL, class_id BIGINT, teacher_id BIGINT, subject_id BIGINT,
                      role_type INT, main_flag BOOLEAN, start_date DATE, end_date DATE,
                      status INT, remark VARCHAR(1000), creator VARCHAR(64), updater VARCHAR(64),
                      create_time TIMESTAMP, update_time TIMESTAMP, deleted BOOLEAN DEFAULT FALSE,
                      CONSTRAINT uk_teacher_class_subject_term UNIQUE
                        (tenant_id,school_id,class_id,teacher_id,subject_id,role_type,semester_id,deleted)
                    )
                    """);
            statement.execute("""
                    CREATE TABLE edu_semester (
                      id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, school_id BIGINT NOT NULL,
                      school_year_id BIGINT, semester_no INT, deleted BOOLEAN DEFAULT FALSE
                    )
                    """);
            statement.execute("""
                    CREATE TABLE edu_class (
                      id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, school_id BIGINT NOT NULL,
                      campus_id BIGINT, grade_id BIGINT, deleted BOOLEAN DEFAULT FALSE
                    )
                    """);
            if (seed) {
                statement.execute("""
                        INSERT INTO edu_semester VALUES
                          (101,1,7,10,1,FALSE),(102,1,7,10,2,FALSE),(201,1,7,20,1,FALSE),
                          (801,1,8,10,1,FALSE),(901,2,7,10,1,FALSE),(103,1,7,10,1,TRUE)
                        """);
                statement.execute("""
                        INSERT INTO edu_class VALUES
                          (30,1,7,50,40,FALSE),(31,1,7,51,41,FALSE),
                          (38,1,8,50,40,FALSE),(39,2,7,50,40,FALSE),(32,1,7,50,40,TRUE)
                        """);
                statement.execute("""
                        INSERT INTO edu_class_teacher_rel
                          (id,tenant_id,school_id,semester_id,class_id,teacher_id,subject_id,role_type,status,deleted) VALUES
                          (1,1,7,101,30,70,60,1,0,FALSE),
                          (2,1,7,102,30,70,60,1,0,FALSE),
                          (3,1,7,201,30,70,60,1,0,FALSE),
                          (4,1,7,101,30,70,61,1,0,FALSE),
                          (5,1,7,101,31,70,60,1,0,FALSE),
                          (6,1,7,101,30,71,60,1,0,FALSE),
                          (7,1,7,101,30,70,60,7,1,FALSE),
                          (8,1,7,101,30,70,60,1,0,TRUE),
                          (9,2,7,101,30,70,60,1,0,FALSE),
                          (10,1,8,101,30,70,60,1,0,FALSE),
                          (11,1,7,NULL,30,70,60,1,0,FALSE),
                          (12,1,7,801,30,70,60,1,0,FALSE),
                          (13,1,7,901,30,70,60,1,0,FALSE),
                          (14,1,7,103,30,70,60,1,0,FALSE),
                          (15,1,7,999,30,70,60,1,0,FALSE),
                          (16,1,7,101,38,70,60,1,0,FALSE),
                          (17,1,7,101,39,70,60,1,0,FALSE),
                          (18,1,7,101,32,70,60,1,0,FALSE),
                          (19,1,7,101,99,70,60,1,0,FALSE)
                        """);
            }
        }
        var configuration = new MybatisConfiguration();
        configuration.setEnvironment(new Environment("test", new JdbcTransactionFactory(), ds));
        // The real tenant handler needs entity-table metadata, even for EXISTS-only tables.
        var assistant = new MapperBuilderAssistant(configuration, "assignment-query-test");
        TableInfoHelper.initTableInfo(assistant, EduClassDO.class);
        TableInfoHelper.initTableInfo(assistant, EduSemesterDO.class);
        var plugins = new MybatisPlusInterceptor();
        plugins.addInnerInterceptor(new TenantLineInnerInterceptor(new TenantDatabaseInterceptor(new TenantProperties())));
        plugins.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        configuration.addInterceptor(plugins);
        configuration.addMapper(EduTeachingAssignmentMapper.class);
        return new MybatisSqlSessionFactoryBuilder().build(configuration).openSession();
    }

    @Test
    void storedSemesterIdIsAnActualSqlFilterAndDoesNotCollapseSameTupleAcrossTerms() throws Exception {
        try (var session = database(true)) {
            var mapper = session.getMapper(EduTeachingAssignmentMapper.class);
            var request = precise();
            request.setSemesterId(101L);
            assertPage(mapper.selectPage(request), 1, 1L);
            request.setSemesterId(102L);
            assertPage(mapper.selectPage(request), 1, 2L);
            request.setSemesterId(201L);
            assertPage(mapper.selectPage(request), 1, 3L);
        }
    }

    @Test
    void requiredYearAndSemesterAreResolvedFromTheBoundRowNotFromCurrentTerm() throws Exception {
        try (var session = database(true)) {
            var mapper = session.getMapper(EduTeachingAssignmentMapper.class);
            var request = precise();
            request.setAcademicYearId(10L);
            assertPage(mapper.selectPage(request), 2, 2L, 1L);
            request.setSemester(1);
            assertPage(mapper.selectPage(request), 1, 1L);
            request.setSemester(2);
            assertPage(mapper.selectPage(request), 1, 2L);
            request.setAcademicYearId(20L);
            request.setSemester(1);
            assertPage(mapper.selectPage(request), 1, 3L);
            request.setAcademicYearId(null);
            assertPage(mapper.selectPage(request), 2, 3L, 1L);
        }
    }

    @Test
    void exactStoredIdAndDerivedYearNumberFiltersAreIntersectedNotOrCombined() throws Exception {
        try (var session = database(true)) {
            var request = precise();
            request.setSemesterId(102L);
            request.setAcademicYearId(10L);
            request.setSemester(1);
            assertPage(session.getMapper(EduTeachingAssignmentMapper.class).selectPage(request), 0);
        }
    }

    @Test
    void subjectClassTeacherSchoolAndStatusZeroAllReachTheSqlPredicate() throws Exception {
        try (var session = database(true)) {
            var mapper = session.getMapper(EduTeachingAssignmentMapper.class);
            var request = precise();
            request.setSemesterId(101L);
            assertPage(mapper.selectPage(request), 1, 1L);
            request.setStatus(1);
            assertPage(mapper.selectPage(request), 1, 7L);
            request.setStatus(null);
            assertPage(mapper.selectPage(request), 2, 7L, 1L);
            request.setStatus(0);
            request.setSubjectId(61L);
            assertPage(mapper.selectPage(request), 1, 4L);
            request.setSubjectId(60L);
            request.setTeacherId(71L);
            assertPage(mapper.selectPage(request), 1, 6L);
            request.setTeacherId(70L);
            request.setClassId(31L);
            assertPage(mapper.selectPage(request), 1, 5L);
            request.setClassId(30L);
            request.setSchoolId(8L);
            assertPage(mapper.selectPage(request), 1, 10L);
        }
    }

    @Test
    void paginationExecutesRealCountWithIdenticalFiltersAndStableDescendingIds() throws Exception {
        try (var session = database(true)) {
            var mapper = session.getMapper(EduTeachingAssignmentMapper.class);
            var request = precise();
            request.setAcademicYearId(10L);
            request.setPageSize(1);
            request.setPageNo(1);
            assertPage(mapper.selectPage(request), 2, 2L);
            request.setPageNo(2);
            assertPage(mapper.selectPage(request), 2, 1L);
            request.setPageNo(3);
            assertPage(mapper.selectPage(request), 2);
        }
    }

    @Test
    void nullMissingDeletedOrForeignSchoolTenantTermCannotBorrowTheRequestedYearNumber() throws Exception {
        try (var session = database(true)) {
            var request = precise();
            request.setAcademicYearId(10L);
            request.setSemester(1);
            // IDs 11-15 have null/missing/deleted/foreign term references with otherwise identical fields.
            assertPage(session.getMapper(EduTeachingAssignmentMapper.class).selectPage(request), 1, 1L);
            request.setSchoolId(8L);
            // Assignment 10 belongs to school 8 but points to school 7's otherwise matching term.
            assertPage(session.getMapper(EduTeachingAssignmentMapper.class).selectPage(request), 0);
        }
    }

    @Test
    void campusGradeExistenceIsCorrelatedToAssignmentClassSchoolTenantAndLogicalDeletion() throws Exception {
        try (var session = database(true)) {
            var mapper = session.getMapper(EduTeachingAssignmentMapper.class);
            var request = precise();
            request.setClassId(null);
            request.setSemesterId(101L);
            request.setCampusId(50L);
            request.setGradeId(40L);
            // IDs 16-19 must not borrow foreign-school/foreign-tenant/deleted/nonexistent classes.
            assertPage(mapper.selectPage(request), 1, 1L);
            request.setCampusId(51L);
            request.setGradeId(41L);
            assertPage(mapper.selectPage(request), 1, 5L);
            request.setCampusId(50L);
            assertPage(mapper.selectPage(request), 0);
            request.setGradeId(null);
            assertPage(mapper.selectPage(request), 1, 1L);
            request.setCampusId(null);
            request.setGradeId(40L);
            assertPage(mapper.selectPage(request), 1, 1L);
        }
    }

    @Test
    void explicitTenantCorrelationsRemainNecessaryEvenWhenOuterTenantPluginIsIntentionallyIgnored() throws Exception {
        try (var session = database(true)) {
            TenantContextHolder.setIgnore(true);
            var request = precise();
            request.setAcademicYearId(10L);
            request.setSemester(1);
            assertPage(session.getMapper(EduTeachingAssignmentMapper.class).selectPage(request), 1, 1L);
            request.setAcademicYearId(null);
            request.setSemester(null);
            request.setSemesterId(101L);
            request.setCampusId(50L);
            request.setGradeId(40L);
            assertPage(session.getMapper(EduTeachingAssignmentMapper.class).selectPage(request), 1, 1L);
        }
    }

    @Test
    void switchingTenantDoesNotReuseTheFirstTenantsCachedPageOrForeignAssociation() throws Exception {
        try (var session = database(true)) {
            var mapper = session.getMapper(EduTeachingAssignmentMapper.class);
            var request = precise();
            request.setSemesterId(101L);
            assertPage(mapper.selectPage(request), 1, 1L);
            TenantContextHolder.setTenantId(2L);
            session.clearCache();
            assertPage(mapper.selectPage(request), 1, 9L);
            request.setAcademicYearId(10L);
            request.setSemester(1);
            assertPage(mapper.selectPage(request), 0);
        }
    }

    @Test
    void unknownFiltersAndEmptyDatabaseReturnZeroCountWithoutUnfilteredFallback() throws Exception {
        try (var session = database(true)) {
            var request = precise();
            request.setAcademicYearId(999L);
            assertPage(session.getMapper(EduTeachingAssignmentMapper.class).selectPage(request), 0);
            request.setAcademicYearId(null);
            request.setCampusId(999L);
            assertPage(session.getMapper(EduTeachingAssignmentMapper.class).selectPage(request), 0);
        }
        try (var session = database(false)) {
            assertPage(session.getMapper(EduTeachingAssignmentMapper.class).selectPage(precise()), 0);
        }
    }

    @Test
    void activeDateIsClosedInclusiveAndNullBoundsAreOpenWhileFutureExpiredReversedAreExcluded() throws Exception {
        try (var session = database(false)) {
            var mapper = session.getMapper(EduTeachingAssignmentMapper.class);
            mapper.insert(row(1L).setStartDate(DATE).setEndDate(DATE));
            mapper.insert(row(2L).setStartDate(DATE.minusDays(1)).setEndDate(DATE.plusDays(1)));
            mapper.insert(row(3L).setStartDate(null).setEndDate(null));
            mapper.insert(row(4L).setStartDate(null).setEndDate(DATE));
            mapper.insert(row(5L).setStartDate(DATE).setEndDate(null));
            mapper.insert(row(6L).setStartDate(DATE.plusDays(1)).setEndDate(null));
            mapper.insert(row(7L).setStartDate(null).setEndDate(DATE.minusDays(1)));
            mapper.insert(row(8L).setStartDate(DATE.plusDays(2)).setEndDate(DATE.minusDays(2)));
            assertThat(mapper.selectActiveListByTeacherId(70L, DATE)).extracting(EduTeachingAssignmentDO::getId)
                    .containsExactly(5L, 4L, 3L, 2L, 1L);
        }
    }

    @Test
    void activeDateQueryPreservesTeacherStatusTenantAndLogicalDeletionWithoutRejectingLegacyNullTerm() throws Exception {
        try (var session = database(false)) {
            var mapper = session.getMapper(EduTeachingAssignmentMapper.class);
            mapper.insert(row(1L).setSemesterId(null));
            mapper.insert(row(2L).setTeacherId(71L));
            mapper.insert(row(3L).setStatus(1));
            var foreign = row(4L);
            foreign.setTenantId(2L);
            mapper.insert(foreign);
            var deleted = row(5L);
            deleted.setDeleted(true);
            mapper.insert(deleted);
            assertThat(mapper.selectActiveListByTeacherId(70L, DATE)).extracting(EduTeachingAssignmentDO::getId)
                    .containsExactly(1L);
            assertThat(mapper.selectActiveListByTeacherId(70L, DATE).getFirst().getSemesterId()).isNull();
        }
    }

    @Test
    void defaultDateOverloadMatchesExplicitTodayAndNullArgumentsFailClosedWithoutSql() throws Exception {
        try (var session = database(false)) {
            var mapper = session.getMapper(EduTeachingAssignmentMapper.class);
            LocalDate today = LocalDate.now();
            mapper.insert(row(1L).setStartDate(today.minusDays(1)).setEndDate(today.plusDays(1)));
            mapper.insert(row(2L).setStartDate(today.plusDays(2)).setEndDate(null));
            assertThat(mapper.selectActiveListByTeacherId(70L)).extracting(EduTeachingAssignmentDO::getId)
                    .containsExactlyElementsOf(mapper.selectActiveListByTeacherId(70L, today).stream()
                            .map(EduTeachingAssignmentDO::getId).toList());
            TenantContextHolder.clear();
            assertThat(mapper.selectActiveListByTeacherId(null, DATE)).isEmpty();
            assertThat(mapper.selectActiveListByTeacherId(70L, null)).isEmpty();
        }
    }

    private EduPageReqVO precise() {
        var request = new EduPageReqVO();
        request.setPageNo(1);
        request.setPageSize(100);
        request.setSchoolId(7L);
        request.setClassId(30L);
        request.setTeacherId(70L);
        request.setSubjectId(60L);
        request.setStatus(0);
        return request;
    }

    private void assertPage(PageResult<EduTeachingAssignmentDO> page, long total, Long... ids) {
        assertThat(page.getTotal()).isEqualTo(total);
        assertThat(page.getList()).extracting(EduTeachingAssignmentDO::getId).containsExactly(ids);
    }

    private EduTeachingAssignmentDO row(Long id) {
        var row = new EduTeachingAssignmentDO().setId(id).setSchoolId(7L).setSemesterId(101L)
                .setClassId(30L).setTeacherId(70L).setSubjectId(60L).setRoleType(id.intValue())
                .setMainFlag(false).setStartDate(null).setEndDate(null).setStatus(0);
        row.setTenantId(1L);
        row.setDeleted(false);
        return row;
    }
}
