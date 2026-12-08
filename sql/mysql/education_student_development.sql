-- 智慧教育：学生发展模块（成长档案、荣誉、实践活动、综合素质评价）
-- 数据隔离：tenant_id 隔离学校，student_id 由教育数据权限再次收窄。

CREATE TABLE IF NOT EXISTS `edu_student_growth_record` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    `tenant_id` bigint NOT NULL COMMENT '租户编号（单个学校）',
    `school_id` bigint NOT NULL COMMENT '学校编号',
    `student_id` bigint NOT NULL COMMENT '学生编号',
    `school_year_id` bigint DEFAULT NULL COMMENT '学年编号',
    `semester_id` bigint DEFAULT NULL COMMENT '学期编号',
    `grade_id` bigint NOT NULL COMMENT '记录发生时年级编号',
    `class_id` bigint NOT NULL COMMENT '记录发生时班级编号',
    `record_type` tinyint NOT NULL COMMENT '类型：1成长记录 2荣誉奖项 3实践活动 4志愿服务 5能力证书 6学生反思',
    `record_title` varchar(150) NOT NULL COMMENT '记录标题',
    `record_content` text NOT NULL COMMENT '记录内容',
    `record_date` date NOT NULL COMMENT '发生日期',
    `organization_name` varchar(150) NOT NULL DEFAULT '' COMMENT '组织/颁发单位',
    `role_name` varchar(100) NOT NULL DEFAULT '' COMMENT '承担角色',
    `duration_hours` decimal(8,2) DEFAULT NULL COMMENT '活动/志愿服务时长',
    `score_value` decimal(8,2) DEFAULT NULL COMMENT '量化分值',
    `certificate_no` varchar(100) NOT NULL DEFAULT '' COMMENT '证书编号',
    `evidence_json` text COMMENT '佐证材料 JSON',
    `visibility_scope` tinyint NOT NULL DEFAULT 1 COMMENT '可见范围：0本人 1本人和家长 2校内授权人员',
    `review_status` tinyint NOT NULL DEFAULT 0 COMMENT '审核状态：0草稿 1待审核 2通过 3驳回',
    `reviewer_user_id` bigint NOT NULL DEFAULT 0 COMMENT '审核用户编号',
    `review_time` datetime DEFAULT NULL COMMENT '审核时间',
    `review_remark` varchar(1000) NOT NULL DEFAULT '' COMMENT '审核意见',
    `source_type` tinyint NOT NULL DEFAULT 1 COMMENT '来源：1人工录入 2业务联动 3 Agent V2 草案确认',
    `source_id` bigint DEFAULT NULL COMMENT '来源业务编号',
    `creator` varchar(64) NOT NULL DEFAULT '' COMMENT '创建者',
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater` varchar(64) NOT NULL DEFAULT '' COMMENT '更新者',
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    PRIMARY KEY (`id`),
    KEY `idx_growth_student_date` (`tenant_id`, `student_id`, `record_date`),
    KEY `idx_growth_type_status` (`tenant_id`, `record_type`, `review_status`),
    KEY `idx_growth_class` (`tenant_id`, `class_id`, `record_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学生成长档案记录';

