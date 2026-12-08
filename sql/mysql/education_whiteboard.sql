-- 智慧教育：教学白板第一阶段（MySQL 8+）

CREATE TABLE IF NOT EXISTS `edu_whiteboard` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '白板编号',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号（学校）',
  `school_id` bigint NOT NULL DEFAULT '0' COMMENT '学校编号',
  `owner_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人账号编号',
  `owner_teacher_id` bigint DEFAULT NULL COMMENT '创建人教师档案编号',
  `teaching_assignment_id` bigint DEFAULT NULL COMMENT '任课关系编号',
  `academic_year_id` bigint DEFAULT NULL COMMENT '学年编号',
  `semester_id` bigint DEFAULT NULL COMMENT '学期编号',
  `semester` tinyint DEFAULT NULL COMMENT '学期：1第一学期，2第二学期',
  `campus_id` bigint DEFAULT NULL COMMENT '校区编号',
  `grade_id` bigint DEFAULT NULL COMMENT '年级编号',
  `class_id` bigint DEFAULT NULL COMMENT '班级编号',
  `subject_id` bigint DEFAULT NULL COMMENT '学科编号',
  `title` varchar(120) NOT NULL COMMENT '白板标题',
  `description` varchar(500) DEFAULT '' COMMENT '白板说明',
  `cover_url` varchar(500) DEFAULT '' COMMENT '封面地址',
  `whiteboard_type` tinyint NOT NULL DEFAULT '0' COMMENT '类型：0个人白板，1公共白板',
  `page_count` int NOT NULL DEFAULT '1' COMMENT '页面数量',
  `current_page_no` int NOT NULL DEFAULT '1' COMMENT '最后编辑页码',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '状态：0草稿，1已发布，2已归档',
  `version` int NOT NULL DEFAULT '1' COMMENT '内容版本号',
  `last_saved_time` datetime DEFAULT NULL COMMENT '最后保存时间',
  `remark` varchar(500) DEFAULT '' COMMENT '备注',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  PRIMARY KEY (`id`),
  KEY `idx_whiteboard_owner` (`tenant_id`,`owner_user_id`,`status`),
  KEY `idx_whiteboard_scope` (`tenant_id`,`campus_id`,`grade_id`,`class_id`,`subject_id`,`status`),
  KEY `idx_whiteboard_assignment` (`teaching_assignment_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板';

CREATE TABLE IF NOT EXISTS `edu_whiteboard_page` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '页面编号',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号（学校）',
  `whiteboard_id` bigint NOT NULL COMMENT '白板编号',
  `page_no` int NOT NULL COMMENT '页码',
  `title` varchar(100) DEFAULT '' COMMENT '页面标题',
  `background_type` tinyint NOT NULL DEFAULT '0' COMMENT '背景：0空白，1网格，2横线，3图片',
  `background_value` varchar(500) DEFAULT '' COMMENT '背景配置或图片地址',
  `content_json` longtext NOT NULL COMMENT 'Konva 画布元素 JSON',
  `thumbnail_url` varchar(500) DEFAULT '' COMMENT '缩略图地址',
  `version` int NOT NULL DEFAULT '1' COMMENT '页面版本号',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_whiteboard_page_no` (`whiteboard_id`,`page_no`,`deleted`),
  KEY `idx_whiteboard_page_tenant` (`tenant_id`,`whiteboard_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板页面';

CREATE TABLE IF NOT EXISTS `edu_whiteboard_version` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '版本编号',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号（学校）',
  `whiteboard_id` bigint NOT NULL COMMENT '白板编号',
  `version_no` int NOT NULL COMMENT '版本号',
  `page_count` int NOT NULL COMMENT '页面数量',
  `snapshot_json` longtext NOT NULL COMMENT '完整页面快照 JSON',
  `save_type` tinyint NOT NULL DEFAULT '0' COMMENT '保存类型：0自动保存，1手动保存，2版本恢复',
  `remark` varchar(255) DEFAULT '' COMMENT '版本说明',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_whiteboard_version` (`whiteboard_id`,`version_no`,`deleted`),
  KEY `idx_whiteboard_version_tenant` (`tenant_id`,`whiteboard_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板版本';

