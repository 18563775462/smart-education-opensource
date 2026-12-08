package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.tenant.config.TenantProperties;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.db.TenantDatabaseInterceptor;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduAcademicYearDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduAcademicYearMapper;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.UUID;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Actual mapper SQL, tenant and pagination plugins on isolated H2; not a MySQL integration test. */
class EduAcademicYearPaginationTest {

    private static final LocalDate START_DATE = LocalDate.of(2026, 9, 1);

    @AfterEach
    void clearTenantContext() {
        TenantContextHolder.clear();
    }

    private SqlSession database() throws Exception {
        TenantContextHolder.setTenantId(1L);
        TenantContextHolder.setIgnore(false);
        var ds = new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (var connection = ds.getConnection(); var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE edu_school_year (
                      id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, school_id BIGINT NOT NULL,
                      year_name VARCHAR(100), start_date DATE, end_date DATE, current_flag BOOLEAN,
                      status INT, remark VARCHAR(1000), creator VARCHAR(64), updater VARCHAR(64),
                      create_time TIMESTAMP, update_time TIMESTAMP, deleted BOOLEAN DEFAULT FALSE
                    )
                    """);
        }
        var configuration = new MybatisConfiguration();
        configuration.setEnvironment(new Environment("test", new JdbcTransactionFactory(), ds));
        var plugins = new MybatisPlusInterceptor();
        plugins.addInnerInterceptor(new TenantLineInnerInterceptor(new TenantDatabaseInterceptor(new TenantProperties())));
        plugins.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        configuration.addInterceptor(plugins);
        configuration.addMapper(EduAcademicYearMapper.class);
        return new MybatisSqlSessionFactoryBuilder().build(configuration).openSession();
    }

    @Test
    void identicalStartDatesHaveStableDescendingIdsAcrossTheHundredRowPageBoundary() throws Exception {
        try (var session = database()) {
            var mapper = session.getMapper(EduAcademicYearMapper.class);
            for (long id = 1; id <= 101; id++) {
                mapper.insert(row(id));
            }
            var request = request();
            var expectedIds = LongStream.rangeClosed(1, 101).boxed().sorted(Comparator.reverseOrder()).toList();
            var first = mapper.selectPage(request);
            assertPage(first, 101, expectedIds.subList(0, 100).toArray(Long[]::new));
            request.setPageNo(2);
            var second = mapper.selectPage(request);
            assertPage(second, 101, 1L);
            var allIds = new ArrayList<Long>();
            first.getList().forEach(year -> allIds.add(year.getId()));
            second.getList().forEach(year -> allIds.add(year.getId()));
            assertThat(allIds).doesNotHaveDuplicates().containsExactlyElementsOf(expectedIds);

            // Execute the SQL again instead of relying on MyBatis's session-local cache.
            session.clearCache();
            request.setPageNo(1);
            assertPage(mapper.selectPage(request), 101, expectedIds.subList(0, 100).toArray(Long[]::new));
            request.setPageNo(2);
            assertPage(mapper.selectPage(request), 101, 1L);
            request.setPageNo(3);
            assertPage(mapper.selectPage(request), 101);
        }
    }

    @Test
    void startDateRemainsThePrimarySortAndIdOnlyBreaksTies() throws Exception {
        try (var session = database()) {
            var mapper = session.getMapper(EduAcademicYearMapper.class);
            mapper.insert(row(900L).setStartDate(START_DATE.minusYears(1)));
            mapper.insert(row(1L).setStartDate(START_DATE.plusYears(1)));
            mapper.insert(row(2L).setStartDate(START_DATE.plusYears(1)));
            mapper.insert(row(100L));
            var request = request();
            request.setPageSize(2);
            assertPage(mapper.selectPage(request), 4, 2L, 1L);
            request.setPageNo(2);
            assertPage(mapper.selectPage(request), 4, 100L, 900L);
        }
    }

    @Test
    void schoolStatusKeywordTenantAndLogicalDeletionFilterBothRecordsAndCount() throws Exception {
        try (var session = database()) {
            var mapper = session.getMapper(EduAcademicYearMapper.class);
            mapper.insert(row(1L));
            mapper.insert(row(2L));
            mapper.insert(row(3L).setSchoolId(8L));
            mapper.insert(row(4L).setStatus(1));
            var foreign = row(5L);
            foreign.setTenantId(2L);
            mapper.insert(foreign);
            var deleted = row(6L);
            deleted.setDeleted(true);
            mapper.insert(deleted);
            mapper.insert(row(7L).setName("Other year"));

            var request = request();
            request.setKeyword("Academic");
            request.setPageSize(1);
            assertPage(mapper.selectPage(request), 2, 2L);
            request.setPageNo(2);
            assertPage(mapper.selectPage(request), 2, 1L);
            request.setPageNo(3);
            assertPage(mapper.selectPage(request), 2);

            request.setPageNo(1);
            request.setSchoolId(8L);
            assertPage(mapper.selectPage(request), 1, 3L);
            request.setSchoolId(7L);
            request.setStatus(1);
            assertPage(mapper.selectPage(request), 1, 4L);
            request.setStatus(null);
            request.setPageSize(100);
            assertPage(mapper.selectPage(request), 3, 4L, 2L, 1L);
            request.setStatus(0);
            request.setKeyword(null);
            assertPage(mapper.selectPage(request), 3, 7L, 2L, 1L);
        }
    }

    @Test
    void switchingTenantChangesTheVisiblePageAndItsCount() throws Exception {
        try (var session = database()) {
            var mapper = session.getMapper(EduAcademicYearMapper.class);
            mapper.insert(row(1L));
            mapper.insert(row(2L));
            var foreign = row(3L);
            foreign.setTenantId(2L);
            mapper.insert(foreign);
            var request = request();
            request.setPageSize(1);
            assertPage(mapper.selectPage(request), 2, 2L);

            TenantContextHolder.setTenantId(2L);
            session.clearCache();
            assertPage(mapper.selectPage(request), 1, 3L);
            request.setPageNo(2);
            assertPage(mapper.selectPage(request), 1);
        }
    }

    @Test
    void emptyDatabaseUnmatchedFiltersAndOutOfRangePagesReturnEmptyListsWithCorrectTotals() throws Exception {
        try (var session = database()) {
            var mapper = session.getMapper(EduAcademicYearMapper.class);
            var request = request();
            assertPage(mapper.selectPage(request), 0);
            mapper.insert(row(1L));
            request.setSchoolId(999L);
            assertPage(mapper.selectPage(request), 0);
            request.setSchoolId(7L);
            request.setKeyword("missing");
            assertPage(mapper.selectPage(request), 0);
            request.setKeyword(null);
            request.setPageNo(2);
            assertPage(mapper.selectPage(request), 1);
        }
    }

    private EduPageReqVO request() {
        var request = new EduPageReqVO();
        request.setPageNo(1);
        request.setPageSize(100);
        request.setSchoolId(7L);
        request.setStatus(0);
        return request;
    }

    private EduAcademicYearDO row(Long id) {
        var row = new EduAcademicYearDO().setId(id).setSchoolId(7L).setName("Academic year " + id)
                .setStartDate(START_DATE).setEndDate(START_DATE.plusYears(1).minusDays(1))
                .setCurrentFlag(false).setStatus(0);
        row.setTenantId(1L);
        row.setDeleted(false);
        return row;
    }

    private void assertPage(PageResult<EduAcademicYearDO> page, long total, Long... ids) {
        assertThat(page.getTotal()).isEqualTo(total);
        assertThat(page.getList()).extracting(EduAcademicYearDO::getId).containsExactly(ids);
    }
}
