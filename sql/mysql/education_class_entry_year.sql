-- 班级跟班制：记录班级入学年份，用于学年切换时自动升年级
-- 可重复执行；旧数据按当前年级的入学年份回填。

SET NAMES utf8mb4;

SET @entry_year_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_class' AND COLUMN_NAME = 'entry_year'
);
SET @ddl = IF(@entry_year_exists = 0,
    'ALTER TABLE `edu_class` ADD COLUMN `entry_year` int NOT NULL DEFAULT 0 AFTER `class_no`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

UPDATE `edu_class` c
JOIN `edu_grade` g ON g.`id` = c.`grade_id`
SET c.`entry_year` = g.`entry_year`
WHERE c.`deleted` = b'0' AND c.`entry_year` = 0 AND g.`deleted` = b'0';
