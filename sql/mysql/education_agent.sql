-- 智慧教育 Agent 第一阶段（MySQL 8+）
-- 仅创建模型调用所需的基础表，不包含任何 API Key 或模型初始化数据。

CREATE TABLE IF NOT EXISTS `ai_api_key` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `name` varchar(100) NOT NULL COMMENT '名称',
  `api_key` varchar(1024) NOT NULL COMMENT '密钥',
  `platform` varchar(50) NOT NULL COMMENT '平台',
  `url` varchar(1024) DEFAULT NULL COMMENT 'API 地址',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL COMMENT '学校租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_ai_api_key_platform_status` (`tenant_id`, `platform`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI API 密钥';

CREATE TABLE IF NOT EXISTS `ai_model` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `key_id` bigint NOT NULL COMMENT 'API 密钥编号',
  `name` varchar(100) NOT NULL COMMENT '模型名称',
  `model` varchar(100) NOT NULL COMMENT '模型标识',
  `platform` varchar(50) NOT NULL COMMENT '平台',
  `type` tinyint NOT NULL COMMENT '模型类型',
  `sort` int NOT NULL DEFAULT 0 COMMENT '排序',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态',
  `temperature` double DEFAULT NULL COMMENT '温度参数',
  `max_tokens` int DEFAULT NULL COMMENT '单次回复最大 Token 数',
  `max_contexts` int DEFAULT NULL COMMENT '最大上下文消息数',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL COMMENT '学校租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_ai_model_type_status_sort` (`tenant_id`, `type`, `status`, `sort`),
  KEY `idx_ai_model_key_id` (`tenant_id`, `key_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 模型';

CREATE TABLE IF NOT EXISTS `ai_chat_conversation` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '会话编号',
  `user_id` bigint NOT NULL COMMENT '用户编号',
  `education_student_id` bigint DEFAULT NULL COMMENT 'Agent 会话关联学生',
  `title` varchar(255) NOT NULL COMMENT '会话标题',
  `pinned` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否置顶',
  `pinned_time` datetime DEFAULT NULL COMMENT '置顶时间',
  `role_id` bigint DEFAULT NULL COMMENT 'AI 角色编号',
  `model_id` bigint NOT NULL COMMENT '模型编号',
  `model` varchar(100) NOT NULL COMMENT '模型标识',
  `system_message` text COMMENT '系统提示词',
  `temperature` double DEFAULT NULL COMMENT '温度参数',
  `max_tokens` int DEFAULT NULL COMMENT '单次回复最大 Token 数',
  `max_contexts` int DEFAULT NULL COMMENT '最大上下文消息数',
  `context_summary` text COMMENT 'Agent V2 长期会话摘要',
  `context_summary_tokens` int DEFAULT NULL COMMENT '摘要估算 Token 数',
  `context_summary_updated_at` datetime DEFAULT NULL COMMENT '摘要更新时间',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL COMMENT '学校租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_ai_chat_conversation_user` (`tenant_id`, `user_id`, `id`),
  KEY `idx_ai_chat_conversation_student` (`tenant_id`, `user_id`, `education_student_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 聊天会话';

CREATE TABLE IF NOT EXISTS `ai_chat_message` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '消息编号',
  `conversation_id` bigint NOT NULL COMMENT '会话编号',
  `reply_id` bigint DEFAULT NULL COMMENT '回复消息编号',
  `type` varchar(20) NOT NULL COMMENT '消息类型',
  `user_id` bigint NOT NULL COMMENT '用户编号',
  `role_id` bigint DEFAULT NULL COMMENT 'AI 角色编号',
  `model` varchar(100) NOT NULL COMMENT '模型标识',
  `model_id` bigint NOT NULL COMMENT '模型编号',
  `content` longtext COMMENT '消息内容',
  `question_context` longtext COMMENT 'Agent V2 题目与录题续接上下文',
  `reasoning_content` longtext COMMENT '推理内容',
  `use_context` bit(1) NOT NULL DEFAULT b'1' COMMENT '是否携带上下文',
  `segment_ids` varchar(2000) DEFAULT NULL COMMENT '知识库段落编号（逗号分隔）',
  `web_search_pages` json DEFAULT NULL COMMENT '联网搜索结果',
  `attachment_urls` json DEFAULT NULL COMMENT '附件地址',
  `client_request_id` varchar(80) DEFAULT NULL COMMENT 'Agent V2 客户端幂等请求编号',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL COMMENT '学校租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_ai_chat_message_conversation` (`tenant_id`, `conversation_id`, `id`),
  KEY `idx_ai_chat_message_user` (`tenant_id`, `user_id`)
  ,UNIQUE KEY `uk_ai_chat_message_request` (`tenant_id`, `user_id`, `client_request_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 聊天消息';

-- LongListTypeHandler 使用逗号分隔的 varchar。旧版初始化脚本可能将该列建成 JSON，
-- 写入多个分片编号时会触发 Invalid JSON text，因此统一迁移为 varchar。
ALTER TABLE `ai_chat_message`
  MODIFY COLUMN `segment_ids` varchar(2000) DEFAULT NULL COMMENT '知识库段落编号（逗号分隔）';

CREATE TABLE IF NOT EXISTS `ai_education_agent_attachment` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '附件编号',
  `user_id` bigint NOT NULL COMMENT '上传用户编号',
  `conversation_id` bigint DEFAULT NULL COMMENT '绑定会话编号',
  `message_id` bigint DEFAULT NULL COMMENT '绑定消息编号',
  `name` varchar(255) NOT NULL COMMENT '原始文件名',
  `mime_type` varchar(100) NOT NULL COMMENT '服务端检测 MIME 类型',
  `size` bigint NOT NULL COMMENT '文件大小（字节）',
  `file_id` bigint DEFAULT NULL COMMENT '底层文件记录编号，用于生命周期清理',
  `url` varchar(1024) NOT NULL COMMENT '受控文件存储地址',
  `kind` varchar(20) NOT NULL COMMENT 'IMAGE/DOCUMENT',
  `extracted_text` longtext DEFAULT NULL COMMENT '文档抽取文本；图片不在数据库保存 Base64',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态：0 可用，1 禁用',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL COMMENT '学校租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_ai_edu_agent_attachment_owner` (`tenant_id`, `user_id`, `id`),
  KEY `idx_ai_edu_agent_attachment_message` (`tenant_id`, `message_id`),
  KEY `idx_ai_edu_agent_attachment_conversation` (`tenant_id`, `conversation_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智慧教育 Agent 安全附件';

SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_education_agent_attachment'
                  AND COLUMN_NAME = 'file_id') = 0,
               'ALTER TABLE `ai_education_agent_attachment` ADD COLUMN `file_id` bigint DEFAULT NULL COMMENT ''底层文件记录编号，用于生命周期清理'' AFTER `size`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
UPDATE `ai_education_agent_attachment` a
JOIN `infra_file` f ON BINARY f.`url` = BINARY a.`url` AND f.`deleted` = b'0'
SET a.`file_id` = f.`id`
WHERE a.`file_id` IS NULL AND a.`deleted` = b'0';

CREATE TABLE IF NOT EXISTS `ai_education_agent_audit` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '审计编号',
  `conversation_id` bigint DEFAULT NULL COMMENT '会话编号',
  `message_id` bigint DEFAULT NULL COMMENT 'Agent 消息编号',
  `user_id` bigint NOT NULL COMMENT '用户编号',
  `model_id` bigint DEFAULT NULL COMMENT '模型编号',
  `model` varchar(100) DEFAULT NULL COMMENT '模型标识',
  `tool_name` varchar(100) NOT NULL COMMENT '工具名称',
  `success` bit(1) NOT NULL COMMENT '是否成功',
  `duration_ms` bigint NOT NULL DEFAULT 0 COMMENT '调用耗时（毫秒）',
  `result_count` int NOT NULL DEFAULT 0 COMMENT '返回结果数量',
  `segment_ids` varchar(2000) DEFAULT NULL COMMENT '命中知识分片编号（逗号分隔）',
  `scope_snapshot` varchar(4000) DEFAULT NULL COMMENT '调用时教育数据权限快照 JSON',
  `error_type` varchar(200) DEFAULT NULL COMMENT '错误类型',
  `error_message` varchar(1000) DEFAULT NULL COMMENT '脱敏后的错误摘要',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL COMMENT '学校租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_ai_edu_agent_audit_conversation` (`tenant_id`, `conversation_id`, `id`),
  KEY `idx_ai_edu_agent_audit_user_time` (`tenant_id`, `user_id`, `create_time`),
  KEY `idx_ai_edu_agent_audit_tool_time` (`tenant_id`, `tool_name`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智慧教育 Agent 工具调用审计';

CREATE TABLE IF NOT EXISTS `ai_education_agent_action` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '操作草案编号',
  `conversation_id` bigint NOT NULL COMMENT '会话编号',
  `message_id` bigint NOT NULL COMMENT '提出草案的 Agent 消息编号',
  `user_id` bigint NOT NULL COMMENT '草案创建用户',
  `action_type` varchar(50) NOT NULL COMMENT '操作类型',
  `action_status` tinyint NOT NULL DEFAULT 0 COMMENT '0待确认 1执行中 2已执行 3已取消',
  `approval_id` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '服务端签发的审批编号',
  `approval_reason` varchar(500) DEFAULT NULL COMMENT '人工审批说明',
  `proposal_fingerprint` char(64) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '同轮写工具请求指纹',
  `expires_at` datetime NOT NULL COMMENT '过期时间',
  `confirm_time` datetime DEFAULT NULL COMMENT '确认执行时间',
  `result_id` bigint DEFAULT NULL COMMENT '执行产生的业务记录编号',
  `scope_snapshot` varchar(4000) DEFAULT NULL COMMENT '生成时数据权限快照',
  `payload` longtext DEFAULT NULL COMMENT '受控业务请求 JSON',
  `preview` longtext DEFAULT NULL COMMENT '脱敏展示预览 JSON',
  `assignment_id` bigint DEFAULT NULL COMMENT '任课关系编号',
  `week_day` tinyint DEFAULT NULL COMMENT '星期',
  `lesson_no` tinyint DEFAULT NULL COMMENT '节次',
  `start_time` time DEFAULT NULL COMMENT '开始时间',
  `end_time` time DEFAULT NULL COMMENT '结束时间',
  `start_week` tinyint DEFAULT NULL COMMENT '开始教学周',
  `end_week` tinyint DEFAULT NULL COMMENT '结束教学周',
  `week_type` tinyint DEFAULT NULL COMMENT '0每周 1单周 2双周',
  `classroom` varchar(100) DEFAULT NULL COMMENT '教室',
  `remark` varchar(500) DEFAULT NULL COMMENT '备注',
  `schedule_status` tinyint DEFAULT NULL COMMENT '课表状态',
  `campus_id` bigint DEFAULT NULL COMMENT '预览校区编号',
  `grade_id` bigint DEFAULT NULL COMMENT '预览年级编号',
  `class_id` bigint DEFAULT NULL COMMENT '预览班级编号',
  `subject_id` bigint DEFAULT NULL COMMENT '预览学科编号',
  `teacher_id` bigint DEFAULT NULL COMMENT '预览教师编号',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL COMMENT '学校租户编号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_edu_action_approval` (`approval_id`),
  UNIQUE KEY `uk_ai_edu_action_proposal` (`tenant_id`, `message_id`, `proposal_fingerprint`),
  KEY `idx_ai_edu_action_conversation` (`tenant_id`, `conversation_id`, `user_id`, `id`),
  KEY `idx_ai_edu_action_pending` (`tenant_id`, `action_status`, `expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智慧教育 Agent 人工确认操作草案';

-- 兼容第八阶段已创建的排课专用草案表，将其扩展为通用写操作草案表。
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_education_agent_action'
                  AND COLUMN_NAME = 'payload') = 0,
               'ALTER TABLE `ai_education_agent_action` ADD COLUMN `payload` longtext DEFAULT NULL COMMENT ''受控业务请求 JSON'' AFTER `scope_snapshot`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_education_agent_action'
                  AND COLUMN_NAME = 'preview') = 0,
               'ALTER TABLE `ai_education_agent_action` ADD COLUMN `preview` longtext DEFAULT NULL COMMENT ''脱敏展示预览 JSON'' AFTER `payload`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
ALTER TABLE `ai_education_agent_action`
  MODIFY `assignment_id` bigint DEFAULT NULL COMMENT '任课关系编号',
  MODIFY `week_day` tinyint DEFAULT NULL COMMENT '星期',
  MODIFY `lesson_no` tinyint DEFAULT NULL COMMENT '节次',
  MODIFY `start_time` time DEFAULT NULL COMMENT '开始时间',
  MODIFY `end_time` time DEFAULT NULL COMMENT '结束时间',
  MODIFY `start_week` tinyint DEFAULT NULL COMMENT '开始教学周',
  MODIFY `end_week` tinyint DEFAULT NULL COMMENT '结束教学周',
  MODIFY `week_type` tinyint DEFAULT NULL COMMENT '0每周 1单周 2双周',
  MODIFY `schedule_status` tinyint DEFAULT NULL COMMENT '课表状态',
  MODIFY `campus_id` bigint DEFAULT NULL COMMENT '预览校区编号',
  MODIFY `grade_id` bigint DEFAULT NULL COMMENT '预览年级编号',
  MODIFY `class_id` bigint DEFAULT NULL COMMENT '预览班级编号',
  MODIFY `subject_id` bigint DEFAULT NULL COMMENT '预览学科编号',
  MODIFY `teacher_id` bigint DEFAULT NULL COMMENT '预览教师编号';

-- 学生、家长门户只获得智慧教育入口与 Agent 页面；具体工具仍由服务端账号绑定和对象权限白名单控制。
INSERT INTO system_role_menu (role_id, menu_id, creator, updater, deleted, tenant_id)
SELECT role.id, menu.id, '1', '1', b'0', role.tenant_id
FROM system_role role JOIN system_menu menu ON menu.id IN (30000, 31323) AND menu.deleted=b'0'
WHERE role.code IN ('edu_test_student', 'edu_test_parent') AND role.deleted=b'0'
  AND NOT EXISTS (SELECT 1 FROM system_role_menu relation
                  WHERE relation.role_id=role.id AND relation.menu_id=menu.id AND relation.deleted=b'0');

-- 智慧教育 Agent 第九阶段：回答质量反馈。只保存评价，不重复保存问答正文。
CREATE TABLE IF NOT EXISTS `ai_education_agent_feedback` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '反馈编号',
  `conversation_id` bigint NOT NULL COMMENT '会话编号',
  `message_id` bigint NOT NULL COMMENT 'Agent 回答消息编号',
  `user_id` bigint NOT NULL COMMENT '评价用户编号',
  `rating` tinyint NOT NULL COMMENT '1有帮助，-1需要改进',
  `reason` varchar(500) DEFAULT NULL COMMENT '评价说明',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL COMMENT '学校租户编号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_edu_feedback_message_user` (`tenant_id`, `message_id`, `user_id`, `deleted`),
  KEY `idx_ai_edu_feedback_conversation` (`tenant_id`, `conversation_id`, `id`),
  KEY `idx_ai_edu_feedback_rating_time` (`tenant_id`, `rating`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智慧教育 Agent 回答质量反馈';

-- 菜单编号不能写死：不同基础 SQL 版本的菜单编号区间不同，写死后 INSERT IGNORE 可能静默命中无关菜单。
SET @education_parent_id := COALESCE(
  (SELECT `id` FROM `system_menu`
   WHERE `deleted` = b'0' AND `type` = 1 AND `name` IN ('智慧教育管理', '智慧教育')
   ORDER BY FIELD(`name`, '智慧教育管理', '智慧教育'), `id` DESC LIMIT 1),
  0
);
SET @education_agent_menu_id := COALESCE(
  (SELECT `id` FROM `system_menu`
   WHERE `deleted` = b'0' AND `component` = 'education/agent/index' LIMIT 1),
  (SELECT COALESCE(MAX(`id`), 0) + 1 FROM `system_menu`)
);

INSERT INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT @education_agent_menu_id,'智慧教育 Agent','edu:agent:use',2,99,@education_parent_id,'agent','ep:magic-stick',
       'education/agent/index','EducationAgent',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu`
                  WHERE `component` = 'education/agent/index' AND `deleted` = b'0');

-- 已存在的 Agent 菜单也必须补齐入口权限；Controller 使用同一权限阻止绕过菜单直接调用接口。
UPDATE `system_menu`
SET `permission` = 'edu:agent:use', `update_time` = NOW()
WHERE `id` = @education_agent_menu_id AND `deleted` = b'0'
  AND (`permission` IS NULL OR `permission` = '');

-- Agent 面向所有已登录学校角色开放；实际数据范围仍由教育数据权限和任课关系决定。
INSERT INTO `system_role_menu`
(`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT r.id, @education_agent_menu_id, '0', NOW(), '0', NOW(), b'0', r.tenant_id
FROM `system_role` r
WHERE r.deleted = b'0'
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm
                  WHERE rm.role_id = r.id AND rm.menu_id = @education_agent_menu_id AND rm.deleted = b'0');

-- 排课草案确认是独立的高风险权限：默认仅学校管理员拥有，普通教师需在角色管理中显式授权。
SET @education_schedule_confirm_menu_id := COALESCE(
  (SELECT `id` FROM `system_menu`
   WHERE `deleted` = b'0' AND `permission` = 'edu:schedule:timetable:create'
     AND `name` = '确认 Agent 排课草案' LIMIT 1),
  (SELECT COALESCE(MAX(`id`), 0) + 1 FROM `system_menu`)
);
INSERT INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT @education_schedule_confirm_menu_id,'确认 Agent 排课草案','edu:schedule:timetable:create',3,1,
       @education_agent_menu_id,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu`
                  WHERE `permission` = 'edu:schedule:timetable:create'
                    AND `name` = '确认 Agent 排课草案' AND `deleted` = b'0');

INSERT INTO `system_role_menu`
(`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT r.id, @education_schedule_confirm_menu_id, '0', NOW(), '0', NOW(), b'0', r.tenant_id
FROM `system_role` r
WHERE r.code IN ('super_admin', 'tenant_admin') AND r.deleted = b'0'
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm
                  WHERE rm.role_id = r.id AND rm.menu_id = @education_schedule_confirm_menu_id
                    AND rm.deleted = b'0');

-- 智慧教育 Agent 第二阶段：学校知识库（MySQL 保存业务元数据，Qdrant 保存向量）。
CREATE TABLE IF NOT EXISTS `ai_knowledge` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `name` varchar(100) NOT NULL COMMENT '知识库名称',
  `description` varchar(500) DEFAULT NULL COMMENT '知识库描述',
  `embedding_model_id` bigint NOT NULL COMMENT '向量模型编号',
  `embedding_model` varchar(100) NOT NULL COMMENT '向量模型标识',
  `top_k` int NOT NULL DEFAULT 5 COMMENT '召回数量',
  `similarity_threshold` double NOT NULL DEFAULT 0.5 COMMENT '相似度阈值',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL COMMENT '学校租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_ai_knowledge_status` (`tenant_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 知识库';

CREATE TABLE IF NOT EXISTS `ai_knowledge_document` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `knowledge_id` bigint NOT NULL COMMENT '知识库编号',
  `name` varchar(255) NOT NULL COMMENT '文档名称',
  `url` varchar(2048) DEFAULT NULL COMMENT '文档 URL',
  `content` longtext COMMENT '文档内容',
  `content_length` int NOT NULL DEFAULT 0 COMMENT '内容长度',
  `tokens` int NOT NULL DEFAULT 0 COMMENT 'Token 数',
  `segment_max_tokens` int NOT NULL DEFAULT 800 COMMENT '分片最大 Token 数',
  `retrieval_count` int NOT NULL DEFAULT 0 COMMENT '召回次数',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态',
  `scope_type` tinyint NOT NULL DEFAULT 1 COMMENT '可见范围：1 全校，2 指定范围',
  `campus_ids` varchar(2000) DEFAULT NULL COMMENT '可见校区编号，逗号分隔',
  `grade_ids` varchar(2000) DEFAULT NULL COMMENT '可见年级编号，逗号分隔',
  `class_ids` varchar(2000) DEFAULT NULL COMMENT '可见班级编号，逗号分隔',
  `subject_ids` varchar(2000) DEFAULT NULL COMMENT '适用学科编号，逗号分隔',
  `curriculum_grade_ids` varchar(2000) DEFAULT NULL COMMENT '教材适用年级编号，逗号分隔',
  `semester` tinyint DEFAULT NULL COMMENT '适用学期：1上学期 2下学期',
  `material_type` varchar(32) DEFAULT NULL COMMENT '资料类型',
  `textbook_version` varchar(100) DEFAULT NULL COMMENT '教材版本',
  `volume` varchar(100) DEFAULT NULL COMMENT '册别',
  `unit_name` varchar(255) DEFAULT NULL COMMENT '单元名称',
  `lesson_name` varchar(255) DEFAULT NULL COMMENT '课文或课时名称',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL COMMENT '学校租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_ai_knowledge_document_knowledge` (`tenant_id`, `knowledge_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 知识库文档';

-- 兼容第一阶段已经创建的知识库文档表（MySQL 8.0 不支持 ADD COLUMN IF NOT EXISTS）。
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_knowledge_document'
                  AND COLUMN_NAME = 'scope_type') = 0,
               'ALTER TABLE `ai_knowledge_document` ADD COLUMN `scope_type` tinyint NOT NULL DEFAULT 1 COMMENT ''可见范围：1 全校，2 指定范围'' AFTER `status`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_knowledge_document'
                  AND COLUMN_NAME = 'campus_ids') = 0,
               'ALTER TABLE `ai_knowledge_document` ADD COLUMN `campus_ids` varchar(2000) DEFAULT NULL COMMENT ''可见校区编号，逗号分隔'' AFTER `scope_type`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_knowledge_document'
                  AND COLUMN_NAME = 'grade_ids') = 0,
               'ALTER TABLE `ai_knowledge_document` ADD COLUMN `grade_ids` varchar(2000) DEFAULT NULL COMMENT ''可见年级编号，逗号分隔'' AFTER `campus_ids`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_knowledge_document'
                  AND COLUMN_NAME = 'class_ids') = 0,
               'ALTER TABLE `ai_knowledge_document` ADD COLUMN `class_ids` varchar(2000) DEFAULT NULL COMMENT ''可见班级编号，逗号分隔'' AFTER `grade_ids`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_knowledge_document'
                  AND COLUMN_NAME = 'subject_ids') = 0,
               'ALTER TABLE `ai_knowledge_document` ADD COLUMN `subject_ids` varchar(2000) DEFAULT NULL COMMENT ''适用学科编号，逗号分隔'' AFTER `class_ids`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_knowledge_document'
                  AND COLUMN_NAME = 'curriculum_grade_ids') = 0,
               'ALTER TABLE `ai_knowledge_document` ADD COLUMN `curriculum_grade_ids` varchar(2000) DEFAULT NULL COMMENT ''教材适用年级编号，逗号分隔'' AFTER `subject_ids`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_knowledge_document'
                  AND COLUMN_NAME = 'semester') = 0,
               'ALTER TABLE `ai_knowledge_document` ADD COLUMN `semester` tinyint DEFAULT NULL COMMENT ''适用学期：1上学期 2下学期'' AFTER `curriculum_grade_ids`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_knowledge_document'
                  AND COLUMN_NAME = 'material_type') = 0,
               'ALTER TABLE `ai_knowledge_document` ADD COLUMN `material_type` varchar(32) DEFAULT NULL COMMENT ''资料类型'' AFTER `semester`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_knowledge_document'
                  AND COLUMN_NAME = 'textbook_version') = 0,
               'ALTER TABLE `ai_knowledge_document` ADD COLUMN `textbook_version` varchar(100) DEFAULT NULL COMMENT ''教材版本'' AFTER `material_type`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_knowledge_document'
                  AND COLUMN_NAME = 'volume') = 0,
               'ALTER TABLE `ai_knowledge_document` ADD COLUMN `volume` varchar(100) DEFAULT NULL COMMENT ''册别'' AFTER `textbook_version`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_knowledge_document'
                  AND COLUMN_NAME = 'unit_name') = 0,
               'ALTER TABLE `ai_knowledge_document` ADD COLUMN `unit_name` varchar(255) DEFAULT NULL COMMENT ''单元名称'' AFTER `volume`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_knowledge_document'
                  AND COLUMN_NAME = 'lesson_name') = 0,
               'ALTER TABLE `ai_knowledge_document` ADD COLUMN `lesson_name` varchar(255) DEFAULT NULL COMMENT ''课文或课时名称'' AFTER `unit_name`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
