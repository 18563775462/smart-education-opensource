-- 智慧教育：知识点与题库管理（MySQL 8+，可重复执行）
-- 状态统一使用 0=启用、1=停用；题型 1单选 2多选 3判断 4填空 5简答 6计算 7综合。

CREATE TABLE IF NOT EXISTS `edu_knowledge_point` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
  `subject_id` bigint NOT NULL DEFAULT 0 COMMENT '学科编号',
  `grade_id` bigint NOT NULL DEFAULT 0 COMMENT '年级编号',
  `semester` tinyint NOT NULL DEFAULT 0 COMMENT '学期：0全年 1第一学期 2第二学期',
  `parent_id` bigint NOT NULL DEFAULT 0 COMMENT '父知识点编号',
  `knowledge_name` varchar(100) NOT NULL COMMENT '知识点名称',
  `knowledge_code` varchar(50) NOT NULL COMMENT '知识点编码',
  `knowledge_level` tinyint NOT NULL DEFAULT 1 COMMENT '层级',
  `sort` int NOT NULL DEFAULT 0 COMMENT '排序',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态：0启用 1停用',
  `description` text NULL COMMENT '教学要求与说明',
  `remark` varchar(500) NULL DEFAULT '' COMMENT '备注',
  `creator` varchar(64) NULL DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) NULL DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教育知识点';

CREATE TABLE IF NOT EXISTS `edu_question_bank` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
  `bank_name` varchar(100) NOT NULL COMMENT '题库名称',
  `subject_id` bigint NOT NULL DEFAULT 0 COMMENT '学科编号',
  `grade_id` bigint NOT NULL DEFAULT 0 COMMENT '年级编号',
  `bank_type` tinyint NOT NULL DEFAULT 1 COMMENT '题库类型：1学校公共 2教师个人 3系统题库',
  `owner_user_id` bigint NOT NULL DEFAULT 0 COMMENT '个人题库所有人账号编号',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态：0启用 1停用',
  `remark` varchar(500) NULL DEFAULT '' COMMENT '备注',
  `creator` varchar(64) NULL DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) NULL DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教育题库';

CREATE TABLE IF NOT EXISTS `edu_question` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
  `bank_id` bigint NOT NULL DEFAULT 0 COMMENT '题库编号',
  `subject_id` bigint NOT NULL DEFAULT 0 COMMENT '学科编号',
  `grade_id` bigint NOT NULL DEFAULT 0 COMMENT '年级编号',
  `question_type` tinyint NOT NULL DEFAULT 1 COMMENT '题型',
  `difficulty_level` tinyint NOT NULL DEFAULT 2 COMMENT '难度：1简单 2中等 3困难',
  `stem` text NOT NULL COMMENT '题干',
  `content_hash` varchar(64) NULL COMMENT '标准化题干 SHA-256',
  `options_json` longtext NULL COMMENT '结构化选项 JSON',
  `answer` text NULL COMMENT '答案 JSON 或文本',
  `analysis` text NULL COMMENT '解析',
  `default_score` decimal(8,2) NOT NULL DEFAULT 1.00 COMMENT '默认分值',
  `source_type` tinyint NOT NULL DEFAULT 1 COMMENT '来源：1原创 2导入 3复制 4AI',
  `source_name` varchar(255) NULL DEFAULT '' COMMENT '来源名称',
  `tags` varchar(500) NULL DEFAULT '' COMMENT '标签，逗号分隔',
  `owner_user_id` bigint NOT NULL DEFAULT 0 COMMENT '所有人账号编号',
  `audit_status` tinyint NOT NULL DEFAULT 0 COMMENT '审核：0草稿 1待审核 2通过 3驳回',
  `audit_remark` varchar(500) NULL COMMENT '审核意见',
  `auditor_user_id` bigint NULL COMMENT '审核人账号',
  `audit_time` datetime NULL COMMENT '审核时间',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态：0启用 1停用',
  `creator` varchar(64) NULL DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) NULL DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教育题目';

CREATE TABLE IF NOT EXISTS `edu_question_knowledge_rel` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
  `question_id` bigint NOT NULL DEFAULT 0 COMMENT '题目编号',
  `knowledge_point_id` bigint NOT NULL DEFAULT 0 COMMENT '知识点编号',
  `weight` decimal(8,2) NOT NULL DEFAULT 1.00 COMMENT '权重',
  `is_primary` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否主知识点',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='题目知识点关联';

