package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import jakarta.annotation.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Database transaction lock, shared across instances. School = tenant.
 * Keep until commit/rollback so aggregate and cross-class ranks publish atomically.
 * Deliberately coarse initially; no JVM-only lock or unsafe distributed-lock expiry. */
@Service
public class EduGradeWriteLock {
    @Resource private JdbcTemplate jdbcTemplate;

    public void acquireCurrentTenant() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("成绩写入必须在事务中执行");
        }
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        jdbcTemplate.update("INSERT INTO edu_grade_write_lock (tenant_id) VALUES (?) "
                + "ON DUPLICATE KEY UPDATE tenant_id=tenant_id", tenantId);
        // No-op UPSERT acquires an exclusive InnoDB record lock, also for first use.
    }
}
