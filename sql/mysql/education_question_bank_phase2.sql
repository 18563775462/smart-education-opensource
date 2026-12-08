-- 知识点/题库第二阶段：题目审核字段。可重复执行。
SET @edu_question_phase2_first_run = (
    SELECT IF(COUNT(*) = 0, 1, 0) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_question' AND COLUMN_NAME = 'audit_remark'
);
DROP PROCEDURE IF EXISTS `edu_question_add_column`;
DELIMITER $$
CREATE PROCEDURE `edu_question_add_column`(IN p_column VARCHAR(64), IN p_definition VARCHAR(512))
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'edu_question' AND COLUMN_NAME = p_column) THEN
        SET @ddl = CONCAT('ALTER TABLE `edu_question` ADD COLUMN `', p_column, '` ', p_definition);
        PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
    END IF;
END$$
DELIMITER ;

CALL `edu_question_add_column`('audit_remark', 'varchar(500) DEFAULT NULL COMMENT ''审核意见'' AFTER `audit_status`');
CALL `edu_question_add_column`('auditor_user_id', 'bigint DEFAULT NULL COMMENT ''审核人账号'' AFTER `audit_remark`');
CALL `edu_question_add_column`('audit_time', 'datetime DEFAULT NULL COMMENT ''审核时间'' AFTER `auditor_user_id`');
DROP PROCEDURE IF EXISTS `edu_question_add_column`;

-- 仅首次升级时转换旧枚举：旧 1=通过、2=驳回，新 2=通过、3=驳回。
UPDATE `edu_question`
SET `audit_status` = CASE `audit_status` WHEN 1 THEN 2 WHEN 2 THEN 3 ELSE `audit_status` END
WHERE @edu_question_phase2_first_run = 1 AND `audit_status` IN (1, 2) AND `deleted` = b'0';

ALTER TABLE `edu_question`
    MODIFY `audit_status` tinyint NOT NULL DEFAULT 0 COMMENT '审核：0草稿 1待审核 2通过 3驳回';