ALTER TABLE `ai_knowledge_document`
  MODIFY COLUMN `campus_ids` varchar(2000) DEFAULT NULL COMMENT '可见校区编号，逗号分隔',
  MODIFY COLUMN `grade_ids` varchar(2000) DEFAULT NULL COMMENT '可见年级编号，逗号分隔',
  MODIFY COLUMN `class_ids` varchar(2000) DEFAULT NULL COMMENT '可见班级编号，逗号分隔';

CREATE TABLE IF NOT EXISTS `ai_knowledge_segment` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `knowledge_id` bigint NOT NULL COMMENT '知识库编号',
  `document_id` bigint NOT NULL COMMENT '文档编号',
  `content` longtext NOT NULL COMMENT '切片内容',
  `content_length` int NOT NULL DEFAULT 0 COMMENT '内容长度',
  `vector_id` varchar(100) DEFAULT NULL COMMENT 'Qdrant 向量编号',
  `tokens` int NOT NULL DEFAULT 0 COMMENT 'Token 数',
  `retrieval_count` int NOT NULL DEFAULT 0 COMMENT '召回次数',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL COMMENT '学校租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_ai_knowledge_segment_knowledge` (`tenant_id`, `knowledge_id`, `status`),
  KEY `idx_ai_knowledge_segment_document` (`tenant_id`, `document_id`),
  KEY `idx_ai_knowledge_segment_vector` (`vector_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 知识库分片';

-- Ollama 是本机服务，不需要真实密钥；用 local 作为非空占位符。
INSERT INTO `ai_api_key`
(`name`,`api_key`,`platform`,`url`,`status`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT 'Ollama 本地服务','local','Ollama','http://127.0.0.1:11434',0,'0',NOW(),'0',NOW(),b'0',t.id
FROM `system_tenant` t
WHERE t.deleted = b'0'
  AND NOT EXISTS (SELECT 1 FROM `ai_api_key` k
                  WHERE k.tenant_id = t.id AND k.platform = 'Ollama'
                    AND k.url = 'http://127.0.0.1:11434' AND k.deleted = b'0');

INSERT INTO `ai_model`
(`key_id`,`name`,`model`,`platform`,`type`,`sort`,`status`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT k.id,'BGE-M3 本地向量模型','bge-m3','Ollama',5,0,0,'0',NOW(),'0',NOW(),b'0',k.tenant_id
FROM `ai_api_key` k
WHERE k.platform = 'Ollama' AND k.url = 'http://127.0.0.1:11434' AND k.deleted = b'0'
  AND NOT EXISTS (SELECT 1 FROM `ai_model` m
                  WHERE m.tenant_id = k.tenant_id AND m.type = 5
                    AND m.platform = 'Ollama' AND m.model = 'bge-m3' AND m.deleted = b'0');

-- 本地聊天模型作为 Agentic RAG 的默认模型，外部供应商模型仍可在界面中显式选择。
INSERT INTO `ai_model`
(`key_id`,`name`,`model`,`platform`,`type`,`sort`,`status`,`temperature`,`max_tokens`,`max_contexts`,
 `creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT k.id,'Qwen3.5 4B 本地模型','qwen3.5:4b','Ollama',1,-100,0,0.2,1024,20,
       '0',NOW(),'0',NOW(),b'0',k.tenant_id
FROM `ai_api_key` k
WHERE k.platform = 'Ollama' AND k.url = 'http://127.0.0.1:11434' AND k.deleted = b'0'
  AND NOT EXISTS (SELECT 1 FROM `ai_model` m
                  WHERE m.tenant_id = k.tenant_id AND m.type = 1
                    AND m.platform = 'Ollama' AND m.model = 'qwen3.5:4b' AND m.deleted = b'0');
