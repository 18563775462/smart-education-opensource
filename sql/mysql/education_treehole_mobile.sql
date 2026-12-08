-- 学生专属匿名树洞与 Agent V2 心理测评来源追踪。
-- 隐私边界：树洞正文、评论和媒体仅允许同租户学生账号通过业务接口读取；
-- 教师、家长、管理员均不能通过树洞接口读取正文或作者身份。

DROP PROCEDURE IF EXISTS `edu_treehole_add_column`;
DELIMITER $$
CREATE PROCEDURE `edu_treehole_add_column`(IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition TEXT)
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND COLUMN_NAME = p_column) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
        PREPARE statement FROM @ddl; EXECUTE statement; DEALLOCATE PREPARE statement;
    END IF;
END$$
DELIMITER ;

CALL `edu_treehole_add_column`('edu_treehole_post', 'anonymous_code',
    'varchar(32) NOT NULL DEFAULT '''' COMMENT ''对外匿名代号'' AFTER `post_no`');
CALL `edu_treehole_add_column`('edu_treehole_post', 'comment_count',
    'int NOT NULL DEFAULT 0 COMMENT ''有效评论数'' AFTER `visible_flag`');
CALL `edu_treehole_add_column`('edu_treehole_post', 'allow_comment',
    'bit(1) NOT NULL DEFAULT b''1'' COMMENT ''是否允许评论'' AFTER `comment_count`');
CALL `edu_treehole_add_column`('edu_psych_assessment', 'source_type',
    'tinyint NOT NULL DEFAULT 1 COMMENT ''提交来源：1手工 2 Agent V2'' AFTER `completed_by_user_id`');
CALL `edu_treehole_add_column`('edu_psych_assessment', 'source_action_id',
    'bigint NOT NULL DEFAULT 0 COMMENT ''Agent V2 待确认动作编号'' AFTER `source_type`');
CALL `edu_treehole_add_column`('edu_psych_assessment', 'agent_version',
    'varchar(20) NOT NULL DEFAULT '''' COMMENT ''Agent 运行版本'' AFTER `source_action_id`');
CALL `edu_treehole_add_column`('infra_file', 'access_scope',
    'tinyint NOT NULL DEFAULT 0 COMMENT ''访问范围：0通用 1私有业务代理'' AFTER `size`');
CALL `edu_treehole_add_column`('infra_file', 'owner_user_id',
    'bigint NOT NULL DEFAULT 0 COMMENT ''私有文件所有者账号'' AFTER `access_scope`');
CALL `edu_treehole_add_column`('infra_file', 'tenant_id',
    'bigint NOT NULL DEFAULT 0 COMMENT ''私有文件所属租户'' AFTER `owner_user_id`');
DROP PROCEDURE IF EXISTS `edu_treehole_add_column`;

UPDATE `edu_treehole_post`
SET `anonymous_code` = CONCAT('匿名树苗-', UPPER(HEX(RANDOM_BYTES(2))))
WHERE `anonymous_code` = '' OR `anonymous_code` IS NULL;

CREATE TABLE IF NOT EXISTS `edu_treehole_media` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
    `post_id` bigint NOT NULL COMMENT '树洞编号',
    `file_id` bigint NOT NULL COMMENT '文件编号',
    `media_type` tinyint NOT NULL COMMENT '媒体类型：1图片 2视频',
    `sort` int NOT NULL DEFAULT 0 COMMENT '排序',
    `creator` varchar(64) DEFAULT '' COMMENT '创建者',
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater` varchar(64) DEFAULT '' COMMENT '更新者',
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_treehole_post_file` (`tenant_id`, `post_id`, `file_id`, `deleted`),
    KEY `idx_treehole_media_post` (`tenant_id`, `school_id`, `post_id`, `sort`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='树洞图片视频引用';

CREATE TABLE IF NOT EXISTS `edu_treehole_comment` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
    `post_id` bigint NOT NULL COMMENT '树洞编号',
    `student_id` bigint NOT NULL COMMENT '评论学生编号（仅服务端隔离使用）',
    `parent_comment_id` bigint NOT NULL DEFAULT 0 COMMENT '父评论编号，第一阶段为0',
    `anonymous_code` varchar(32) NOT NULL COMMENT '当前帖子内稳定匿名代号',
    `content_text` text COMMENT '加密评论正文',
    `status` tinyint NOT NULL DEFAULT 1 COMMENT '状态：0待处理 1可见 2自动拦截',
    `creator` varchar(64) DEFAULT '' COMMENT '创建者',
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updater` varchar(64) DEFAULT '' COMMENT '更新者',
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    PRIMARY KEY (`id`),
    KEY `idx_treehole_comment_post` (`tenant_id`, `school_id`, `post_id`, `status`, `create_time`),
    KEY `idx_treehole_comment_owner` (`tenant_id`, `post_id`, `student_id`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='树洞匿名评论';

-- 已上传的树洞附件同步转为私有；地址不再能经 /infra/file/{configId}/get/** 公开读取。
UPDATE `infra_file` f
JOIN `edu_treehole_media` m ON m.`file_id` = f.`id` AND m.`deleted` = b'0'
SET f.`access_scope` = 1,
    f.`owner_user_id` = CAST(COALESCE(f.`creator`, '0') AS UNSIGNED),
    f.`tenant_id` = m.`tenant_id`
WHERE f.`access_scope` = 0;

SET @treehole_feed_index_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_treehole_post'
      AND INDEX_NAME = 'idx_treehole_student_feed');
SET @treehole_feed_index_ddl := IF(@treehole_feed_index_exists = 0,
    'ALTER TABLE `edu_treehole_post` ADD KEY `idx_treehole_student_feed` (`tenant_id`, `school_id`, `share_mode`, `share_status`, `visible_flag`, `posted_time`)',
    'SELECT 1');
PREPARE statement FROM @treehole_feed_index_ddl; EXECUTE statement; DEALLOCATE PREPARE statement;

-- 管理后台不再展示树洞内容管理入口；未来移动端通过学生专属接口接入。
UPDATE `system_menu` SET `visible` = b'0'
WHERE `permission` IN ('edu:psych:treehole:query', 'edu:psych:treehole:audit')
   OR `component` LIKE '%psych%treehole%';
