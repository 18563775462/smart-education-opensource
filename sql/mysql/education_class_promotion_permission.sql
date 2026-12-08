-- 学年升年级：管理员复核权限
-- 在「班级管理」下新增按钮权限 edu:base:class:promote，并授予学校/教育局管理员。
-- 可重复执行。

SET NAMES utf8mb4;

SET @class_menu_id := COALESCE(
  (SELECT `id` FROM `system_menu`
   WHERE `deleted` = b'0' AND `permission` = 'edu:base:class:query' AND `parent_id` <> 0
   ORDER BY `id` LIMIT 1),
  0
);

SET @promote_menu_id := COALESCE(
  (SELECT `id` FROM `system_menu`
   WHERE `deleted` = b'0' AND `permission` = 'edu:base:class:promote'
   ORDER BY `id` LIMIT 1),
  (SELECT COALESCE(MAX(`id`), 0) + 1 FROM `system_menu`)
);

INSERT INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT @promote_menu_id,'升年级','edu:base:class:promote',3,99,@class_menu_id,'','','','',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE @class_menu_id <> 0
  AND NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = @promote_menu_id);

INSERT INTO `system_role_menu`
(`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT role.`id`, @promote_menu_id, '0', NOW(), '0', NOW(), b'0', role.`tenant_id`
FROM `system_role` role
WHERE role.`deleted` = b'0'
  AND role.`code` IN ('super_admin', 'tenant_admin', 'edu_school_admin', 'edu_bureau_admin')
  AND NOT EXISTS (
      SELECT 1 FROM `system_role_menu` rm
      WHERE rm.`role_id` = role.`id` AND rm.`menu_id` = @promote_menu_id AND rm.`deleted` = b'0'
  );
