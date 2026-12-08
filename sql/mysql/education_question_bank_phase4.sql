-- 知识点/题库第四阶段：题目审核历史。可重复执行。
CREATE TABLE IF NOT EXISTS `edu_question_audit_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  `school_id` bigint NOT NULL DEFAULT 0 COMMENT '学校编号',
  `question_id` bigint NOT NULL COMMENT '题目编号',
  `action_type` tinyint NOT NULL COMMENT '动作：1提交审核 2审核通过 3审核驳回',
  `before_status` tinyint NOT NULL COMMENT '操作前审核状态',
  `after_status` tinyint NOT NULL COMMENT '操作后审核状态',
  `operator_user_id` bigint NOT NULL COMMENT '操作人账号',
  `remark` varchar(500) NULL COMMENT '意见',
  `creator` varchar(64) NULL DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) NULL DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_question_audit_log` (`tenant_id`, `question_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教育题目审核日志';
