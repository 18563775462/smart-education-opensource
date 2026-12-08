-- 增量迁移：扫描任务及私有原卷。不会修改或删除已有成绩、账号、附件。
CREATE TABLE IF NOT EXISTS edu_scan_task (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  owner_user_id BIGINT NOT NULL,
  exam_id BIGINT NOT NULL,
  request_key VARCHAR(80) NOT NULL,
  revision INT NOT NULL DEFAULT 0,
  state VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
  draft_json MEDIUMTEXT NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_scan_request (tenant_id, owner_user_id, request_key),
  KEY idx_scan_owner (tenant_id, owner_user_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 原卷只经扫描业务鉴权接口访问，不使用公开对象存储 URL。
CREATE TABLE IF NOT EXISTS edu_scan_task_file (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  task_id BIGINT NOT NULL,
  tenant_id BIGINT NOT NULL,
  owner_user_id BIGINT NOT NULL,
  name VARCHAR(200) NOT NULL,
  mime_type VARCHAR(80) NOT NULL,
  size BIGINT NOT NULL,
  sha256 CHAR(64) NOT NULL,
  content LONGBLOB NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_scan_file (task_id, sha256),
  KEY idx_scan_file_owner (tenant_id, owner_user_id, task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
