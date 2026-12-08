-- 补齐考试主档的考试编号与组织部门字段。
-- 前端考试管理表单和列表已使用这两个字段，但当前库结构缺少对应列。

SET @edu_exam_code_column = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_exam' AND COLUMN_NAME = 'code') = 0,
  'ALTER TABLE `edu_exam` ADD COLUMN `code` varchar(50) DEFAULT NULL COMMENT ''考试编号'' AFTER `semester_id`',
  'SELECT 1');
PREPARE edu_exam_code_stmt FROM @edu_exam_code_column;
EXECUTE edu_exam_code_stmt;
DEALLOCATE PREPARE edu_exam_code_stmt;

SET @edu_exam_organizer_column = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_exam' AND COLUMN_NAME = 'organizer') = 0,
  'ALTER TABLE `edu_exam` ADD COLUMN `organizer` varchar(100) DEFAULT NULL COMMENT ''组织部门'' AFTER `end_date`',
  'SELECT 1');
PREPARE edu_exam_organizer_stmt FROM @edu_exam_organizer_column;
EXECUTE edu_exam_organizer_stmt;
DEALLOCATE PREPARE edu_exam_organizer_stmt;

-- 历史数据补齐可读编号，避免列表长期空白。
UPDATE `edu_exam`
SET `code` = CONCAT('EXAM-', `id`)
WHERE (`code` IS NULL OR `code` = '') AND `deleted` = b'0';
