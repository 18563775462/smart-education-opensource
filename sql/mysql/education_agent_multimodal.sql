-- 智慧教育 Agent 文件处理、图片识别与多模态能力（MySQL 8+）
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

-- 本地白板 OCR 推荐模型。仅在租户已经配置 Ollama API Key 时登记；sort=20 不改变普通聊天默认模型，
-- Java V2 模型代理在 visionRequired=true 时会优先选择名称中带 -vl 的本地视觉模型。
-- 早期开发环境曾登记 thinking 标签；先将本迁移创建的记录升级为更适合低延迟 OCR 的 instruct 标签。
UPDATE `ai_model`
SET `name` = 'Qwen3-VL 4B Instruct 白板视觉模型',
    `model` = 'qwen3-vl:4b-instruct',
    `update_time` = NOW()
WHERE `name` = 'Qwen3-VL 4B 白板视觉模型'
  AND `model` = 'qwen3-vl:4b'
  AND `platform` = 'Ollama'
  AND `deleted` = b'0';

INSERT INTO `ai_model`
(`key_id`, `name`, `model`, `platform`, `type`, `sort`, `status`, `temperature`, `max_tokens`,
 `max_contexts`, `creator`, `create_time`, `updater`, `update_time`, `deleted`, `tenant_id`)
SELECT MIN(k.`id`), 'Qwen3-VL 4B Instruct 白板视觉模型', 'qwen3-vl:4b-instruct', 'Ollama', 1, 20, 0, 0.1, 2048,
       8, '1', NOW(), '1', NOW(), b'0', k.`tenant_id`
FROM `ai_api_key` k
WHERE k.`platform` = 'Ollama' AND k.`status` = 0 AND k.`deleted` = b'0'
  AND NOT EXISTS (
    SELECT 1 FROM `ai_model` m
    WHERE m.`tenant_id` = k.`tenant_id` AND m.`platform` = 'Ollama'
      AND m.`model` = 'qwen3-vl:4b-instruct' AND m.`deleted` = b'0'
  )
GROUP BY k.`tenant_id`;
