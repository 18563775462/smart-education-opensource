package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.UUID;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

class EduGradeWriteLockTest {
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private EduGradeWriteLock lock;
    @BeforeEach void setup() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:grade_lock_" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000", "sa", "");
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE edu_grade_write_lock (tenant_id BIGINT PRIMARY KEY)");
        jdbc.update("INSERT INTO edu_grade_write_lock VALUES (1),(2)");
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        lock = new EduGradeWriteLock();
        ReflectionTestUtils.setField(lock, "jdbcTemplate", jdbc);
    }
    @AfterEach void cleanup() { TenantContextHolder.clear(); jdbc.execute("SHUTDOWN"); }

    @Test void refusesNontransactionalCalls() {
        TenantContextHolder.setTenantId(1L);
        assertThatThrownBy(lock::acquireCurrentTenant).isInstanceOf(IllegalStateException.class);
    }

    @Test void sameTenantWaitsUntilCommitButAnotherTenantDoesNot() throws Exception {
        try (var pool = Executors.newFixedThreadPool(3)) {
            var held = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var trying = new CountDownLatch(1);
            Future<?> first = pool.submit(() -> inTenant(1, () -> tx.executeWithoutResult(status -> {
                lock.acquireCurrentTenant(); held.countDown(); await(release);
            })));
            assertThat(held.await(2, TimeUnit.SECONDS)).isTrue();
            try {
                Future<?> second = pool.submit(() -> inTenant(1, () -> tx.executeWithoutResult(status -> {
                    trying.countDown(); lock.acquireCurrentTenant();
                })));
                assertThat(trying.await(2, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> second.get(150, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                pool.submit(() -> inTenant(2, () -> tx.executeWithoutResult(status -> lock.acquireCurrentTenant())))
                        .get(2, TimeUnit.SECONDS);
                release.countDown();
                first.get(2, TimeUnit.SECONDS); second.get(2, TimeUnit.SECONDS);
            } finally { release.countDown(); }
        }
    }

    @Test void rollbackReleasesLockAndFirstUseCreatesOnlyOneRow() {
        inTenant(3, () -> {
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                lock.acquireCurrentTenant(); throw new IllegalStateException("rollback");
            })).hasMessage("rollback");
            tx.executeWithoutResult(status -> { lock.acquireCurrentTenant(); lock.acquireCurrentTenant(); });
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM edu_grade_write_lock WHERE tenant_id=3", Integer.class)).isEqualTo(1);
        });
    }
    private static void inTenant(long tenant, Runnable action) {
        TenantContextHolder.setTenantId(tenant);
        try { action.run(); } finally { TenantContextHolder.clear(); }
    }
    private static void await(CountDownLatch latch) {
        try { if (!latch.await(3, TimeUnit.SECONDS)) throw new IllegalStateException("latch timeout"); }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new RuntimeException(error); }
    }
}
