-- Explicit bureau grants for the extension supervision APIs. No automatic grants/backfill.
-- Apply in a reviewed migration window; re-running this file preserves existing bindings.
-- School tenant ownership and school-wide roles do not imply bureau authority.
CREATE TABLE IF NOT EXISTS edu_bureau_user_scope (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    bureau_id BIGINT NOT NULL,
    status TINYINT NOT NULL DEFAULT 0 COMMENT '0 enabled, 1 disabled',
    creator VARCHAR(64) NOT NULL DEFAULT '',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater VARCHAR(64) NOT NULL DEFAULT '',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted BIT(1) NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_edu_bureau_user_scope (tenant_id, user_id, bureau_id),
    KEY idx_edu_bureau_user_active (tenant_id, user_id, status, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Explicit user to bureau authorization; no inherited school grants';
