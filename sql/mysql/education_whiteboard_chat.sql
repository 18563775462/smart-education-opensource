-- =====================================================================
-- 白板课堂聊天（IM）
--
-- 设计说明：
-- 1. 课堂聊天与 IM 群聊分开存储。IM 群是长期实体，课堂有明确生命周期
--    （开播 → 下课），课后聊天应随课堂一起归档，而不是留下一个"活着的群"。
-- 2. 消息通过 WebSocket 实时广播（type=edu-whiteboard-chat），
--    与白板笔迹事件（type=edu-whiteboard-event）共用 /infra/ws 连接。
-- 3. 权限完全复用课堂参与者表 edu_whiteboard_participant，不引入第二套鉴权。
--
-- 执行：mysql -u root -p < sql/mysql/education_whiteboard_chat.sql
-- =====================================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `edu_whiteboard_chat` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '消息编号',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号（学校）',
  `school_id` bigint NOT NULL COMMENT '学校编号',
  `session_id` bigint NOT NULL COMMENT '课堂会话编号',
  `whiteboard_id` bigint NOT NULL COMMENT '白板编号',
  `sender_user_id` bigint NOT NULL COMMENT '发送人账号编号',
  `sender_student_id` bigint DEFAULT NULL COMMENT '发送人学生编号；教师发言为 NULL',
  `sender_name` varchar(64) NOT NULL DEFAULT '' COMMENT '发送人展示名快照',
  `sender_role` varchar(16) NOT NULL COMMENT 'TEACHER/STUDENT',
  `content_type` varchar(16) NOT NULL DEFAULT 'TEXT' COMMENT 'TEXT/IMAGE/SYSTEM',
  `content` varchar(2000) NOT NULL COMMENT '消息文本内容',
  `quote_id` bigint DEFAULT NULL COMMENT '引用的消息编号',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '状态：0正常，1已撤回，2已删除',
  `send_time` datetime NOT NULL COMMENT '发送时间',
  `client_message_id` varchar(64) DEFAULT NULL COMMENT '客户端消息编号，用于幂等去重',
  `creator` varchar(64) DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_whiteboard_chat_client` (`tenant_id`,`session_id`,`sender_user_id`,`client_message_id`,`deleted`),
  KEY `idx_whiteboard_chat_session` (`tenant_id`,`session_id`,`send_time`,`id`),
  KEY `idx_whiteboard_chat_sender` (`tenant_id`,`session_id`,`sender_user_id`,`send_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板课堂聊天消息';

CREATE TABLE IF NOT EXISTS `edu_whiteboard_chat_setting` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '设置编号',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号（学校）',
  `school_id` bigint NOT NULL COMMENT '学校编号',
  `session_id` bigint NOT NULL COMMENT '课堂会话编号',
  `student_can_chat` bit(1) NOT NULL DEFAULT b'1' COMMENT '学生是否可发言',
  `muted_user_ids` text COMMENT '被禁言的账号编号列表，逗号分隔',
  `creator` varchar(64) DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_whiteboard_chat_setting_session` (`tenant_id`,`session_id`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板课堂聊天设置';
