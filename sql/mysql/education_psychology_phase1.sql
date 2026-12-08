-- 心理服务第一阶段：量表、题目、选项和确定性结果规则
-- AI/Agent 能力只接 Agent V2；本文件中的计分与风险分级由 Java 确定性执行。

DROP PROCEDURE IF EXISTS `edu_psych_add_column`;
DELIMITER $$
CREATE PROCEDURE `edu_psych_add_column`(IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition TEXT)
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND COLUMN_NAME = p_column) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
        PREPARE statement FROM @ddl; EXECUTE statement; DEALLOCATE PREPARE statement;
    END IF;
END$$
DELIMITER ;

CALL `edu_psych_add_column`('edu_psych_scale', 'description',
    'varchar(2000) NOT NULL DEFAULT '''' COMMENT ''量表说明'' AFTER `applicable_stage`');
CALL `edu_psych_add_column`('edu_psych_scale', 'estimated_minutes',
    'int NOT NULL DEFAULT 5 COMMENT ''预计用时（分钟）'' AFTER `description`');
CALL `edu_psych_add_column`('edu_psych_scale', 'result_rule_json',
    'longtext COMMENT ''确定性结果分级规则 JSON'' AFTER `question_count`');
CALL `edu_psych_add_column`('edu_psych_scale', 'version_no',
    'int NOT NULL DEFAULT 1 COMMENT ''版本号'' AFTER `result_rule_json`');
CALL `edu_psych_add_column`('edu_psych_scale_question', 'dimension_code',
    'varchar(50) NOT NULL DEFAULT ''GENERAL'' COMMENT ''维度编码'' AFTER `question_type`');
CALL `edu_psych_add_column`('edu_psych_scale_question', 'required_flag',
    'bit(1) NOT NULL DEFAULT b''1'' COMMENT ''是否必答'' AFTER `dimension_code`');
DROP PROCEDURE IF EXISTS `edu_psych_add_column`;

SET @psych_question_index_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_psych_scale_question'
      AND INDEX_NAME = 'uk_scale_question_no');
SET @psych_question_index_ddl := IF(@psych_question_index_exists = 0,
    'ALTER TABLE `edu_psych_scale_question` ADD UNIQUE KEY `uk_scale_question_no` (`scale_id`, `question_no`)',
    'SELECT 1');
PREPARE statement FROM @psych_question_index_ddl; EXECUTE statement; DEALLOCATE PREPARE statement;

SET @psych_option_index_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_psych_scale_option'
      AND INDEX_NAME = 'uk_question_option_label');
SET @psych_option_index_ddl := IF(@psych_option_index_exists = 0,
    'ALTER TABLE `edu_psych_scale_option` ADD UNIQUE KEY `uk_question_option_label` (`question_id`, `option_label`)',
    'SELECT 1');
PREPARE statement FROM @psych_option_index_ddl; EXECUTE statement; DEALLOCATE PREPARE statement;

-- 第二阶段：测评提交幂等、量表版本快照和维度得分。
DROP PROCEDURE IF EXISTS `edu_psych_add_column`;
DELIMITER $$
CREATE PROCEDURE `edu_psych_add_column`(IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition TEXT)
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND COLUMN_NAME = p_column) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
        PREPARE statement FROM @ddl; EXECUTE statement; DEALLOCATE PREPARE statement;
    END IF;
END$$
DELIMITER ;
CALL `edu_psych_add_column`('edu_psych_assessment', 'submission_token',
    'varchar(64) NOT NULL COMMENT ''客户端幂等令牌'' AFTER `assessment_no`');
CALL `edu_psych_add_column`('edu_psych_assessment', 'scale_version',
    'int NOT NULL DEFAULT 1 COMMENT ''提交时量表版本'' AFTER `scale_id`');
CALL `edu_psych_add_column`('edu_psych_assessment', 'dimension_scores_json',
    'longtext COMMENT ''维度得分 JSON'' AFTER `total_score`');
CALL `edu_psych_add_column`('edu_psych_assessment', 'completed_by_user_id',
    'bigint NOT NULL DEFAULT 0 COMMENT ''实际提交账号'' AFTER `student_id`');
DROP PROCEDURE IF EXISTS `edu_psych_add_column`;

SET @psych_submission_index_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_psych_assessment'
      AND INDEX_NAME = 'uk_psych_submission_token');
SET @psych_submission_index_ddl := IF(@psych_submission_index_exists = 0,
    'ALTER TABLE `edu_psych_assessment` ADD UNIQUE KEY `uk_psych_submission_token` (`tenant_id`, `submission_token`)',
    'SELECT 1');
PREPARE statement FROM @psych_submission_index_ddl; EXECUTE statement; DEALLOCATE PREPARE statement;

SET @psych_answer_index_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_psych_assessment_answer'
      AND INDEX_NAME = 'uk_psych_assessment_question');
SET @psych_answer_index_ddl := IF(@psych_answer_index_exists = 0,
    'ALTER TABLE `edu_psych_assessment_answer` ADD UNIQUE KEY `uk_psych_assessment_question` (`assessment_id`, `question_id`)',
    'SELECT 1');
PREPARE statement FROM @psych_answer_index_ddl; EXECUTE statement; DEALLOCATE PREPARE statement;

SET @psych_warning_index_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_psych_warning'
      AND INDEX_NAME = 'uk_psych_warning_source');
SET @psych_warning_index_ddl := IF(@psych_warning_index_exists = 0,
    'ALTER TABLE `edu_psych_warning` ADD UNIQUE KEY `uk_psych_warning_source` (`tenant_id`, `source_type`, `source_id`)',
    'SELECT 1');
PREPARE statement FROM @psych_warning_index_ddl; EXECUTE statement; DEALLOCATE PREPARE statement;

CREATE TABLE IF NOT EXISTS `edu_psych_warning_handle_log` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
    `warning_id` bigint NOT NULL COMMENT '预警编号',
    `operator_user_id` bigint NOT NULL COMMENT '操作账号',
    `before_status` tinyint NOT NULL COMMENT '操作前状态',
    `after_status` tinyint NOT NULL COMMENT '操作后状态',
    `handle_remark` varchar(1000) NOT NULL COMMENT '处置说明',
    `handle_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '处置时间',
    PRIMARY KEY (`id`),
    KEY `idx_psych_warning_handle_log` (`tenant_id`, `warning_id`, `handle_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='心理预警处置审计日志';

-- 第四阶段：心理指导内容审核、发布和 Agent V2 RAG 同步状态。
-- publish_status：0 未发布、1 已发布、2 已下线；audit_status：0 草稿、1 待审核、2 已通过、3 已驳回。
DROP PROCEDURE IF EXISTS `edu_psych_add_column`;
DELIMITER $$
CREATE PROCEDURE `edu_psych_add_column`(IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition TEXT)
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND COLUMN_NAME = p_column) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
        PREPARE statement FROM @ddl; EXECUTE statement; DEALLOCATE PREPARE statement;
    END IF;
END$$
DELIMITER ;
CALL `edu_psych_add_column`('edu_psych_guidance_content', 'summary',
    'varchar(500) NOT NULL DEFAULT '''' COMMENT ''摘要'' AFTER `content`');
