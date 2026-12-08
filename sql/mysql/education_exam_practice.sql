-- 增量、可重入：练习独立留存，绝不修改考试正式成绩或历史数据。
CREATE TABLE IF NOT EXISTS edu_exam_practice (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 tenant_id BIGINT NOT NULL, school_id BIGINT NOT NULL, owner_user_id BIGINT NOT NULL,
 exam_id BIGINT NOT NULL, knowledge_point_id BIGINT NOT NULL,
 request_key VARCHAR(80) NOT NULL, request_hash CHAR(64) NOT NULL,
 state VARCHAR(20) NOT NULL DEFAULT 'DRAFT', revision INT NOT NULL DEFAULT 0,
 bundle_json MEDIUMTEXT NOT NULL,
 create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 UNIQUE KEY uk_practice_request (tenant_id,owner_user_id,request_key),
 KEY idx_practice_exam (tenant_id,owner_user_id,exam_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS edu_exam_practice_target (
 practice_id BIGINT NOT NULL, tenant_id BIGINT NOT NULL, school_id BIGINT NOT NULL,
 student_id BIGINT NOT NULL, class_id BIGINT NOT NULL,
 PRIMARY KEY(practice_id,student_id), KEY idx_practice_student(tenant_id,student_id,practice_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS edu_exam_practice_submission (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 practice_id BIGINT NOT NULL, tenant_id BIGINT NOT NULL, school_id BIGINT NOT NULL, student_id BIGINT NOT NULL,
 revision INT NOT NULL DEFAULT 1, state VARCHAR(20) NOT NULL DEFAULT 'SUBMITTED',
 answers_json MEDIUMTEXT NOT NULL, marks_json MEDIUMTEXT NULL,
 earned_score DECIMAL(12,2) NULL, full_score DECIMAL(12,2) NULL,
 reviewed_user_id BIGINT NULL, reviewed_time DATETIME NULL,
 submit_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 UNIQUE KEY uk_practice_student(practice_id,student_id),
 KEY idx_practice_submission(tenant_id,practice_id,student_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