CREATE TABLE IF NOT EXISTS `edu_question_audit_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
  `question_id` bigint NOT NULL COMMENT '题目编号',
  `action_type` tinyint NOT NULL COMMENT '动作：1提交审核 2审核通过 3审核驳回',
  `before_status` tinyint NOT NULL COMMENT '操作前审核状态',
  `after_status` tinyint NOT NULL COMMENT '操作后审核状态',
  `operator_user_id` bigint NOT NULL COMMENT '操作人账号',
  `remark` varchar(500) NULL COMMENT '意见',
  `creator` varchar(64) NULL DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) NULL DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_question_audit_log` (`tenant_id`, `question_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教育题目审核日志';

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
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教育题目内容版本';

DROP PROCEDURE IF EXISTS `edu_add_column_if_missing`;
DELIMITER $$
CREATE PROCEDURE `edu_add_column_if_missing`(IN p_table varchar(64), IN p_column varchar(64), IN p_definition text)
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = p_table AND column_name = p_column) THEN
    SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;

CALL edu_add_column_if_missing('edu_knowledge_point','grade_id','bigint NOT NULL DEFAULT 0 COMMENT ''年级编号'' AFTER `subject_id`');
CALL edu_add_column_if_missing('edu_knowledge_point','semester','tinyint NOT NULL DEFAULT 0 COMMENT ''学期：0全年 1第一学期 2第二学期'' AFTER `grade_id`');
CALL edu_add_column_if_missing('edu_knowledge_point','description','text NULL COMMENT ''教学要求与说明'' AFTER `status`');
CALL edu_add_column_if_missing('edu_question_bank','owner_user_id','bigint NOT NULL DEFAULT 0 COMMENT ''个人题库所有人账号编号'' AFTER `bank_type`');
CALL edu_add_column_if_missing('edu_question','options_json','longtext NULL COMMENT ''结构化选项 JSON'' AFTER `stem`');
CALL edu_add_column_if_missing('edu_question','content_hash','varchar(64) NULL COMMENT ''标准化题干 SHA-256'' AFTER `stem`');
CALL edu_add_column_if_missing('edu_question','default_score','decimal(8,2) NOT NULL DEFAULT 1.00 COMMENT ''默认分值'' AFTER `analysis`');
CALL edu_add_column_if_missing('edu_question','source_type','tinyint NOT NULL DEFAULT 1 COMMENT ''来源：1原创 2导入 3复制 4AI'' AFTER `default_score`');
CALL edu_add_column_if_missing('edu_question','source_name','varchar(255) NULL DEFAULT '''' COMMENT ''来源名称'' AFTER `source_type`');
CALL edu_add_column_if_missing('edu_question','tags','varchar(500) NULL DEFAULT '''' COMMENT ''标签，逗号分隔'' AFTER `source_name`');
CALL edu_add_column_if_missing('edu_question','owner_user_id','bigint NOT NULL DEFAULT 0 COMMENT ''所有人账号编号'' AFTER `tags`');
CALL edu_add_column_if_missing('edu_question','audit_status','tinyint NOT NULL DEFAULT 0 COMMENT ''审核：0草稿 1待审核 2通过 3驳回'' AFTER `owner_user_id`');
CALL edu_add_column_if_missing('edu_question','audit_remark','varchar(500) NULL COMMENT ''审核意见'' AFTER `audit_status`');
CALL edu_add_column_if_missing('edu_question','auditor_user_id','bigint NULL COMMENT ''审核人账号'' AFTER `audit_remark`');
CALL edu_add_column_if_missing('edu_question','audit_time','datetime NULL COMMENT ''审核时间'' AFTER `auditor_user_id`');
CALL edu_add_column_if_missing('edu_question_knowledge_rel','is_primary','bit(1) NOT NULL DEFAULT b''0'' COMMENT ''是否主知识点'' AFTER `weight`');

DROP PROCEDURE IF EXISTS `edu_add_column_if_missing`;

ALTER TABLE `edu_knowledge_point` MODIFY `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态：0启用 1停用';
ALTER TABLE `edu_question_bank` MODIFY `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态：0启用 1停用';
ALTER TABLE `edu_question` MODIFY `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态：0启用 1停用';
ALTER TABLE `edu_question` MODIFY `audit_status` tinyint NOT NULL DEFAULT 0 COMMENT '审核：0草稿 1待审核 2通过 3驳回';

DROP PROCEDURE IF EXISTS `edu_add_index_if_missing`;
DELIMITER $$
CREATE PROCEDURE `edu_add_index_if_missing`(IN p_table varchar(64), IN p_index varchar(64), IN p_columns text, IN p_unique boolean)
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = p_table AND index_name = p_index) THEN
    SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD ', IF(p_unique, 'UNIQUE ', ''),
                      'INDEX `', p_index, '` (', p_columns, ')');
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;

CALL edu_add_index_if_missing('edu_knowledge_point','uk_knowledge_code','`tenant_id`,`subject_id`,`grade_id`,`semester`,`knowledge_code`,`deleted`',TRUE);
CALL edu_add_index_if_missing('edu_knowledge_point','idx_knowledge_tree','`tenant_id`,`subject_id`,`grade_id`,`semester`,`parent_id`,`sort`',FALSE);
CALL edu_add_index_if_missing('edu_question_bank','idx_bank_scope','`tenant_id`,`subject_id`,`grade_id`,`bank_type`,`owner_user_id`,`status`',FALSE);
CALL edu_add_index_if_missing('edu_question','idx_question_filter','`tenant_id`,`bank_id`,`question_type`,`difficulty_level`,`status`',FALSE);
CALL edu_add_index_if_missing('edu_question','idx_question_content_hash','`tenant_id`,`bank_id`,`content_hash`,`deleted`',FALSE);
CALL edu_add_index_if_missing('edu_question_version','uk_question_version','`tenant_id`,`question_id`,`version_no`,`deleted`',TRUE);
CALL edu_add_index_if_missing('edu_question_knowledge_rel','uk_question_knowledge','`question_id`,`knowledge_point_id`',TRUE);
CALL edu_add_index_if_missing('edu_question_knowledge_rel','idx_knowledge_question','`knowledge_point_id`,`question_id`',FALSE);

DROP PROCEDURE IF EXISTS `edu_add_index_if_missing`;