CREATE TABLE IF NOT EXISTS `edu_whiteboard_session` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '课堂会话编号',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号（学校）',
  `school_id` bigint NOT NULL COMMENT '学校编号',
  `whiteboard_id` bigint NOT NULL COMMENT '白板编号',
  `teaching_assignment_id` bigint DEFAULT NULL COMMENT '任课关系编号',
  `timetable_item_id` bigint DEFAULT NULL COMMENT '课表记录编号',
  `academic_year_id` bigint DEFAULT NULL COMMENT '学年编号',
  `semester_id` bigint DEFAULT NULL COMMENT '学期编号',
  `campus_id` bigint DEFAULT NULL COMMENT '校区编号',
  `grade_id` bigint DEFAULT NULL COMMENT '年级编号',
  `class_id` bigint DEFAULT NULL COMMENT '班级编号',
  `subject_id` bigint DEFAULT NULL COMMENT '学科编号',
  `teacher_id` bigint DEFAULT NULL COMMENT '授课教师编号',
  `teacher_user_id` bigint NOT NULL COMMENT '授课教师账号编号',
  `current_page_no` int NOT NULL DEFAULT '1' COMMENT '当前演示页',
  `allow_student_write` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否允许学生书写',
  `participant_count` int NOT NULL DEFAULT '0' COMMENT '课堂参与人数快照',
  `interaction_count` int NOT NULL DEFAULT '0' COMMENT '互动题目/活动数量',
  `operation_count` int NOT NULL DEFAULT '0' COMMENT '已同步课堂操作数量',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '状态：0进行中，1已结束',
  `started_time` datetime NOT NULL COMMENT '实际开始时间',
  `ended_time` datetime DEFAULT NULL COMMENT '实际结束时间',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_whiteboard_session_active` (`tenant_id`,`class_id`,`status`,`started_time`),
  KEY `idx_whiteboard_session_board` (`whiteboard_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板课堂会话';

CREATE TABLE IF NOT EXISTS `edu_whiteboard_session_snapshot` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '课堂快照编号',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号（学校）',
  `session_id` bigint NOT NULL COMMENT '课堂会话编号',
  `whiteboard_id` bigint NOT NULL COMMENT '白板编号',
  `page_count` int NOT NULL COMMENT '快照页面数量',
  `initial_page_no` int NOT NULL DEFAULT '1' COMMENT '开始授课时的页码',
  `pages_json` longtext NOT NULL COMMENT '开始授课时的完整白板页面快照',
  `captured_time` datetime NOT NULL COMMENT '快照时间',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_whiteboard_session_snapshot` (`session_id`,`deleted`),
  KEY `idx_whiteboard_session_snapshot_board` (`tenant_id`,`whiteboard_id`,`captured_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板课堂开始快照';

CREATE TABLE IF NOT EXISTS `edu_whiteboard_participant` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '参与记录编号',
  `tenant_id` bigint NOT NULL DEFAULT '0',
  `session_id` bigint NOT NULL COMMENT '课堂会话编号',
  `student_id` bigint NOT NULL COMMENT '学生编号',
  `user_id` bigint DEFAULT NULL COMMENT '学生门户账号编号',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '状态：0未连接，1在线，2已离开',
  `joined_time` datetime DEFAULT NULL, `left_time` datetime DEFAULT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`), UNIQUE KEY `uk_whiteboard_participant` (`session_id`,`student_id`,`deleted`),
  KEY `idx_whiteboard_participant_user` (`tenant_id`,`user_id`,`session_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板课堂参与者';

CREATE TABLE IF NOT EXISTS `edu_whiteboard_interaction` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '互动编号',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号（学校）',
  `school_id` bigint NOT NULL COMMENT '学校编号',
  `session_id` bigint NOT NULL COMMENT '课堂会话编号',
  `whiteboard_id` bigint NOT NULL COMMENT '白板编号',
  `student_id` bigint NOT NULL COMMENT '学生编号（由登录账号反查）',
  `user_id` bigint NOT NULL COMMENT '学生账号编号',
  `event_type` varchar(32) NOT NULL COMMENT 'RAISE_HAND/ANSWER/STROKE',
  `question_id` varchar(64) DEFAULT NULL COMMENT '课堂问题客户端唯一编号',
  `payload_json` mediumtext NOT NULL COMMENT '经过校验的互动载荷',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '状态：0有效，1撤销',
  `event_time` datetime NOT NULL COMMENT '发生时间',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_whiteboard_interaction_answer` (`session_id`,`student_id`,`question_id`,`event_type`,`status`,`deleted`),
  KEY `idx_whiteboard_interaction_session` (`tenant_id`,`session_id`,`event_time`,`id`),
  KEY `idx_whiteboard_interaction_student` (`tenant_id`,`student_id`,`event_time`),
  KEY `idx_whiteboard_interaction_question` (`tenant_id`,`session_id`,`question_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板课堂学生互动';

