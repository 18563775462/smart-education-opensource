-- 智慧教育统一数据权限升级：学科管理员范围 + 公共题库独立维护权。
-- 可重复执行。

DROP PROCEDURE IF EXISTS `edu_add_column_if_missing`;
DELIMITER $$
CREATE PROCEDURE `edu_add_column_if_missing`(
    IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition VARCHAR(512))
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND COLUMN_NAME = p_column
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
        PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
    END IF;
END$$
DELIMITER ;

CALL `edu_add_column_if_missing`('edu_role_data_scope', 'subject_id', 'bigint DEFAULT NULL COMMENT ''指定学科'' AFTER `class_id`');
DROP PROCEDURE IF EXISTS `edu_add_column_if_missing`;

SET @subject_scope_index_exists = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_role_data_scope'
      AND INDEX_NAME = 'idx_edu_role_scope_subject'
);
SET @subject_scope_index_sql = IF(@subject_scope_index_exists = 0,
    'ALTER TABLE `edu_role_data_scope` ADD INDEX `idx_edu_role_scope_subject` (`tenant_id`, `subject_id`)',
    'SELECT 1');
PREPARE stmt FROM @subject_scope_index_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

INSERT INTO `system_menu` (`id`, `name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`,
                           `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`)
SELECT 31333, '公共题库维护', 'edu:analysis:question-bank:public-maintain', 3, 90, 30402,
       '', '#', NULL, NULL, 0, b'1', b'1', b'1'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu`
                  WHERE `permission` = 'edu:analysis:question-bank:public-maintain' AND `deleted` = b'0');

-- 默认仅学校管理员拥有公共题库维护权；其他角色由学校管理员按需授权。
INSERT INTO `system_role_menu` (`role_id`, `menu_id`, `creator`, `tenant_id`)
SELECT r.id, m.id, '1', r.tenant_id
FROM `system_role` r
JOIN `system_menu` m ON m.permission = 'edu:analysis:question-bank:public-maintain' AND m.deleted = b'0'
WHERE r.code IN ('edu_school_admin', 'tenant_admin') AND r.deleted = b'0'
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm
                  WHERE rm.role_id = r.id AND rm.menu_id = m.id AND rm.deleted = b'0');

-- 防御性清理：若未来创建学生/家长后台角色，不允许继承题库管理菜单及按钮。
UPDATE `system_role_menu` rm
JOIN `system_role` r ON r.id = rm.role_id
JOIN `system_menu` m ON m.id = rm.menu_id
SET rm.deleted = b'1', rm.update_time = CURRENT_TIMESTAMP
WHERE r.code IN ('edu_student', 'edu_parent', 'edu_guardian')
  AND (m.id = 30402 OR m.parent_id = 30402) AND rm.deleted = b'0';
