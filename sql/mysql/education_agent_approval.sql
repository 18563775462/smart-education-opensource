-- 在已有智慧教育数据库上执行。扩展审批和草案去重字段，保留全部既有草案和执行结果。
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_education_agent_action'
                  AND COLUMN_NAME = 'approval_id') = 0,
               'ALTER TABLE `ai_education_agent_action`
                    ADD COLUMN `approval_id` char(36) CHARACTER SET ascii COLLATE ascii_bin
                        DEFAULT NULL COMMENT ''服务端签发的审批编号'',
                    ADD UNIQUE KEY `uk_ai_edu_action_approval` (`approval_id`)',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_education_agent_action'
                  AND COLUMN_NAME = 'proposal_fingerprint') = 0,
               'ALTER TABLE `ai_education_agent_action`
                    ADD COLUMN `proposal_fingerprint` char(64) CHARACTER SET ascii COLLATE ascii_bin
                        DEFAULT NULL COMMENT ''同轮写工具请求指纹'',
                    ADD UNIQUE KEY `uk_ai_edu_action_proposal` (`tenant_id`, `message_id`, `proposal_fingerprint`)',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_education_agent_action'
                  AND COLUMN_NAME = 'approval_reason') = 0,
               'ALTER TABLE `ai_education_agent_action`
                    ADD COLUMN `approval_reason` varchar(500) DEFAULT NULL COMMENT ''人工审批说明''',
               'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