CALL `edu_psych_add_column`('edu_psych_guidance_content', 'keywords',
    'varchar(500) NOT NULL DEFAULT '''' COMMENT ''检索关键词'' AFTER `summary`');
CALL `edu_psych_add_column`('edu_psych_guidance_content', 'source_name',
    'varchar(200) NOT NULL DEFAULT '''' COMMENT ''来源名称'' AFTER `keywords`');
CALL `edu_psych_add_column`('edu_psych_guidance_content', 'source_url',
    'varchar(1000) NOT NULL DEFAULT '''' COMMENT ''来源地址'' AFTER `source_name`');
CALL `edu_psych_add_column`('edu_psych_guidance_content', 'version_no',
    'int NOT NULL DEFAULT 1 COMMENT ''内容版本'' AFTER `target_stage`');
CALL `edu_psych_add_column`('edu_psych_guidance_content', 'audit_status',
    'tinyint NOT NULL DEFAULT 0 COMMENT ''审核状态'' AFTER `version_no`');
CALL `edu_psych_add_column`('edu_psych_guidance_content', 'audit_remark',
    'varchar(1000) NOT NULL DEFAULT '''' COMMENT ''审核意见'' AFTER `audit_status`');
CALL `edu_psych_add_column`('edu_psych_guidance_content', 'auditor_user_id',
    'bigint NOT NULL DEFAULT 0 COMMENT ''审核账号'' AFTER `audit_remark`');
CALL `edu_psych_add_column`('edu_psych_guidance_content', 'audit_time',
    'datetime NULL COMMENT ''审核时间'' AFTER `auditor_user_id`');
CALL `edu_psych_add_column`('edu_psych_guidance_content', 'published_by_user_id',
    'bigint NOT NULL DEFAULT 0 COMMENT ''发布账号'' AFTER `publish_status`');
CALL `edu_psych_add_column`('edu_psych_guidance_content', 'published_time',
    'datetime NULL COMMENT ''发布时间'' AFTER `published_by_user_id`');