CREATE TABLE IF NOT EXISTS `edu_student_quality_evaluation` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    `tenant_id` bigint NOT NULL COMMENT '租户编号（单个学校）',
    `school_id` bigint NOT NULL COMMENT '学校编号',
    `student_id` bigint NOT NULL COMMENT '学生编号',
    `school_year_id` bigint NOT NULL COMMENT '学年编号',
    `semester_id` bigint DEFAULT NULL COMMENT '学期编号',
    `grade_id` bigint NOT NULL COMMENT '年级编号',
    `class_id` bigint NOT NULL COMMENT '班级编号',
    `evaluation_name` varchar(150) NOT NULL COMMENT '评价名称',
    `evaluation_type` tinyint NOT NULL DEFAULT 1 COMMENT '评价类型：1班主任 2任课教师 3学生自评 4家长评价 5学校综合',
    `evaluator_user_id` bigint NOT NULL COMMENT '评价人用户编号',
    `dimension_scores_json` text NOT NULL COMMENT '德智体美劳等维度分数 JSON',
    `total_score` decimal(8,2) NOT NULL COMMENT '总分',
    `evaluation_level` varchar(30) NOT NULL COMMENT '综合等级',
    `strengths` varchar(2000) NOT NULL DEFAULT '' COMMENT '优势表现',
    `improvement_advice` varchar(2000) NOT NULL DEFAULT '' COMMENT '改进建议',
    `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态：0草稿 1待审核 2已确认 3驳回',
    `reviewer_user_id` bigint NOT NULL DEFAULT 0 COMMENT '审核人用户编号',
    `review_time` datetime DEFAULT NULL COMMENT '审核时间',
    `review_remark` varchar(1000) NOT NULL DEFAULT '' COMMENT '审核意见',
    `creator` varchar(64) NOT NULL DEFAULT '' COMMENT '创建者',
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater` varchar(64) NOT NULL DEFAULT '' COMMENT '更新者',
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    PRIMARY KEY (`id`),
    KEY `idx_quality_student_cycle` (`tenant_id`, `student_id`, `school_year_id`, `semester_id`),
    KEY `idx_quality_class_status` (`tenant_id`, `class_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学生综合素质评价';

-- 违纪整改补齐状态、审核意见与逻辑删除字段，防止已审核记录被直接覆盖。
SET @discipline_review_user_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_discipline_record' AND COLUMN_NAME = 'review_user_id');
SET @discipline_review_user_ddl := IF(@discipline_review_user_exists = 0,
    'ALTER TABLE `edu_discipline_record` ADD COLUMN `review_user_id` bigint NOT NULL DEFAULT 0 COMMENT ''审核用户'' AFTER `review_status`, ADD COLUMN `review_time` datetime NULL COMMENT ''审核时间'' AFTER `review_user_id`, ADD COLUMN `review_remark` varchar(1000) NOT NULL DEFAULT '''' COMMENT ''审核意见'' AFTER `review_time`', 'SELECT 1');
PREPARE statement FROM @discipline_review_user_ddl; EXECUTE statement; DEALLOCATE PREPARE statement;

SET @rect_status_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_discipline_rectification' AND COLUMN_NAME = 'status');
SET @rect_status_ddl := IF(@rect_status_exists = 0,
    'ALTER TABLE `edu_discipline_rectification` ADD COLUMN `status` tinyint NOT NULL DEFAULT 0 COMMENT ''状态：0草稿 1待审核 2通过 3驳回'' AFTER `rectification_result`', 'SELECT 1');
PREPARE statement FROM @rect_status_ddl; EXECUTE statement; DEALLOCATE PREPARE statement;

SET @rect_review_remark_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_discipline_rectification' AND COLUMN_NAME = 'review_remark');
SET @rect_review_remark_ddl := IF(@rect_review_remark_exists = 0,
    'ALTER TABLE `edu_discipline_rectification` ADD COLUMN `review_remark` varchar(1000) NOT NULL DEFAULT '''' COMMENT ''审核意见'' AFTER `review_time`', 'SELECT 1');
PREPARE statement FROM @rect_review_remark_ddl; EXECUTE statement; DEALLOCATE PREPARE statement;

SET @rect_creator_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_discipline_rectification' AND COLUMN_NAME = 'creator');
SET @rect_creator_ddl := IF(@rect_creator_exists = 0,
    'ALTER TABLE `edu_discipline_rectification` ADD COLUMN `creator` varchar(64) NOT NULL DEFAULT '''', ADD COLUMN `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP, ADD COLUMN `updater` varchar(64) NOT NULL DEFAULT '''', ADD COLUMN `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, ADD COLUMN `deleted` bit(1) NOT NULL DEFAULT b''0''', 'SELECT 1');
PREPARE statement FROM @rect_creator_ddl; EXECUTE statement; DEALLOCATE PREPARE statement;

