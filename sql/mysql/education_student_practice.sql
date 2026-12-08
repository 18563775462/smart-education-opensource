-- 学生自主练习作答记录
CREATE TABLE IF NOT EXISTS `edu_student_practice_attempt` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  `school_id` bigint NOT NULL COMMENT '学校编号',
  `student_id` bigint NOT NULL COMMENT '学生编号',
  `question_id` bigint NOT NULL COMMENT '题目编号',
  `subject_id` bigint DEFAULT NULL COMMENT '学科编号',
  `grade_id` bigint DEFAULT NULL COMMENT '年级编号',
  `answer_result` text COMMENT '学生作答内容',
  `correct_flag` bit(1) DEFAULT NULL COMMENT '客观题是否正确；主观题为空',
  `auto_judged` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否自动判分',
  `duration_seconds` int NOT NULL DEFAULT 0 COMMENT '作答时长（秒）',
  `attempt_time` datetime NOT NULL COMMENT '作答时间',
  `creator` varchar(64) DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  PRIMARY KEY (`id`),
  KEY `idx_practice_student_time` (`tenant_id`, `student_id`, `attempt_time`),
  KEY `idx_practice_question` (`tenant_id`, `question_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学生自主练习作答记录';