CREATE TABLE IF NOT EXISTS `edu_whiteboard_operation_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '操作编号',
  `tenant_id` bigint NOT NULL DEFAULT '0',
  `whiteboard_id` bigint NOT NULL, `session_id` bigint NOT NULL,
  `operator_user_id` bigint NOT NULL COMMENT '操作人账号编号',
  `event_type` varchar(32) NOT NULL COMMENT 'PAGE_CHANGE/STROKE/QUESTION/CONTROL',
  `payload_json` mediumtext NOT NULL COMMENT '事件载荷',
  `event_time` datetime NOT NULL COMMENT '发生时间',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`), KEY `idx_whiteboard_operation_replay` (`tenant_id`,`session_id`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板操作与回放记录';

CREATE TABLE IF NOT EXISTS `edu_whiteboard_session_review` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '课堂复盘编号',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号（学校）',
  `school_id` bigint NOT NULL COMMENT '学校编号',
  `session_id` bigint NOT NULL COMMENT '课堂会话编号',
  `whiteboard_id` bigint NOT NULL COMMENT '白板编号',
  `operator_user_id` bigint NOT NULL COMMENT '生成总结的账号编号',
  `summary` varchar(4000) NOT NULL COMMENT '确定性课堂概述',
  `strengths_json` text NOT NULL COMMENT '课堂亮点 JSON',
  `risks_json` text NOT NULL COMMENT '课堂风险 JSON',
  `suggestions_json` text NOT NULL COMMENT '教学建议 JSON',
  `statistics_json` mediumtext NOT NULL COMMENT '服务端课堂统计快照 JSON',
  `citation_ids_json` text NOT NULL COMMENT 'RAG 引用片段编号 JSON',
  `runtime_version` varchar(32) NOT NULL DEFAULT 'agent-v2' COMMENT '生成运行时，仅允许 agent-v2',
  `generated_time` datetime NOT NULL COMMENT '最近生成时间',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_whiteboard_session_review` (`session_id`,`deleted`),
  KEY `idx_whiteboard_session_review_scope` (`tenant_id`,`school_id`,`whiteboard_id`,`generated_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板课堂 Agent V2 复盘';

CREATE TABLE IF NOT EXISTS `edu_whiteboard_intelligence_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '智能执行编号',
  `tenant_id` bigint NOT NULL DEFAULT '0', `school_id` bigint NOT NULL,
  `whiteboard_id` bigint NOT NULL, `page_no` int NOT NULL, `operator_user_id` bigint NOT NULL,
  `action` varchar(64) NOT NULL COMMENT '能力动作', `capability` varchar(64) NOT NULL COMMENT '能力标识',
  `source_element_ids_json` text NOT NULL COMMENT '源元素编号',
  `request_text` text COMMENT '经用户确认的识别文本',
  `result_json` mediumtext COMMENT '结构化生成结果',
  `citation_ids_json` text COMMENT 'RAG 引用片段',
  `knowledge_point_ids_json` text COMMENT '关联知识点',
  `confidence` int DEFAULT NULL COMMENT '置信度 0-100',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '0待确认 1成功 2失败',
  `runtime_version` varchar(32) NOT NULL COMMENT 'deterministic/agent-v2',
  `error_message` varchar(1000) DEFAULT '',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_whiteboard_intelligence_board` (`tenant_id`,`whiteboard_id`,`page_no`,`create_time`),
  KEY `idx_whiteboard_intelligence_user` (`tenant_id`,`operator_user_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='白板知识联动与 Agent V2 执行审计';

CREATE TABLE IF NOT EXISTS `edu_whiteboard_asset` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '素材编号',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号（学校）',
  `school_id` bigint NOT NULL COMMENT '学校编号',
  `owner_user_id` bigint NOT NULL COMMENT '素材所有人账号编号',
  `asset_type` tinyint NOT NULL DEFAULT '0' COMMENT '素材类型：0个人，1学校公共',
  `name` varchar(120) NOT NULL COMMENT '素材名称',
  `component_type` varchar(64) NOT NULL COMMENT '白板组件类型',
  `subject_id` bigint NOT NULL COMMENT '学科编号',
  `grade_id` bigint NOT NULL COMMENT '年级编号',
  `semester` tinyint NOT NULL COMMENT '学期：1上学期，2下学期',
  `textbook_version` varchar(100) DEFAULT '' COMMENT '教材版本',
  `volume` varchar(100) DEFAULT '' COMMENT '册别',
  `unit_name` varchar(200) DEFAULT '' COMMENT '单元/章节',
  `lesson_name` varchar(200) DEFAULT '' COMMENT '课文/课时',
  `source_whiteboard_id` bigint NOT NULL COMMENT '来源白板编号',
  `source_page_no` int NOT NULL COMMENT '来源页码',
  `element_json` mediumtext NOT NULL COMMENT '可编辑 WhiteboardElement 或组件来源元素包 JSON',
  `use_count` int NOT NULL DEFAULT '0' COMMENT '插入使用次数',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '状态：0启用，1停用',
  `remark` varchar(500) DEFAULT '' COMMENT '备注',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_whiteboard_asset_scope` (`tenant_id`,`school_id`,`subject_id`,`grade_id`,`semester`,`asset_type`,`status`),
  KEY `idx_whiteboard_asset_owner` (`tenant_id`,`owner_user_id`,`status`),
  KEY `idx_whiteboard_asset_source` (`source_whiteboard_id`,`source_page_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板学科组件素材';

CREATE TABLE IF NOT EXISTS `edu_whiteboard_asset_knowledge_rel` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '关系编号',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号（学校）',
  `asset_id` bigint NOT NULL COMMENT '素材编号',
  `knowledge_point_id` bigint NOT NULL COMMENT '知识点编号',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_whiteboard_asset_knowledge` (`asset_id`,`knowledge_point_id`,`deleted`),
  KEY `idx_whiteboard_asset_knowledge_point` (`tenant_id`,`knowledge_point_id`,`asset_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='白板组件素材知识点关系';

-- 教学教务 / 教学白板。菜单编号按当前库动态分配，避免不同基础 SQL 版本发生固定 ID 冲突。
SET @education_root_id := COALESCE(
  (SELECT `id` FROM `system_menu`
   WHERE `deleted` = b'0' AND `type` = 1 AND `name` IN ('智慧教育管理', '智慧教育')
   ORDER BY FIELD(`name`, '智慧教育管理', '智慧教育'), `id` DESC LIMIT 1),
  0
);
SET @education_teaching_group_id := COALESCE(
  (SELECT `id` FROM `system_menu`
   WHERE `deleted` = b'0' AND `type` = 1 AND `name` = '教学教务'
   ORDER BY `id` DESC LIMIT 1),
  (SELECT COALESCE(MAX(`id`), 0) + 1 FROM `system_menu`)
);
INSERT INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT @education_teaching_group_id,'教学教务','',1,30,@education_root_id,'teaching','lucide:book-open',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = @education_teaching_group_id AND `deleted` = b'0');
UPDATE `system_menu` SET `parent_id`=@education_root_id,`path`='teaching',`status`=0,`visible`=b'1',`deleted`=b'0',`update_time`=NOW()
WHERE `id`=@education_teaching_group_id;

SET @whiteboard_menu_id := COALESCE(
  (SELECT `id` FROM `system_menu` WHERE `deleted` = b'0'
   AND `component` = 'edu/academic/whiteboard/index' LIMIT 1),
  (SELECT COALESCE(MAX(`id`), 0) + 1 FROM `system_menu`)
);
INSERT INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT @whiteboard_menu_id,'教学白板','edu:whiteboard:query',2,3,@education_teaching_group_id,'whiteboard','lucide:presentation','edu/academic/whiteboard/index','EduWhiteboard',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = @whiteboard_menu_id AND `deleted` = b'0');
UPDATE `system_menu` SET `name`='教学白板',`permission`='edu:whiteboard:query',
  `parent_id`=@education_teaching_group_id,`path`='whiteboard',`status`=0,`visible`=b'1',`deleted`=b'0',`update_time`=NOW()
WHERE `id`=@whiteboard_menu_id;

DROP TEMPORARY TABLE IF EXISTS `tmp_whiteboard_permissions`;
CREATE TEMPORARY TABLE `tmp_whiteboard_permissions` (`name` varchar(32), `permission` varchar(64), `sort` int);
INSERT INTO `tmp_whiteboard_permissions` VALUES
('白板查询','edu:whiteboard:query',1),('白板创建','edu:whiteboard:create',2),
('白板修改','edu:whiteboard:update',3),('白板删除','edu:whiteboard:delete',4),
('白板复制','edu:whiteboard:copy',5),('白板发布','edu:whiteboard:publish',6),
('白板演示','edu:whiteboard:present',7),('白板互动','edu:whiteboard:interact',8),
('白板导出','edu:whiteboard:export',9),('模板管理','edu:whiteboard:template-manage',10);
SET @whiteboard_permission_base_id := (SELECT COALESCE(MAX(`id`), 0) FROM `system_menu`);
INSERT INTO `system_menu`
(`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT @whiteboard_permission_base_id + ROW_NUMBER() OVER (ORDER BY p.`sort`),p.`name`,p.`permission`,3,p.`sort`,
       @whiteboard_menu_id,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
FROM `tmp_whiteboard_permissions` p
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` m WHERE m.`permission`=p.`permission` AND m.`parent_id`=@whiteboard_menu_id AND m.`deleted`=b'0');

-- 当前内置管理员角色获得第一阶段全部白板权限；其他角色由后台按需授权。
INSERT INTO `system_role_menu`
(`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT role.id, menu.id, '0', NOW(), '0', NOW(), b'0', role.tenant_id
FROM `system_role` role
JOIN `system_menu` menu ON (menu.id=@whiteboard_menu_id OR menu.parent_id=@whiteboard_menu_id) AND menu.deleted=b'0'
WHERE role.deleted=b'0' AND role.type=1
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm
                  WHERE rm.role_id=role.id AND rm.menu_id=menu.id AND rm.deleted=b'0');

-- 智慧教育默认角色权限。学生、家长角色故意不授权后台菜单。
-- 学校管理员：全部白板能力。
INSERT INTO `system_role_menu`
(`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT role.id, menu.id, '0', NOW(), '0', NOW(), b'0', role.tenant_id
FROM `system_role` role
JOIN `system_menu` menu ON (menu.id=@whiteboard_menu_id OR menu.parent_id=@whiteboard_menu_id) AND menu.deleted=b'0'
WHERE role.deleted=b'0' AND role.code='edu_school_admin'
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm
                  WHERE rm.role_id=role.id AND rm.menu_id=menu.id AND rm.deleted=b'0');

-- 教师：维护、发布和演示自己的白板，不授予公共模板维护权限。
INSERT INTO `system_role_menu`
(`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT role.id, menu.id, '0', NOW(), '0', NOW(), b'0', role.tenant_id
FROM `system_role` role
JOIN `system_menu` menu ON (menu.id=@whiteboard_menu_id OR menu.parent_id=@whiteboard_menu_id) AND menu.deleted=b'0'
WHERE role.deleted=b'0' AND role.code IN ('edu_teacher','edu_test_teacher')
  AND (menu.id=@whiteboard_menu_id OR menu.permission IN
       ('edu:whiteboard:query','edu:whiteboard:create','edu:whiteboard:update','edu:whiteboard:delete',
        'edu:whiteboard:copy','edu:whiteboard:publish','edu:whiteboard:present','edu:whiteboard:interact','edu:whiteboard:export'))
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm
                  WHERE rm.role_id=role.id AND rm.menu_id=menu.id AND rm.deleted=b'0');

-- 学科管理员：按负责学科查看、复制并维护公共白板；不能修改教师个人草稿。
INSERT INTO `system_role_menu`
(`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT role.id, menu.id, '0', NOW(), '0', NOW(), b'0', role.tenant_id
FROM `system_role` role
JOIN `system_menu` menu ON (menu.id=@whiteboard_menu_id OR menu.parent_id=@whiteboard_menu_id) AND menu.deleted=b'0'
WHERE role.deleted=b'0' AND (role.code LIKE 'edu%subject%admin%' OR role.code='edu_test_math_admin')
  AND (menu.id=@whiteboard_menu_id OR menu.permission IN
       ('edu:whiteboard:query','edu:whiteboard:create','edu:whiteboard:update','edu:whiteboard:delete',
        'edu:whiteboard:copy','edu:whiteboard:publish','edu:whiteboard:present',
        'edu:whiteboard:export','edu:whiteboard:template-manage'))
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm
                  WHERE rm.role_id=role.id AND rm.menu_id=menu.id AND rm.deleted=b'0');
DROP TEMPORARY TABLE IF EXISTS `tmp_whiteboard_permissions`;
