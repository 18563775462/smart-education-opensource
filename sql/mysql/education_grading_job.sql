-- Additive migration. No grades, accounts, original scans or snapshots are modified.
CREATE TABLE IF NOT EXISTS edu_grading_job (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  school_id BIGINT NOT NULL,
  owner_user_id BIGINT NOT NULL,
  scan_task_id BIGINT NOT NULL,
  source_revision INT NOT NULL,
  request_key VARCHAR(80) NOT NULL,
  input_hash CHAR(64) NOT NULL,
  provider VARCHAR(20) NOT NULL,
  state VARCHAR(24) NOT NULL DEFAULT 'QUEUED',
  stage VARCHAR(40) NOT NULL DEFAULT 'QUEUED',
  attempts INT NOT NULL DEFAULT 0,
  lease_hash CHAR(64),
  lease_until DATETIME,
  next_attempt_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  input_json MEDIUMTEXT NOT NULL,
  provider_state_json MEDIUMTEXT,
  result_json MEDIUMTEXT,
  review_json MEDIUMTEXT,
  error_code VARCHAR(80),
  revision INT NOT NULL DEFAULT 0,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_grading_request (tenant_id,owner_user_id,request_key),
  KEY idx_grading_claim (state,next_attempt_at,lease_until,id),
  KEY idx_grading_owner (tenant_id,owner_user_id,scan_task_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS edu_grading_job_event (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  job_id BIGINT NOT NULL,
  tenant_id BIGINT NOT NULL,
  stage VARCHAR(40) NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_grading_event (tenant_id,job_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
