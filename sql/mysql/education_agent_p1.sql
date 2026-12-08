-- Agent V2 P1 增量迁移：SSE 请求幂等编号。
-- 可重复执行；不删除历史消息。
SET @column_exists := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'ai_chat_message'
    AND column_name = 'client_request_id'
);
SET @sql := IF(@column_exists = 0,
  'ALTER TABLE ai_chat_message ADD COLUMN client_request_id varchar(80) DEFAULT NULL COMMENT ''Agent V2 客户端幂等请求编号'' AFTER attachment_urls',
  'SELECT 1');
PREPARE agent_p1_stmt FROM @sql;
EXECUTE agent_p1_stmt;
DEALLOCATE PREPARE agent_p1_stmt;

SET @index_exists := (
  SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema = DATABASE() AND table_name = 'ai_chat_message'
    AND index_name = 'uk_ai_chat_message_request'
);
SET @sql := IF(@index_exists = 0,
  'ALTER TABLE ai_chat_message ADD UNIQUE KEY uk_ai_chat_message_request (tenant_id, user_id, client_request_id)',
  'SELECT 1');
PREPARE agent_p1_stmt FROM @sql;
EXECUTE agent_p1_stmt;
DEALLOCATE PREPARE agent_p1_stmt;
