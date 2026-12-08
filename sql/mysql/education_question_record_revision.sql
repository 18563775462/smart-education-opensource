-- 增量、可重入迁移。历史成绩初始化为版本 0，不修改分数/作答/排名。
SET @scan_revision_exists = (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='edu_exam_question_record' AND column_name='record_revision');
SET @scan_revision_sql = IF(@scan_revision_exists=0,
  'ALTER TABLE edu_exam_question_record ADD COLUMN record_revision BIGINT NOT NULL DEFAULT 0 COMMENT ''逐题成绩并发版本''',
  'SELECT 1');
PREPARE scan_revision_stmt FROM @scan_revision_sql;
EXECUTE scan_revision_stmt;
DEALLOCATE PREPARE scan_revision_stmt;