CALL `edu_psych_add_column`('edu_psych_guidance_content', 'rag_sync_status',
    'tinyint NOT NULL DEFAULT 0 COMMENT ''Agent V2 RAG 同步状态：0未同步 1待同步 2已同步 3失败'' AFTER `published_time`');
CALL `edu_psych_add_column`('edu_psych_guidance_content', 'rag_document_id',
    'bigint NOT NULL DEFAULT 0 COMMENT ''Agent V2 知识文档编号'' AFTER `rag_sync_status`');
DROP PROCEDURE IF EXISTS `edu_psych_add_column`;

CREATE TABLE IF NOT EXISTS `edu_psych_guidance_audit_log` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
    `guidance_id` bigint NOT NULL COMMENT '心理指导内容编号',
    `operator_user_id` bigint NOT NULL COMMENT '操作账号',
    `action_type` tinyint NOT NULL COMMENT '动作：1提交审核 2审核通过 3审核驳回 4发布 5下线',
    `before_audit_status` tinyint NOT NULL COMMENT '操作前审核状态',
    `after_audit_status` tinyint NOT NULL COMMENT '操作后审核状态',
    `remark` varchar(1000) NOT NULL DEFAULT '' COMMENT '操作说明',
    `operation_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
    PRIMARY KEY (`id`),
    KEY `idx_psych_guidance_audit` (`tenant_id`, `guidance_id`, `operation_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='心理指导审核发布审计日志';

SET @psych_guidance_search_index_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_psych_guidance_content'
      AND INDEX_NAME = 'idx_psych_guidance_publish');
SET @psych_guidance_search_index_ddl := IF(@psych_guidance_search_index_exists = 0,
    'ALTER TABLE `edu_psych_guidance_content` ADD KEY `idx_psych_guidance_publish` (`tenant_id`, `school_id`, `publish_status`, `target_stage`)',
    'SELECT 1');
PREPARE statement FROM @psych_guidance_search_index_ddl; EXECUTE statement; DEALLOCATE PREPARE statement;

-- 第五阶段：心理咨询个案、隐私字段和人工复核后的 Agent V2 辅助分析。
DROP PROCEDURE IF EXISTS `edu_psych_add_column`;
DELIMITER $$
CREATE PROCEDURE `edu_psych_add_column`(IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition TEXT)
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND COLUMN_NAME = p_column) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
        PREPARE statement FROM @ddl; EXECUTE statement; DEALLOCATE PREPARE statement;
    END IF;
END$$
DELIMITER ;
CALL `edu_psych_add_column`('edu_ai_psych_consultation', 'request_title',
    'varchar(200) NOT NULL DEFAULT '''' COMMENT ''咨询主题'' AFTER `consultation_no`');
CALL `edu_psych_add_column`('edu_ai_psych_consultation', 'request_content',
    'text COMMENT ''加密的咨询诉求'' AFTER `request_title`');
CALL `edu_psych_add_column`('edu_ai_psych_consultation', 'student_visible_summary',
    'varchar(2000) NOT NULL DEFAULT '''' COMMENT ''学生可见摘要'' AFTER `dialogue_summary`');
CALL `edu_psych_add_column`('edu_ai_psych_consultation', 'privacy_level',
    'tinyint NOT NULL DEFAULT 2 COMMENT ''隐私等级：1一般 2保密 3严格保密'' AFTER `student_visible_summary`');
CALL `edu_psych_add_column`('edu_ai_psych_consultation', 'created_by_user_id',
    'bigint NOT NULL DEFAULT 0 COMMENT ''发起账号'' AFTER `privacy_level`');
