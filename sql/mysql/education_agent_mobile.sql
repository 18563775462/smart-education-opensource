-- 为已部署的 Agent 会话补充学生归属。保留旧会话的空归属，不推断历史孩子。
SET @column_exists := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'ai_chat_conversation'
    AND column_name = 'education_student_id'
);
SET @sql := IF(@column_exists = 0,
  'ALTER TABLE ai_chat_conversation ADD COLUMN education_student_id bigint DEFAULT NULL COMMENT ''Agent 会话关联学生'' AFTER user_id',
  'SELECT 1');
PREPARE agent_mobile_stmt FROM @sql;
EXECUTE agent_mobile_stmt;
DEALLOCATE PREPARE agent_mobile_stmt;

SET @index_exists := (
  SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema = DATABASE() AND table_name = 'ai_chat_conversation'
    AND index_name = 'idx_ai_chat_conversation_student'
);
SET @sql := IF(@index_exists = 0,
  'ALTER TABLE ai_chat_conversation ADD KEY idx_ai_chat_conversation_student (tenant_id, user_id, education_student_id, id)',
  'SELECT 1');
PREPARE agent_mobile_stmt FROM @sql;
EXECUTE agent_mobile_stmt;
DEALLOCATE PREPARE agent_mobile_stmt;
