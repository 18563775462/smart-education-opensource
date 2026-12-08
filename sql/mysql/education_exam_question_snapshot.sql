-- 增量、可重入：不重写任何旧试题/分数，不用当前题库反填冒充历史快照。
SET @snapshot_json_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='edu_exam_paper_question' AND column_name='question_snapshot_json');
SET @snapshot_json_sql=IF(@snapshot_json_exists=0,'ALTER TABLE edu_exam_paper_question ADD COLUMN question_snapshot_json LONGTEXT NULL COMMENT ''组卷时不可变题目与知识点快照''','SELECT 1');
PREPARE snapshot_stmt FROM @snapshot_json_sql; EXECUTE snapshot_stmt; DEALLOCATE PREPARE snapshot_stmt;
SET @snapshot_version_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='edu_exam_paper_question' AND column_name='snapshot_version');
SET @snapshot_version_sql=IF(@snapshot_version_exists=0,'ALTER TABLE edu_exam_paper_question ADD COLUMN snapshot_version INT NULL COMMENT ''快照格式版本；NULL为历史未留存''','SELECT 1');
PREPARE snapshot_stmt FROM @snapshot_version_sql; EXECUTE snapshot_stmt; DEALLOCATE PREPARE snapshot_stmt;
SET @snapshot_hash_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='edu_exam_paper_question' AND column_name='snapshot_hash');
SET @snapshot_hash_sql=IF(@snapshot_hash_exists=0,'ALTER TABLE edu_exam_paper_question ADD COLUMN snapshot_hash VARCHAR(64) NULL COMMENT ''快照SHA-256校验''','SELECT 1');
PREPARE snapshot_stmt FROM @snapshot_hash_sql; EXECUTE snapshot_stmt; DEALLOCATE PREPARE snapshot_stmt;
SET @snapshot_time_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='edu_exam_paper_question' AND column_name='snapshot_captured_at');
SET @snapshot_time_sql=IF(@snapshot_time_exists=0,'ALTER TABLE edu_exam_paper_question ADD COLUMN snapshot_captured_at DATETIME NULL COMMENT ''实际组卷捕获时间''','SELECT 1');
PREPARE snapshot_stmt FROM @snapshot_time_sql; EXECUTE snapshot_stmt; DEALLOCATE PREPARE snapshot_stmt;
