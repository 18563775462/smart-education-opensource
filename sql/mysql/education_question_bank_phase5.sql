-- 知识点/题库第五阶段：重复题指纹与题目版本历史。可重复执行。
DROP PROCEDURE IF EXISTS `edu_question_phase5_add_column`;
DELIMITER $$
CREATE PROCEDURE `edu_question_phase5_add_column`(IN p_column VARCHAR(64), IN p_definition VARCHAR(512))
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_question' AND COLUMN_NAME = p_column) THEN
    SET @ddl = CONCAT('ALTER TABLE `edu_question` ADD COLUMN `', p_column, '` ', p_definition);
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;
CALL `edu_question_phase5_add_column`('content_hash', 'varchar(64) NULL COMMENT ''标准化题干 SHA-256'' AFTER `stem`');
DROP PROCEDURE IF EXISTS `edu_question_phase5_add_column`;

UPDATE `edu_question` SET `content_hash` = SHA2(LOWER(TRIM(`stem`)), 256)
WHERE (`content_hash` IS NULL OR `content_hash` = '') AND `deleted` = b'0';

CREATE TABLE IF NOT EXISTS `edu_question_version` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
  `question_id` bigint NOT NULL COMMENT '题目编号',
  `version_no` int NOT NULL COMMENT '版本号',
  `snapshot_json` longtext NOT NULL COMMENT '题目内容快照',
  `operator_user_id` bigint NOT NULL COMMENT '操作人账号',
  `change_summary` varchar(255) NULL COMMENT '变更摘要',
  `creator` varchar(64) NULL DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) NULL DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_question_version` (`tenant_id`, `question_id`, `version_no`, `deleted`),
  KEY `idx_question_version_time` (`tenant_id`, `question_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教育题目内容版本';

DROP PROCEDURE IF EXISTS `edu_phase5_add_index`;
DELIMITER $$
CREATE PROCEDURE `edu_phase5_add_index`(IN p_index VARCHAR(64), IN p_columns VARCHAR(512))
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_question' AND INDEX_NAME = p_index) THEN
    SET @ddl = CONCAT('ALTER TABLE `edu_question` ADD INDEX `', p_index, '` (', p_columns, ')');
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;
CALL `edu_phase5_add_index`('idx_question_content_hash', '`tenant_id`,`bank_id`,`content_hash`,`deleted`');
DROP PROCEDURE IF EXISTS `edu_phase5_add_index`;
