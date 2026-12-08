-- 试卷打印与导出设置：分页、装订线、得分栏等，仅影响排版，不参与判卷。可重复执行。
DROP PROCEDURE IF EXISTS `edu_paper_print_options_add_column`;
DELIMITER $$
CREATE PROCEDURE `edu_paper_print_options_add_column`(IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition VARCHAR(512))
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
                 AND TABLE_NAME = p_table AND COLUMN_NAME = p_column) THEN
    SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;
CALL `edu_paper_print_options_add_column`('edu_exam_paper', 'print_options_json',
  'longtext NULL COMMENT ''试卷打印与导出设置JSON'' AFTER `blueprint_json`');
DROP PROCEDURE IF EXISTS `edu_paper_print_options_add_column`;
