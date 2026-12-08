-- 试卷出卷蓝图：保存最近一次自动组卷条件，便于重新打开或再次生成。可重复执行。
DROP PROCEDURE IF EXISTS `edu_paper_blueprint_add_column`;
DELIMITER $$
CREATE PROCEDURE `edu_paper_blueprint_add_column`(IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition VARCHAR(512))
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
                 AND TABLE_NAME = p_table AND COLUMN_NAME = p_column) THEN
    SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;
CALL `edu_paper_blueprint_add_column`('edu_exam_paper', 'blueprint_json',
  'longtext NULL COMMENT ''最近一次出卷蓝图JSON'' AFTER `remark`');
DROP PROCEDURE IF EXISTS `edu_paper_blueprint_add_column`;
