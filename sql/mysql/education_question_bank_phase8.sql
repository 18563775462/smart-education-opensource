-- 第八阶段：考试试卷、试卷题目及逐题阅卷。可重复执行。
CREATE TABLE IF NOT EXISTS `edu_exam_paper` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
  `exam_id` bigint NOT NULL COMMENT '考试编号',
  `exam_subject_id` bigint NOT NULL COMMENT '考试科目编号',
  `subject_id` bigint NOT NULL COMMENT '学科编号',
  `grade_id` bigint NOT NULL COMMENT '年级编号',
  `name` varchar(255) NOT NULL COMMENT '试卷名称',
  `total_score` decimal(8,2) NOT NULL DEFAULT 0 COMMENT '试卷总分',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态：0草稿 1已发布',
  `remark` varchar(500) NULL COMMENT '备注',
  `creator` varchar(64) NULL DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) NULL DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_exam_paper` (`tenant_id`, `exam_id`, `deleted`),
  KEY `idx_paper_scope` (`tenant_id`, `school_id`, `subject_id`, `grade_id`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='考试试卷';

CREATE TABLE IF NOT EXISTS `edu_exam_paper_question` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
  `paper_id` bigint NOT NULL COMMENT '试卷编号',
  `question_id` bigint NOT NULL COMMENT '题目编号',
  `question_snapshot_json` longtext NULL COMMENT '组卷时固定内容与知识点，不反填旧数据',
  `snapshot_version` int NULL COMMENT '快照格式版本',
  `snapshot_hash` varchar(64) NULL COMMENT '快照SHA-256',
  `snapshot_captured_at` datetime NULL COMMENT '实际捕获时间',
  `question_no` varchar(32) NOT NULL COMMENT '题号',
  `section_name` varchar(100) NULL COMMENT '大题名称',
  `score` decimal(8,2) NOT NULL COMMENT '本题分值',
  `sort` int NOT NULL DEFAULT 0 COMMENT '排序',
  `creator` varchar(64) NULL DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) NULL DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_paper_question` (`tenant_id`, `paper_id`, `question_id`, `deleted`),
  UNIQUE KEY `uk_paper_question_no` (`tenant_id`, `paper_id`, `question_no`, `deleted`),
  KEY `idx_paper_question_sort` (`tenant_id`, `paper_id`, `sort`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='考试试卷题目';

DROP PROCEDURE IF EXISTS `edu_phase8_add_column`;
DELIMITER $$
CREATE PROCEDURE `edu_phase8_add_column`(IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition VARCHAR(512))
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
                 AND TABLE_NAME = p_table AND COLUMN_NAME = p_column) THEN
    SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;
CALL `edu_phase8_add_column`('edu_exam_question_record', 'paper_question_id',
  'bigint NULL COMMENT ''试卷题目编号'' AFTER `question_id`');
CALL `edu_phase8_add_column`('edu_exam_question_record', 'review_status',
  'tinyint NOT NULL DEFAULT 0 COMMENT ''阅卷状态：0未阅 1已阅'' AFTER `correct_flag`');
CALL `edu_phase8_add_column`('edu_exam_question_record', 'review_user_id',
  'bigint NULL COMMENT ''阅卷人用户编号'' AFTER `review_status`');
CALL `edu_phase8_add_column`('edu_exam_question_record', 'review_time',
  'datetime NULL COMMENT ''阅卷时间'' AFTER `review_user_id`');
CALL `edu_phase8_add_column`('edu_exam_question_record', 'remark',
  'varchar(500) NULL COMMENT ''阅卷备注'' AFTER `review_time`');
DROP PROCEDURE IF EXISTS `edu_phase8_add_column`;

SET @has_record_unique := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_exam_question_record'
    AND INDEX_NAME = 'uk_exam_student_paper_question');
SET @record_unique_ddl := IF(@has_record_unique = 0,
  'ALTER TABLE `edu_exam_question_record` ADD UNIQUE KEY `uk_exam_student_paper_question` (`tenant_id`,`exam_id`,`student_id`,`paper_question_id`,`deleted`)',
  'SELECT 1');
PREPARE stmt FROM @record_unique_ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 修复旧脚本 ID 冲突导致“成绩录入”被挂到公众号粉丝按钮下的问题。
SET @edu_exam_group_id := (SELECT `id` FROM `system_menu`
  WHERE `deleted` = b'0' AND `path` = 'exam' AND `name` IN ('考试成绩', '考试管理') ORDER BY `id` DESC LIMIT 1);
UPDATE `system_menu`
SET `parent_id` = @edu_exam_group_id, `path` = 'exam-score-entry', `type` = 2,
    `permission` = '', `component` = 'education/exam/score-entry', `component_name` = 'EducationExamScoreEntry',
    `visible` = b'0', `keep_alive` = b'0'
WHERE `id` = 2159 AND @edu_exam_group_id IS NOT NULL;