CALL `edu_psych_add_column`('edu_ai_psych_consultation', 'agent_runtime_version',
    'varchar(20) NOT NULL DEFAULT '''' COMMENT ''AI 运行时，仅允许 agent-v2'' AFTER `ai_insight`');
CALL `edu_psych_add_column`('edu_ai_psych_consultation', 'ai_analysis_status',
    'tinyint NOT NULL DEFAULT 0 COMMENT ''V2分析状态：0未分析 1待分析 2已生成 3失败 4已复核'' AFTER `agent_runtime_version`');
CALL `edu_psych_add_column`('edu_ai_psych_consultation', 'ai_analysis_json',
    'longtext COMMENT ''加密的 Agent V2 辅助分析 JSON'' AFTER `ai_analysis_status`');
CALL `edu_psych_add_column`('edu_ai_psych_consultation', 'human_review_user_id',
    'bigint NOT NULL DEFAULT 0 COMMENT ''人工复核账号'' AFTER `ai_analysis_json`');
CALL `edu_psych_add_column`('edu_ai_psych_consultation', 'human_review_time',
    'datetime NULL COMMENT ''人工复核时间'' AFTER `human_review_user_id`');
DROP PROCEDURE IF EXISTS `edu_psych_add_column`;

CREATE TABLE IF NOT EXISTS `edu_psych_consultation_log` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
    `consultation_id` bigint NOT NULL COMMENT '咨询个案编号',
    `operator_user_id` bigint NOT NULL COMMENT '操作账号',
    `before_status` tinyint NOT NULL COMMENT '操作前状态',
    `after_status` tinyint NOT NULL COMMENT '操作后状态',
    `action_type` tinyint NOT NULL COMMENT '动作：1创建 2开始 3完成 4归档 5取消 6V2复核 7分派',
    `remark` varchar(1000) NOT NULL DEFAULT '' COMMENT '操作说明',
    `operation_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
    PRIMARY KEY (`id`),
    KEY `idx_psych_consultation_log` (`tenant_id`, `consultation_id`, `operation_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='心理咨询个案操作日志';

SET @psych_consultation_counselor_index_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_ai_psych_consultation'
      AND INDEX_NAME = 'idx_psych_consultation_counselor');
SET @psych_consultation_counselor_index_ddl := IF(@psych_consultation_counselor_index_exists = 0,
    'ALTER TABLE `edu_ai_psych_consultation` ADD KEY `idx_psych_consultation_counselor` (`tenant_id`, `school_id`, `counselor_id`, `consultation_status`)',
    'SELECT 1');
PREPARE statement FROM @psych_consultation_counselor_index_ddl; EXECUTE statement; DEALLOCATE PREPARE statement;

-- 加密后的文本长度会增长，使用 TEXT 避免密文被 varchar 截断。
ALTER TABLE `edu_ai_psych_consultation`
    MODIFY COLUMN `session_start_time` datetime NULL COMMENT '人工咨询实际开始时间',
    MODIFY COLUMN `student_visible_summary` text NULL COMMENT '加密的学生可见摘要',
    MODIFY COLUMN `archive_summary` text NULL COMMENT '加密的归档摘要',
    MODIFY COLUMN `ai_insight` text NULL COMMENT '加密的 Agent V2 辅助洞察',
    MODIFY COLUMN `next_step` text NULL COMMENT '加密的后续建议';

ALTER TABLE `edu_psych_consultation_log`
    MODIFY COLUMN `action_type` tinyint NOT NULL COMMENT '动作：1创建 2开始 3完成 4归档 5取消 6V2复核 7分派';

-- 审核与发布使用独立权限点；初始继承原“心理引导-修改”权限，之后可在角色管理中继续收窄。
INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`,
                           `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`)
SELECT '审核', 'edu:psych:guidance-content:audit', 3, 5, 30505, '', '#', NULL, NULL, 0, b'1', b'1', b'1'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu`
                  WHERE `permission` = 'edu:psych:guidance-content:audit' AND `deleted` = b'0');
INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`,
                           `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`)
SELECT '发布', 'edu:psych:guidance-content:publish', 3, 6, 30505, '', '#', NULL, NULL, 0, b'1', b'1', b'1'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu`
                  WHERE `permission` = 'edu:psych:guidance-content:publish' AND `deleted` = b'0');

SET @psych_guidance_audit_menu_id := (SELECT `id` FROM `system_menu`
    WHERE `permission` = 'edu:psych:guidance-content:audit' AND `deleted` = b'0' LIMIT 1);
SET @psych_guidance_publish_menu_id := (SELECT `id` FROM `system_menu`
    WHERE `permission` = 'edu:psych:guidance-content:publish' AND `deleted` = b'0' LIMIT 1);
INSERT INTO `system_role_menu` (`role_id`, `menu_id`, `creator`, `updater`, `tenant_id`)
SELECT source.`role_id`, @psych_guidance_audit_menu_id, 'system', 'system', source.`tenant_id`
FROM `system_role_menu` source
WHERE source.`menu_id` = 31223 AND source.`deleted` = b'0'
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` target
                  WHERE target.`role_id` = source.`role_id` AND target.`menu_id` = @psych_guidance_audit_menu_id
                    AND target.`tenant_id` = source.`tenant_id` AND target.`deleted` = b'0');
INSERT INTO `system_role_menu` (`role_id`, `menu_id`, `creator`, `updater`, `tenant_id`)
SELECT source.`role_id`, @psych_guidance_publish_menu_id, 'system', 'system', source.`tenant_id`
FROM `system_role_menu` source
WHERE source.`menu_id` = 31223 AND source.`deleted` = b'0'
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` target
                  WHERE target.`role_id` = source.`role_id` AND target.`menu_id` = @psych_guidance_publish_menu_id
                    AND target.`tenant_id` = source.`tenant_id` AND target.`deleted` = b'0');
