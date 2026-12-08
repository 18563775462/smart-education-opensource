-- 智慧教育模块（MySQL 8+）
-- 约定：一个 tenant_id 对应一所学校，campus_id 只是校内校区，所有业务表必须保留 tenant_id。

CREATE TABLE IF NOT EXISTS `edu_campus` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(100) NOT NULL,
  `code` varchar(50) NOT NULL,
  `address` varchar(255) DEFAULT NULL,
  `principal_employee_id` bigint DEFAULT NULL,
  `sort` int NOT NULL DEFAULT 0,
  `status` tinyint NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_edu_campus_code` (`tenant_id`,`code`,`deleted`), KEY `idx_edu_campus_tenant` (`tenant_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='校区';

CREATE TABLE IF NOT EXISTS `edu_academic_year` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(50) NOT NULL,
  `start_date` date NOT NULL, `end_date` date NOT NULL,
  `current` bit(1) NOT NULL DEFAULT b'0', `status` tinyint NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_edu_year_name` (`tenant_id`,`name`,`deleted`), KEY `idx_edu_year_tenant` (`tenant_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学年';

CREATE TABLE IF NOT EXISTS `edu_grade` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `campus_id` bigint NOT NULL, `academic_year_id` bigint NOT NULL,
  `name` varchar(50) NOT NULL, `stage` tinyint DEFAULT NULL,
  `sort` int NOT NULL DEFAULT 0, `status` tinyint NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_edu_grade` (`tenant_id`,`campus_id`,`academic_year_id`,`name`,`deleted`),
  KEY `idx_edu_grade_scope` (`tenant_id`,`campus_id`,`academic_year_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='年级';

CREATE TABLE IF NOT EXISTS `edu_class` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `campus_id` bigint NOT NULL, `academic_year_id` bigint NOT NULL, `grade_id` bigint NOT NULL,
  `name` varchar(50) NOT NULL, `code` varchar(50) NOT NULL, `head_teacher_id` bigint DEFAULT NULL,
  `sort` int NOT NULL DEFAULT 0, `status` tinyint NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_edu_class_code` (`tenant_id`,`academic_year_id`,`code`,`deleted`),
  KEY `idx_edu_class_scope` (`tenant_id`,`campus_id`,`grade_id`), KEY `idx_edu_class_head_teacher` (`tenant_id`,`head_teacher_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='班级';

