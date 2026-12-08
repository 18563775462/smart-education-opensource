-- 第七阶段：题目附件关联。文件实体由 infra_file 管理，本表保存业务引用。
CREATE TABLE IF NOT EXISTS `edu_question_attachment` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
  `question_id` bigint NOT NULL COMMENT '题目编号',
  `name` varchar(255) NOT NULL COMMENT '附件名称',
  `url` varchar(1000) NOT NULL COMMENT '附件地址',
  `type` varchar(100) NULL COMMENT 'MIME 类型',
  `size` bigint NOT NULL DEFAULT 0 COMMENT '文件大小',
  `creator` varchar(64) NULL DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) NULL DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_question_attachment` (`tenant_id`, `question_id`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教育题目附件';
