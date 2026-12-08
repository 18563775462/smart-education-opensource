-- 智慧教育：教学知识库入口、学校管理权限补齐（MySQL 8+）
-- 1. 在「教学教务」下新增「教学知识库」，复用 AI 知识库页面；
-- 2. 补齐学校管理菜单的操作权限；
-- 3. 权限菜单按 permission 动态解析，兼容不同环境编号；
-- 4. 所有插入均幂等，可重复执行。
-- 5. 强制 utf8mb4，避免通过 latin1 客户端执行时中文被写成 ???? 或双重编码。

SET NAMES utf8mb4;

SET @education_teaching_group_id := COALESCE(
  (SELECT `parent_id` FROM `system_menu`
   WHERE `deleted` = b'0' AND `component` = 'edu/academic/whiteboard/index'
   LIMIT 1),
  (SELECT `id` FROM `system_menu`
   WHERE `deleted` = b'0' AND `type` = 1 AND `path` = 'teaching'
   ORDER BY `id` LIMIT 1),
  0
);

SET @knowledge_menu_id := COALESCE(
  (SELECT `id` FROM `system_menu`
   WHERE `deleted` = b'0' AND `component` = 'edu/teaching/knowledge/index'
   LIMIT 1),
  (SELECT COALESCE(MAX(`id`), 0) + 1 FROM `system_menu`)
);

SET @kb_query_id := COALESCE((SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'ai:knowledge:query' ORDER BY `id` LIMIT 1), 0);
SET @kb_create_id := COALESCE((SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'ai:knowledge:create' ORDER BY `id` LIMIT 1), 0);
SET @kb_update_id := COALESCE((SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'ai:knowledge:update' ORDER BY `id` LIMIT 1), 0);
SET @kb_delete_id := COALESCE((SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'ai:knowledge:delete' ORDER BY `id` LIMIT 1), 0);

SET @school_query_id := COALESCE((SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'edu:base:school:query' AND `parent_id` <> 0 ORDER BY `id` LIMIT 1), 0);
SET @school_create_id := COALESCE((SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'edu:base:school:create' ORDER BY `id` LIMIT 1), 0);
SET @school_update_id := COALESCE((SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'edu:base:school:update' ORDER BY `id` LIMIT 1), 0);
SET @school_delete_id := COALESCE((SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'edu:base:school:delete' ORDER BY `id` LIMIT 1), 0);

INSERT INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT @knowledge_menu_id,'教学知识库','',2,4,@education_teaching_group_id,'knowledge-base','lucide:library','edu/teaching/knowledge/index','EduTeachingKnowledge',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = @knowledge_menu_id);

UPDATE `system_menu`
SET `name`='教学知识库',`parent_id`=@education_teaching_group_id,`path`='knowledge-base',
    `icon`='lucide:library',`component`='edu/teaching/knowledge/index',
    `component_name`='EduTeachingKnowledge',`status`=0,`visible`=b'1',`deleted`=b'0',`update_time`=NOW()
WHERE `id`=@knowledge_menu_id;

-- 学校管理员：教学知识库入口 + 知识库全部操作权限
INSERT INTO `system_role_menu`
(`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT role.id, menu.id, '0', NOW(), '0', NOW(), b'0', role.tenant_id
FROM `system_role` role
JOIN `system_menu` menu ON menu.`id` IN (@knowledge_menu_id, @kb_query_id, @kb_create_id, @kb_update_id, @kb_delete_id) AND menu.`deleted` = b'0'
WHERE role.`deleted` = b'0' AND role.`code` = 'edu_school_admin'
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm
                  WHERE rm.`role_id` = role.id AND rm.`menu_id` = menu.id AND rm.`deleted` = b'0');

-- 教师：教学知识库入口 + 查询/创建/更新，不授予删除
INSERT INTO `system_role_menu`
(`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT role.id, menu.id, '0', NOW(), '0', NOW(), b'0', role.tenant_id
FROM `system_role` role
JOIN `system_menu` menu ON menu.`id` IN (@knowledge_menu_id, @kb_query_id, @kb_create_id, @kb_update_id) AND menu.`deleted` = b'0'
WHERE role.`deleted` = b'0' AND role.`code` IN ('edu_teacher', 'edu_test_teacher')
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm
                  WHERE rm.`role_id` = role.id AND rm.`menu_id` = menu.id AND rm.`deleted` = b'0');

-- 学校管理员：学校查询/创建/更新，不授予删除
INSERT INTO `system_role_menu`
(`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT role.id, menu.id, '0', NOW(), '0', NOW(), b'0', role.tenant_id
FROM `system_role` role
JOIN `system_menu` menu ON menu.`id` IN (@school_query_id, @school_create_id, @school_update_id) AND menu.`deleted` = b'0'
WHERE role.`deleted` = b'0' AND role.`code` = 'edu_school_admin'
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm
                  WHERE rm.`role_id` = role.id AND rm.`menu_id` = menu.id AND rm.`deleted` = b'0');

-- 教育局管理员：学校查询/创建/更新/删除
INSERT INTO `system_role_menu`
(`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT role.id, menu.id, '0', NOW(), '0', NOW(), b'0', role.tenant_id
FROM `system_role` role
JOIN `system_menu` menu ON menu.`id` IN (@school_query_id, @school_create_id, @school_update_id, @school_delete_id) AND menu.`deleted` = b'0'
WHERE role.`deleted` = b'0' AND role.`code` = 'edu_bureau_admin'
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm
                  WHERE rm.`role_id` = role.id AND rm.`menu_id` = menu.id AND rm.`deleted` = b'0');