CREATE TABLE IF NOT EXISTS `edu_subject` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(50) NOT NULL, `code` varchar(50) NOT NULL, `stage` tinyint DEFAULT NULL,
  `sort` int NOT NULL DEFAULT 0, `status` tinyint NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_edu_subject_code` (`tenant_id`,`code`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学科';

CREATE TABLE IF NOT EXISTS `edu_teacher` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL, `user_id` bigint DEFAULT NULL, `campus_id` bigint NOT NULL,
  `teacher_no` varchar(50) NOT NULL, `qualification_no` varchar(100) DEFAULT NULL,
  `qualification_expire_date` date DEFAULT NULL, `professional_title` varchar(100) DEFAULT NULL,
  `specialty` varchar(255) DEFAULT NULL, `status` tinyint NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_edu_teacher_employee` (`tenant_id`,`employee_id`,`deleted`),
  UNIQUE KEY `uk_edu_teacher_no` (`tenant_id`,`teacher_no`,`deleted`), KEY `idx_edu_teacher_user` (`tenant_id`,`user_id`),
  KEY `idx_edu_teacher_campus` (`tenant_id`,`campus_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教师教育扩展档案';

CREATE TABLE IF NOT EXISTS `edu_student` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint DEFAULT NULL, `campus_id` bigint NOT NULL, `academic_year_id` bigint NOT NULL,
  `grade_id` bigint NOT NULL, `class_id` bigint NOT NULL, `student_no` varchar(50) NOT NULL,
  `name` varchar(50) NOT NULL, `sex` tinyint DEFAULT 0, `mobile` varchar(20) DEFAULT NULL,
  `id_number` varchar(100) DEFAULT NULL, `enrollment_date` date DEFAULT NULL, `status` tinyint NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_edu_student_no` (`tenant_id`,`student_no`,`deleted`),
  KEY `idx_edu_student_scope` (`tenant_id`,`campus_id`,`grade_id`,`class_id`), KEY `idx_edu_student_user` (`tenant_id`,`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学生档案';

CREATE TABLE IF NOT EXISTS `edu_guardian` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint DEFAULT NULL, `name` varchar(50) NOT NULL, `mobile` varchar(20) NOT NULL,
  `id_number` varchar(100) DEFAULT NULL, `status` tinyint NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_edu_guardian_mobile` (`tenant_id`,`mobile`), KEY `idx_edu_guardian_user` (`tenant_id`,`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='家长档案';

CREATE TABLE IF NOT EXISTS `edu_student_guardian` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `student_id` bigint NOT NULL, `guardian_id` bigint NOT NULL,
  `relationship` varchar(30) NOT NULL, `primary_guardian` bit(1) NOT NULL DEFAULT b'0',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_edu_student_guardian` (`tenant_id`,`student_id`,`guardian_id`,`deleted`),
  KEY `idx_edu_guardian_student` (`tenant_id`,`student_id`), KEY `idx_edu_guardian_guardian` (`tenant_id`,`guardian_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学生家长关系';

CREATE TABLE IF NOT EXISTS `edu_teaching_assignment` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `academic_year_id` bigint NOT NULL, `semester` tinyint NOT NULL, `campus_id` bigint NOT NULL,
  `grade_id` bigint NOT NULL, `class_id` bigint NOT NULL, `subject_id` bigint NOT NULL,
  `teacher_id` bigint NOT NULL, `teacher_user_id` bigint DEFAULT NULL, `status` tinyint NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_edu_assignment` (`tenant_id`,`academic_year_id`,`semester`,`class_id`,`subject_id`,`teacher_id`,`deleted`),
  KEY `idx_edu_assignment_scope` (`tenant_id`,`campus_id`,`grade_id`,`class_id`),
  KEY `idx_edu_assignment_teacher` (`tenant_id`,`teacher_id`), KEY `idx_edu_assignment_user` (`tenant_id`,`teacher_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教师班级学科任课关系';

CREATE TABLE IF NOT EXISTS `edu_course_schedule` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `assignment_id` bigint NOT NULL, `academic_year_id` bigint NOT NULL, `semester` tinyint NOT NULL,
  `campus_id` bigint NOT NULL, `grade_id` bigint NOT NULL, `class_id` bigint NOT NULL,
  `subject_id` bigint NOT NULL, `teacher_id` bigint NOT NULL, `teacher_user_id` bigint DEFAULT NULL,
  `week_day` tinyint NOT NULL, `lesson_no` tinyint NOT NULL,
  `start_time` time NOT NULL, `end_time` time NOT NULL,
  `start_week` tinyint NOT NULL DEFAULT 1, `end_week` tinyint NOT NULL DEFAULT 20,
  `week_type` tinyint NOT NULL DEFAULT 0, `classroom` varchar(100) DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL, `status` tinyint NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_edu_schedule_teacher` (`tenant_id`,`academic_year_id`,`semester`,`teacher_id`,`week_day`,`lesson_no`),
  KEY `idx_edu_schedule_class` (`tenant_id`,`academic_year_id`,`semester`,`class_id`,`week_day`,`lesson_no`),
  KEY `idx_edu_schedule_scope` (`tenant_id`,`campus_id`,`grade_id`,`class_id`),
  KEY `idx_edu_schedule_assignment` (`tenant_id`,`assignment_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教师班级周课表';

CREATE TABLE IF NOT EXISTS `edu_exam` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `code` varchar(50) NOT NULL, `name` varchar(150) NOT NULL, `type` tinyint NOT NULL,
  `academic_year_id` bigint NOT NULL, `semester` tinyint NOT NULL,
  `campus_id` bigint NOT NULL, `grade_id` bigint NOT NULL,
  `class_id` bigint NOT NULL, `subject_id` bigint NOT NULL,
  `start_time` datetime NOT NULL, `end_time` datetime NOT NULL,
  `organizer` varchar(100) DEFAULT NULL, `remark` varchar(500) DEFAULT NULL,
  `status` tinyint NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_edu_exam_code` (`tenant_id`,`code`,`deleted`),
  KEY `idx_edu_exam_scope` (`tenant_id`,`campus_id`,`grade_id`,`class_id`),
  KEY `idx_edu_exam_teaching` (`tenant_id`,`academic_year_id`,`semester`,`class_id`,`subject_id`),
  KEY `idx_edu_exam_year` (`tenant_id`,`academic_year_id`,`semester`,`start_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考试主档';

-- 兼容早期已创建的考试表；业务层对新数据强制班级和科目非空。
SET @edu_exam_class_sql = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_exam' AND COLUMN_NAME = 'class_id') = 0,
  'ALTER TABLE `edu_exam` ADD COLUMN `class_id` bigint DEFAULT NULL AFTER `grade_id`', 'SELECT 1');
PREPARE edu_exam_class_stmt FROM @edu_exam_class_sql; EXECUTE edu_exam_class_stmt; DEALLOCATE PREPARE edu_exam_class_stmt;
SET @edu_exam_subject_sql = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_exam' AND COLUMN_NAME = 'subject_id') = 0,
  'ALTER TABLE `edu_exam` ADD COLUMN `subject_id` bigint DEFAULT NULL AFTER `class_id`', 'SELECT 1');
PREPARE edu_exam_subject_stmt FROM @edu_exam_subject_sql; EXECUTE edu_exam_subject_stmt; DEALLOCATE PREPARE edu_exam_subject_stmt;
SET @edu_exam_teaching_idx_sql = IF(
  (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_exam' AND INDEX_NAME = 'idx_edu_exam_teaching') = 0
  AND (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_exam'
       AND COLUMN_NAME IN ('tenant_id','academic_year_id','semester','class_id','subject_id')) = 5,
  'CREATE INDEX `idx_edu_exam_teaching` ON `edu_exam` (`tenant_id`,`academic_year_id`,`semester`,`class_id`,`subject_id`)', 'SELECT 1');
PREPARE edu_exam_teaching_idx_stmt FROM @edu_exam_teaching_idx_sql; EXECUTE edu_exam_teaching_idx_stmt; DEALLOCATE PREPARE edu_exam_teaching_idx_stmt;

CREATE TABLE IF NOT EXISTS `edu_exam_score` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `exam_id` bigint NOT NULL, `subject_id` bigint NOT NULL, `student_id` bigint NOT NULL,
  `campus_id` bigint NOT NULL, `grade_id` bigint NOT NULL, `class_id` bigint NOT NULL,
  `score` decimal(7,2) DEFAULT NULL, `full_score` decimal(7,2) NOT NULL DEFAULT 100.00,
  `score_status` tinyint NOT NULL DEFAULT 0, `rank_no` int DEFAULT NULL, `rank_total` int DEFAULT NULL,
  `grade_rank_no` int DEFAULT NULL, `grade_rank_total` int DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_edu_score_unique` (`tenant_id`,`exam_id`,`subject_id`,`student_id`,`deleted`),
  KEY `idx_edu_score_rank` (`tenant_id`,`exam_id`,`subject_id`,`score_status`,`rank_no`),
  KEY `idx_edu_score_scope` (`tenant_id`,`campus_id`,`grade_id`,`class_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考试学生科目成绩与排名';

CREATE TABLE IF NOT EXISTS `edu_exam_room` (
  `id` bigint NOT NULL AUTO_INCREMENT, `exam_id` bigint NOT NULL,
  `campus_id` bigint NOT NULL, `grade_id` bigint DEFAULT NULL,
  `name` varchar(100) NOT NULL, `building` varchar(100) DEFAULT NULL,
  `capacity` int NOT NULL, `sort` int NOT NULL DEFAULT 0, `status` tinyint NOT NULL DEFAULT 0,
  `remark` varchar(500) DEFAULT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_edu_room_exam` (`tenant_id`,`exam_id`,`status`,`sort`),
  KEY `idx_edu_room_scope` (`tenant_id`,`campus_id`,`grade_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考试考场配置';

CREATE TABLE IF NOT EXISTS `edu_exam_seat` (
  `id` bigint NOT NULL AUTO_INCREMENT, `exam_id` bigint NOT NULL, `room_id` bigint NOT NULL,
  `student_id` bigint NOT NULL, `source_exam_id` bigint NOT NULL, `subject_id` bigint NOT NULL,
  `campus_id` bigint NOT NULL, `grade_id` bigint NOT NULL, `class_id` bigint NOT NULL,
  `seat_no` int NOT NULL, `source_rank` int NOT NULL, `rule_type` tinyint NOT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_edu_seat_exam_room` (`tenant_id`,`exam_id`,`room_id`,`seat_no`,`deleted`),
  KEY `idx_edu_seat_student` (`tenant_id`,`exam_id`,`student_id`,`deleted`),
  KEY `idx_edu_seat_scope` (`tenant_id`,`campus_id`,`grade_id`,`class_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考试考场座位安排';

CREATE TABLE IF NOT EXISTS `edu_role_data_scope` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `role_id` bigint NOT NULL, `scope_type` tinyint NOT NULL,
  `campus_id` bigint DEFAULT NULL, `grade_id` bigint DEFAULT NULL, `class_id` bigint DEFAULT NULL,
  `subject_id` bigint DEFAULT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_edu_role_scope` (`tenant_id`,`role_id`),
  KEY `idx_edu_role_scope_target` (`tenant_id`,`campus_id`,`grade_id`,`class_id`),
  KEY `idx_edu_role_scope_subject` (`tenant_id`,`subject_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色教育数据范围';

-- HRM 员工表在当前精简 SQL 中缺失，教育版至少需要该核心主档。
CREATE TABLE IF NOT EXISTS `hrm_employee` (
  `id` bigint NOT NULL AUTO_INCREMENT, `name` varchar(50) NOT NULL, `job_number` varchar(50) NOT NULL,
  `user_id` bigint DEFAULT NULL, `mobile` varchar(20) DEFAULT NULL, `country` varchar(50) DEFAULT NULL,
  `nation` varchar(50) DEFAULT NULL, `id_type` tinyint DEFAULT NULL, `id_number` varchar(100) DEFAULT NULL,
  `sex` tinyint DEFAULT 0, `email` varchar(100) DEFAULT NULL, `native_place` varchar(100) DEFAULT NULL,
  `birthday` datetime DEFAULT NULL, `age` int DEFAULT NULL, `address` varchar(255) DEFAULT NULL,
  `highest_education` tinyint DEFAULT NULL, `dept_id` bigint DEFAULT NULL, `leader_employee_id` bigint DEFAULT NULL,
  `entry_status` tinyint NOT NULL, `status` tinyint DEFAULT NULL, `type` tinyint DEFAULT NULL,
  `entry_time` datetime DEFAULT NULL, `probation` int DEFAULT 0, `regular_time` datetime DEFAULT NULL,
  `leave_time` datetime DEFAULT NULL, `post_name` varchar(100) DEFAULT NULL, `post_level` varchar(100) DEFAULT NULL,
  `work_city` varchar(100) DEFAULT NULL, `work_address` varchar(255) DEFAULT NULL,
  `work_detail_address` varchar(255) DEFAULT NULL, `channel_id` bigint DEFAULT NULL,
  `company_age_start_time` datetime DEFAULT NULL, `company_age` int DEFAULT NULL,
  `candidate_id` bigint DEFAULT NULL, `remark` varchar(500) DEFAULT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_hrm_employee_job` (`tenant_id`,`job_number`,`deleted`),
  UNIQUE KEY `uk_hrm_employee_user` (`tenant_id`,`user_id`,`deleted`), KEY `idx_hrm_employee_dept` (`tenant_id`,`dept_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教职工主档案';

CREATE TABLE IF NOT EXISTS `hrm_config` (
  `id` bigint NOT NULL AUTO_INCREMENT, `type` int NOT NULL, `value` text NOT NULL, `sort` int NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_hrm_config_type` (`tenant_id`,`type`,`sort`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='HRM通用配置';

CREATE TABLE IF NOT EXISTS `hrm_employee_change_record` (
  `id` bigint NOT NULL AUTO_INCREMENT, `employee_id` bigint NOT NULL, `type` int NOT NULL, `reason` int DEFAULT NULL,
  `old_dept_id` bigint DEFAULT NULL, `new_dept_id` bigint DEFAULT NULL,
  `old_post_name` varchar(100) DEFAULT NULL, `new_post_name` varchar(100) DEFAULT NULL,
  `old_post_level` varchar(100) DEFAULT NULL, `new_post_level` varchar(100) DEFAULT NULL,
  `old_work_address` varchar(255) DEFAULT NULL, `new_work_address` varchar(255) DEFAULT NULL,
  `old_leader_employee_id` bigint DEFAULT NULL, `new_leader_employee_id` bigint DEFAULT NULL,
  `probation` int DEFAULT NULL, `effect_time` datetime NOT NULL, `applied_time` datetime DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_hrm_change_employee` (`tenant_id`,`employee_id`),
  KEY `idx_hrm_change_effect` (`tenant_id`,`effect_time`,`applied_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教职工异动记录';

CREATE TABLE IF NOT EXISTS `hrm_employee_quit_info` (
  `id` bigint NOT NULL AUTO_INCREMENT, `employee_id` bigint NOT NULL,
  `plan_quit_time` datetime NOT NULL, `apply_quit_time` datetime DEFAULT NULL,
  `salary_settlement_time` datetime DEFAULT NULL, `type` int NOT NULL, `reason` int DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL, `old_employee_status` int DEFAULT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_hrm_quit_employee` (`tenant_id`,`employee_id`,`deleted`),
  KEY `idx_hrm_quit_plan_time` (`tenant_id`,`plan_quit_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教职工离职信息';

CREATE TABLE IF NOT EXISTS `hrm_employee_salary_card` (
  `id` bigint NOT NULL AUTO_INCREMENT, `employee_id` bigint NOT NULL,
  `bank_card_number` varchar(100) DEFAULT NULL, `bank_area_id` int DEFAULT NULL,
  `bank_name` varchar(100) DEFAULT NULL, `bank_branch_name` varchar(150) DEFAULT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_hrm_salary_card_employee` (`tenant_id`,`employee_id`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教职工工资卡';

-- 主档分页的“合同即将到期”筛选会关联该表；合同维护页面仍由 HRM Web 白名单关闭。
CREATE TABLE IF NOT EXISTS `hrm_employee_contract` (
  `id` bigint NOT NULL AUTO_INCREMENT, `employee_id` bigint NOT NULL, `no` varchar(100) NOT NULL,
  `type` int NOT NULL, `start_time` datetime NOT NULL, `end_time` datetime DEFAULT NULL,
  `term` int DEFAULT NULL, `status` int NOT NULL, `sign_company` varchar(150) DEFAULT NULL,
  `sign_time` datetime DEFAULT NULL, `remark` varchar(500) DEFAULT NULL,
  `expire_remind` bit(1) NOT NULL DEFAULT b'0', `sort` int NOT NULL DEFAULT 0, `file_urls` text,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_hrm_contract_employee` (`tenant_id`,`employee_id`),
  KEY `idx_hrm_contract_end_time` (`tenant_id`,`end_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教职工合同（主档筛选依赖）';

CREATE TABLE IF NOT EXISTS `hrm_insurance_employee_info` (
  `id` bigint NOT NULL AUTO_INCREMENT, `employee_id` bigint NOT NULL,
  `first_social_security` bit(1) DEFAULT b'0', `first_accumulation_fund` bit(1) DEFAULT b'0',
  `social_security_number` varchar(100) DEFAULT NULL, `accumulation_fund_number` varchar(100) DEFAULT NULL,
  `social_security_start_month` datetime DEFAULT NULL, `scheme_id` bigint DEFAULT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_hrm_insurance_employee` (`tenant_id`,`employee_id`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教职工参保信息';

CREATE TABLE IF NOT EXISTS `hrm_recruit_channel` (
  `id` bigint NOT NULL AUTO_INCREMENT, `system_flag` bit(1) NOT NULL DEFAULT b'0', `status` tinyint NOT NULL DEFAULT 0,
  `name` varchar(100) NOT NULL, `sort` int NOT NULL DEFAULT 0, `remark` varchar(500) DEFAULT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_hrm_channel_tenant` (`tenant_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='招聘渠道（教职工主档依赖）';

-- HRM 菜单只保留教职工主档。其余招聘、考勤、薪资、社保、绩效、工作台、
-- 字段设置、员工端和附属档案入口停用，避免展示本次教育版未实现的页面。
UPDATE `system_menu` SET `status` = 1, `visible` = b'0', `updater` = 'education', `update_time` = NOW()
WHERE `id` BETWEEN 1476 AND 1636
  AND `id` NOT IN (1476,1477,1478,1479,1480,1481,1482,1483,1484)
  AND `deleted` = b'0';
UPDATE `system_menu` SET `status` = 0, `visible` = b'1', `updater` = 'education', `update_time` = NOW()
WHERE `id` IN (1476,1477,1478,1479,1480,1481,1482,1483,1484)
  AND `deleted` = b'0';

-- 只启用教职工入转调离生命周期任务；薪资、绩效等裁剪模块保持停用。
UPDATE `infra_job` SET `status` = 0, `updater` = 'education', `update_time` = NOW()
WHERE `handler_name` = 'hrmEmployeeChangeJob' AND `deleted` = b'0';
UPDATE `infra_job` SET `status` = 1, `updater` = 'education', `update_time` = NOW()
WHERE `handler_name` IN ('hrmSalaryChangeJob', 'hrmPerformanceAppealTimeoutJob') AND `deleted` = b'0';

-- 兼容旧环境的菜单资源。注意：固定编号只允许写入空闲槽位；当前主库的教育菜单使用 30000+
-- 动态编号，Agent 菜单由 education_agent.sql 按组件路径安全创建。
INSERT IGNORE INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
VALUES
(2100,'智慧教育管理','',1,80,0,'/education','ep:school',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2101,'校区查询','education:campus:query',3,1,2140,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2102,'校区创建','education:campus:create',3,2,2140,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2103,'校区更新','education:campus:update',3,3,2140,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2104,'校区删除','education:campus:delete',3,4,2140,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2105,'学年查询','education:academic-year:query',3,5,2141,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2106,'学年创建','education:academic-year:create',3,6,2141,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2107,'学年更新','education:academic-year:update',3,7,2141,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2108,'学年删除','education:academic-year:delete',3,8,2141,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2109,'年级查询','education:grade:query',3,9,2142,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2110,'年级创建','education:grade:create',3,10,2142,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2111,'年级更新','education:grade:update',3,11,2142,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2112,'年级删除','education:grade:delete',3,12,2142,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2113,'班级查询','education:class:query',3,13,2143,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2114,'班级创建','education:class:create',3,14,2143,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2115,'班级更新','education:class:update',3,15,2143,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2116,'班级删除','education:class:delete',3,16,2143,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2117,'学科查询','education:subject:query',3,17,2144,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2118,'学科创建','education:subject:create',3,18,2144,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2119,'学科更新','education:subject:update',3,19,2144,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2120,'学科删除','education:subject:delete',3,20,2144,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2121,'教师查询','education:teacher:query',3,21,2145,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2122,'教师创建','education:teacher:create',3,22,2145,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2123,'教师更新','education:teacher:update',3,23,2145,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2124,'教师删除','education:teacher:delete',3,24,2145,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2125,'学生查询','education:student:query',3,25,2146,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2126,'学生创建','education:student:create',3,26,2146,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2127,'学生更新','education:student:update',3,27,2146,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2128,'学生删除','education:student:delete',3,28,2146,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2129,'学生导出','education:student:export',3,29,2146,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2130,'家长查询','education:guardian:query',3,30,2147,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2131,'家长创建','education:guardian:create',3,31,2147,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2132,'家长更新','education:guardian:update',3,32,2147,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2133,'家长删除','education:guardian:delete',3,33,2147,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2134,'任课查询','education:assignment:query',3,34,2148,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2135,'任课创建','education:assignment:create',3,35,2148,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2136,'任课更新','education:assignment:update',3,36,2148,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2137,'任课删除','education:assignment:delete',3,37,2148,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2138,'教职工开通账号','hrm:employee:open-account',3,38,1478,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2140,'校区管理','education:campus:query',2,1,2100,'campus','ep:location','education/campus/index','EducationCampus',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2141,'学年管理','education:academic-year:query',2,2,2100,'academic-year','ep:calendar','education/academicYear/index','EducationAcademicYear',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2142,'年级管理','education:grade:query',2,3,2100,'grade','ep:collection','education/grade/index','EducationGrade',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2143,'班级管理','education:class:query',2,4,2100,'class','ep:office-building','education/class/index','EducationClass',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2144,'学科管理','education:subject:query',2,5,2100,'subject','ep:reading','education/subject/index','EducationSubject',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2145,'教师管理','education:teacher:query',2,6,2100,'teacher','ep:user','education/teacher/index','EducationTeacher',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2146,'学生管理','education:student:query',2,7,2100,'student','ep:user-filled','education/student/index','EducationStudent',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2147,'家长管理','education:guardian:query',2,8,2100,'guardian','ep:avatar','education/guardian/index','EducationGuardian',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2148,'任课管理','education:assignment:query',2,9,2100,'teaching-assignment','ep:notebook','education/teachingAssignment/index','EducationTeachingAssignment',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0');

INSERT IGNORE INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
VALUES
(2149,'排课管理','education:schedule:query',2,10,2100,'course-schedule','ep:grid','education/courseSchedule/index','EducationCourseSchedule',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2150,'课表查询','education:schedule:query',3,1,2149,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2151,'排课创建','education:schedule:create',3,2,2149,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2152,'排课更新','education:schedule:update',3,3,2149,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2153,'排课删除','education:schedule:delete',3,4,2149,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0');

INSERT IGNORE INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
VALUES
(2154,'考试管理','education:exam:query',2,11,2100,'exam','ep:document-checked','education/exam/index','EducationExam',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2155,'考试查询','education:exam:query',3,1,2154,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2156,'考试创建','education:exam:create',3,2,2154,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2157,'考试更新','education:exam:update',3,3,2154,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2158,'考试删除','education:exam:delete',3,4,2154,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0');

INSERT IGNORE INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
VALUES
(2159,'成绩录入','',2,12,30300,'exam-score-entry','ep:edit-pen','education/exam/score-entry','EducationExamScoreEntry',0,b'0',b'0',b'0','0',NOW(),'0',NOW(),b'0'),
(2160,'成绩查询','education:score:query',3,1,2159,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2161,'成绩创建','education:score:create',3,2,2159,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2162,'成绩更新','education:score:update',3,3,2159,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2163,'成绩删除','education:score:delete',3,4,2159,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2164,'成绩导入','education:score:import',3,5,2159,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2165,'考场安排','education:exam-room:query',2,13,2100,'exam-room','ep:place','education/examRoom/index','EducationExamRoom',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2166,'考场查询','education:exam-room:query',3,1,2165,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2167,'考场创建','education:exam-room:create',3,2,2165,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2168,'考场更新','education:exam-room:update',3,3,2165,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2169,'考场删除','education:exam-room:delete',3,4,2165,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'),
(2170,'生成考场安排','education:exam-room:generate',3,5,2165,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0');

-- 兼容已经执行过旧版 education.sql 的环境：修正菜单名称、父子关系和路由。
UPDATE `system_menu` SET `name` = '智慧教育管理', `path` = '/education', `icon` = 'ep:school',
  `status` = 0, `visible` = b'1', `updater` = 'education', `update_time` = NOW()
WHERE `id` = 2100 AND `deleted` = b'0' AND `permission` = ''
  AND `name` IN ('智慧教育管理', '智慧教育');
UPDATE `system_menu` SET `parent_id` = CASE
  WHEN `id` BETWEEN 2101 AND 2104 THEN 2140
  WHEN `id` BETWEEN 2105 AND 2108 THEN 2141
  WHEN `id` BETWEEN 2109 AND 2112 THEN 2142
  WHEN `id` BETWEEN 2113 AND 2116 THEN 2143
  WHEN `id` BETWEEN 2117 AND 2120 THEN 2144
  WHEN `id` BETWEEN 2121 AND 2124 THEN 2145
  WHEN `id` BETWEEN 2125 AND 2129 THEN 2146
  WHEN `id` BETWEEN 2130 AND 2133 THEN 2147
  WHEN `id` BETWEEN 2134 AND 2137 THEN 2148
  ELSE `parent_id` END,
  `updater` = 'education', `update_time` = NOW()
WHERE `id` BETWEEN 2101 AND 2137 AND `deleted` = b'0'
  AND `permission` LIKE 'education:%';
UPDATE `system_menu` SET `parent_id` = 1478, `updater` = 'education', `update_time` = NOW()
WHERE `id` = 2138 AND `deleted` = b'0' AND `permission` = 'hrm:employee:open-account';

-- 成绩管理合并到考试管理：该路由考试列表的“成绩录入”按钮打开，不单独出现在侧边栏。
UPDATE `system_menu` SET `name` = '成绩录入', `parent_id` = 2100, `sort` = 12,
  `path` = 'exam-score-entry', `icon` = 'ep:edit-pen', `component` = 'education/exam/score-entry',
  `component_name` = 'EducationExamScoreEntry', `visible` = b'0', `keep_alive` = b'0', `always_show` = b'0',
  `updater` = 'education', `update_time` = NOW()
WHERE `id` = 2159 AND `deleted` = b'0'
  AND (`permission` LIKE 'education:%' OR `component` = 'education/exam/score-entry');

-- 现有学校租户管理员获得新权限。普通角色必须在系统角色管理和 /education/role-data-scope/save 中显式配置。
INSERT INTO `system_role_menu` (`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT r.id, m.id, '0', NOW(), '0', NOW(), b'0', r.tenant_id
FROM `system_role` r JOIN `system_menu` m ON m.id BETWEEN 2100 AND 2170
WHERE r.code IN ('super_admin','tenant_admin') AND r.deleted = b'0' AND m.deleted = b'0'
  AND (m.permission LIKE 'education:%' OR m.component LIKE 'education/%'
       OR (m.permission = '' AND m.name IN ('智慧教育管理', '智慧教育')))
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm
                  WHERE rm.role_id = r.id AND rm.menu_id = m.id AND rm.deleted = b'0');