-- 学生发展菜单页。
INSERT INTO `system_menu` (`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`updater`,`deleted`)
VALUES
 (30603,'成长档案','edu:student-development:growth:query',2,1,30600,'growth-record','ep:notebook','edu/studentDevelopment/growthRecord/index','EduStudentGrowthRecord',0,b'1',b'1',b'1','system','system',b'0'),
 (30604,'荣誉记录','edu:student-development:honor:query',2,2,30600,'honor','ep:medal','edu/studentDevelopment/honor/index','EduStudentHonor',0,b'1',b'1',b'1','system','system',b'0'),
 (30605,'实践活动','edu:student-development:activity:query',2,3,30600,'activity','ep:flag','edu/studentDevelopment/activity/index','EduStudentActivity',0,b'1',b'1',b'1','system','system',b'0'),
 (30606,'综合素质评价','edu:student-development:quality:query',2,4,30600,'quality-evaluation','ep:data-analysis','edu/studentDevelopment/qualityEvaluation/index','EduStudentQualityEvaluation',0,b'1',b'1',b'1','system','system',b'0')
ON DUPLICATE KEY UPDATE `name`=VALUES(`name`),`permission`=VALUES(`permission`),`sort`=VALUES(`sort`),`parent_id`=VALUES(`parent_id`),`path`=VALUES(`path`),`icon`=VALUES(`icon`),`component`=VALUES(`component`),`component_name`=VALUES(`component_name`),`status`=0,`deleted`=b'0';

-- 原有违纪页面排在成长模块之后。
UPDATE `system_menu` SET `sort`=5 WHERE `id`=30601;
UPDATE `system_menu` SET `sort`=6 WHERE `id`=30602;

INSERT INTO `system_menu` (`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`updater`,`deleted`)
VALUES
 (31400,'查询','edu:student-development:growth:query',3,1,30603,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31401,'新增','edu:student-development:growth:create',3,2,30603,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31402,'修改','edu:student-development:growth:update',3,3,30603,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31403,'删除','edu:student-development:growth:delete',3,4,30603,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31404,'审核','edu:student-development:growth:review',3,5,30603,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31405,'查询','edu:student-development:honor:query',3,1,30604,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31406,'新增','edu:student-development:honor:create',3,2,30604,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31407,'修改','edu:student-development:honor:update',3,3,30604,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31408,'删除','edu:student-development:honor:delete',3,4,30604,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31409,'审核','edu:student-development:honor:review',3,5,30604,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31410,'查询','edu:student-development:activity:query',3,1,30605,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31411,'新增','edu:student-development:activity:create',3,2,30605,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31412,'修改','edu:student-development:activity:update',3,3,30605,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31413,'删除','edu:student-development:activity:delete',3,4,30605,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31414,'审核','edu:student-development:activity:review',3,5,30605,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31415,'查询','edu:student-development:quality:query',3,1,30606,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31416,'新增','edu:student-development:quality:create',3,2,30606,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31417,'修改','edu:student-development:quality:update',3,3,30606,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31418,'删除','edu:student-development:quality:delete',3,4,30606,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0'),
 (31419,'审核','edu:student-development:quality:review',3,5,30606,'','#',NULL,NULL,0,b'1',b'1',b'1','system','system',b'0')
ON DUPLICATE KEY UPDATE `name`=VALUES(`name`),`permission`=VALUES(`permission`),`parent_id`=VALUES(`parent_id`),`sort`=VALUES(`sort`),`status`=0,`deleted`=b'0';

-- 已拥有“学生发展”父菜单的角色继承新页面和按钮；数据可见范围仍由后端 student_id 权限决定。
INSERT INTO `system_role_menu` (`role_id`,`menu_id`,`creator`,`updater`,`tenant_id`)
SELECT source.`role_id`, target.`id`, 'system', 'system', source.`tenant_id`
FROM `system_role_menu` source
JOIN `system_menu` target ON target.`id` BETWEEN 30603 AND 30606 OR target.`id` BETWEEN 31400 AND 31419
WHERE source.`menu_id`=30600 AND source.`deleted`=b'0' AND target.`deleted`=b'0'
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` exists_rel
                  WHERE exists_rel.`role_id`=source.`role_id` AND exists_rel.`menu_id`=target.`id`
                    AND exists_rel.`tenant_id`=source.`tenant_id` AND exists_rel.`deleted`=b'0');
