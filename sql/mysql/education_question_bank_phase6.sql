-- 第六阶段：主知识点、逐题作答与错题基础数据。可重复执行。
DROP PROCEDURE IF EXISTS `edu_phase6_add_column`;
DELIMITER $$
CREATE PROCEDURE `edu_phase6_add_column`(IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition VARCHAR(512))
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
                 AND TABLE_NAME = p_table AND COLUMN_NAME = p_column) THEN
    SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;
CALL `edu_phase6_add_column`('edu_question_knowledge_rel', 'is_primary',
  'bit(1) NOT NULL DEFAULT b''0'' COMMENT ''是否主知识点'' AFTER `weight`');
DROP PROCEDURE IF EXISTS `edu_phase6_add_column`;

-- 旧数据将每道题关联记录中 ID 最小的一条设置为主知识点。
UPDATE `edu_question_knowledge_rel` rel
JOIN (SELECT `question_id`, MIN(`id`) AS `primary_id` FROM `edu_question_knowledge_rel` GROUP BY `question_id`) first_rel
  ON first_rel.`primary_id` = rel.`id`
SET rel.`is_primary` = b'1';

CREATE TABLE IF NOT EXISTS `edu_exam_question_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
  `exam_id` bigint NOT NULL COMMENT '考试编号',
  `exam_subject_id` bigint NULL COMMENT '考试科目编号',
  `student_id` bigint NOT NULL COMMENT '学生编号',
  `question_id` bigint NOT NULL COMMENT '题目编号',
  `student_answer` longtext NULL COMMENT '学生答案',
  `score` decimal(8,2) NOT NULL DEFAULT 0 COMMENT '得分',
  `full_score` decimal(8,2) NOT NULL DEFAULT 0 COMMENT '满分',
  `is_correct` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否正确',
  `answer_time` datetime NULL COMMENT '作答时间',
  `creator` varchar(64) NULL DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) NULL DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_exam_question_student` (`tenant_id`, `exam_id`, `student_id`, `question_id`, `deleted`),
  KEY `idx_question_answer` (`tenant_id`, `question_id`, `is_correct`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='考试逐题作答记录';

CREATE TABLE IF NOT EXISTS `edu_wrong_question` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
  `student_id` bigint NOT NULL COMMENT '学生编号',
  `question_id` bigint NOT NULL COMMENT '题目编号',
  `subject_id` bigint NOT NULL COMMENT '学科编号',
  `grade_id` bigint NOT NULL COMMENT '年级编号',
  `wrong_count` int NOT NULL DEFAULT 1 COMMENT '累计错误次数',
  `last_wrong_time` datetime NULL COMMENT '最近错误时间',
  `mastered` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否已掌握',
  `creator` varchar(64) NULL DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) NULL DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_student_wrong_question` (`tenant_id`, `student_id`, `question_id`, `deleted`),
  KEY `idx_wrong_scope` (`tenant_id`, `school_id`, `subject_id`, `grade_id`, `mastered`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学生错题本';
