-- 作业 PC 管理与效率增强：作业满分、定时发布、菜单与权限。可重复执行。
SET NAMES utf8mb4;
DROP PROCEDURE IF EXISTS `edu_homework_pc_add_column`;
DELIMITER $$
CREATE PROCEDURE `edu_homework_pc_add_column`(IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition VARCHAR(512))
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
                 AND TABLE_NAME = p_table AND COLUMN_NAME = p_column) THEN
    SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;
CALL `edu_homework_pc_add_column`('edu_homework', 'full_score',
  'decimal(8,2) NOT NULL DEFAULT 100 COMMENT ''作业满分'' AFTER `allow_late`');
CALL `edu_homework_pc_add_column`('edu_homework', 'scheduled_publish_time',
  'datetime NULL COMMENT ''定时发布时间，为空表示立即发布'' AFTER `publish_time`');
DROP PROCEDURE IF EXISTS `edu_homework_pc_add_column`;

DROP PROCEDURE IF EXISTS `edu_homework_pc_add_index`;
DELIMITER $$
CREATE PROCEDURE `edu_homework_pc_add_index`(IN p_table VARCHAR(64), IN p_index VARCHAR(64), IN p_columns VARCHAR(255))
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE()
                 AND TABLE_NAME = p_table AND INDEX_NAME = p_index) THEN
    SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD INDEX `', p_index, '` (', p_columns, ')');
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;
CALL `edu_homework_pc_add_index`('edu_homework', 'idx_edu_homework_schedule',
  '`tenant_id`,`status`,`scheduled_publish_time`');
DROP PROCEDURE IF EXISTS `edu_homework_pc_add_index`;

-- 菜单：挂在智慧教育下的“教学教务”分组，若分组不存在则创建。
SET @education_root_id := COALESCE(
  (SELECT `id` FROM `system_menu`
   WHERE `deleted` = b'0' AND `type` = 1 AND `name` IN ('智慧教育管理', '智慧教育')
   ORDER BY FIELD(`name`, '智慧教育管理', '智慧教育'), `id` DESC LIMIT 1),
  (SELECT COALESCE(MAX(`id`), 0) + 1 FROM `system_menu`)
);
-- 兜底创建智慧教育根目录，避免教学教务挂到不存在的父节点。
INSERT INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT @education_root_id,'智慧教育','',1,0,0,'/edu','lucide:graduation-cap',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = @education_root_id AND `deleted` = b'0');
SET @teaching_group_id := COALESCE(
  (SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 1 AND `name` = '教学教务'
   ORDER BY `id` DESC LIMIT 1),
  (SELECT COALESCE(MAX(`id`), 0) + 1 FROM `system_menu`)
);
INSERT INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT @teaching_group_id,'教学教务','',1,30,@education_root_id,'teaching','lucide:book-open',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = @teaching_group_id AND `deleted` = b'0');
UPDATE `system_menu` SET `parent_id`=@education_root_id,`path`='teaching',`status`=0,`visible`=b'1',`deleted`=b'0',`update_time`=NOW()
WHERE `id`=@teaching_group_id;

SET @homework_menu_id := COALESCE(
  (SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `component` = 'education/homework/index' LIMIT 1),
  (SELECT COALESCE(MAX(`id`), 0) + 1 FROM `system_menu`)
);
INSERT INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT @homework_menu_id,'作业管理','edu:homework:query',2,1,@teaching_group_id,'homework','lucide:clipboard-list','education/homework/index','EducationHomework',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = @homework_menu_id AND `deleted` = b'0');
UPDATE `system_menu` SET `name`='作业管理',`permission`='edu:homework:query',
  `parent_id`=@teaching_group_id,`path`='homework',`component`='education/homework/index',
  `component_name`='EducationHomework',`status`=0,`visible`=b'1',`deleted`=b'0',`update_time`=NOW()
WHERE `id`=@homework_menu_id;

DROP TEMPORARY TABLE IF EXISTS `tmp_homework_permissions`;
CREATE TEMPORARY TABLE `tmp_homework_permissions` (`name` varchar(32), `permission` varchar(64), `sort` int);
INSERT INTO `tmp_homework_permissions` VALUES
('作业查询','edu:homework:query',1),('作业创建','edu:homework:create',2),
('作业修改','edu:homework:update',3),('作业删除','edu:homework:delete',4),
('作业发布','edu:homework:publish',5),('作业批改','edu:homework:grade',6);
SET @homework_permission_base_id := (SELECT COALESCE(MAX(`id`), 0) FROM `system_menu`);
INSERT INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT @homework_permission_base_id + ROW_NUMBER() OVER (ORDER BY p.`sort`),p.`name`,p.`permission`,3,p.`sort`,
       @homework_menu_id,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
FROM `tmp_homework_permissions` p
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` m
                  WHERE m.`permission`=p.`permission` AND m.`parent_id`=@homework_menu_id AND m.`deleted`=b'0');

-- 具备题库查询权限的教职工角色获得作业菜单、按钮及父级目录；学生、家长没有题库权限，天然排除。
INSERT INTO `system_role_menu`
(`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT role.id, menu.id, '0', NOW(), '0', NOW(), b'0', role.tenant_id
FROM `system_role` role
JOIN `system_menu` menu ON (menu.id=@homework_menu_id OR menu.parent_id=@homework_menu_id
    OR menu.id=@teaching_group_id OR menu.id=@education_root_id) AND menu.deleted=b'0'
WHERE role.deleted=b'0'
  AND EXISTS (SELECT 1 FROM `system_role_menu` grant_rm
              JOIN `system_menu` grant_menu ON grant_menu.id=grant_rm.menu_id AND grant_menu.deleted=b'0'
              WHERE grant_rm.role_id=role.id AND grant_rm.deleted=b'0'
                AND grant_menu.permission='edu:analysis:question-bank:query')
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm
                  WHERE rm.role_id=role.id AND rm.menu_id=menu.id AND rm.deleted=b'0');
