-- Agent V2 会话上下文字段（增量迁移，不删除历史消息）
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_chat_conversation'
                  AND COLUMN_NAME = 'context_summary') = 0,
               'ALTER TABLE `ai_chat_conversation` ADD COLUMN `context_summary` text NULL
                    COMMENT ''Agent V2 长期会话摘要'' AFTER `max_contexts`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_chat_conversation'
                  AND COLUMN_NAME = 'context_summary_tokens') = 0,
               'ALTER TABLE `ai_chat_conversation` ADD COLUMN `context_summary_tokens` int NULL
                    COMMENT ''摘要估算 Token 数'' AFTER `context_summary`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_chat_conversation'
                  AND COLUMN_NAME = 'context_summary_updated_at') = 0,
               'ALTER TABLE `ai_chat_conversation` ADD COLUMN `context_summary_updated_at` datetime NULL
                    COMMENT ''摘要更新时间'' AFTER `context_summary_tokens`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_chat_message'
                  AND COLUMN_NAME = 'question_context') = 0,
               'ALTER TABLE `ai_chat_message` ADD COLUMN `question_context` longtext NULL
                    COMMENT ''Agent V2 题目与录题续接上下文'' AFTER `content`',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
