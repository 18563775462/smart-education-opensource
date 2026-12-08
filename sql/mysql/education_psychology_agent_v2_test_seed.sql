-- Agent V2 对话式心理测评联调数据（保留，可重复执行）。
-- 自编校园状态自评，不用于医学诊断；所有分数和分级仅由 Java 服务端计算。

INSERT INTO `edu_psych_scale`
(`id`,`tenant_id`,`school_id`,`scale_name`,`scale_code`,`scale_type`,`applicable_stage`,`description`,
 `estimated_minutes`,`question_count`,`result_rule_json`,`version_no`,`status`,`remark`,`creator`,`updater`,`deleted`)
VALUES
(993100,1,7,'[联调] 校园生活状态自评','AGENTV2-WELLBEING',1,3,
 '帮助学生回顾最近一周的学习、睡眠、情绪与支持感受。结果仅作自我关怀参考，不构成医学诊断。',
 3,5,
 '[{"minScore":0,"maxScore":5,"riskLevel":0,"warning":false,"resultSummary":"近期整体状态相对平稳，可以继续保持规律作息和日常交流。"},{"minScore":6,"maxScore":12,"riskLevel":1,"warning":false,"resultSummary":"近期可能有一些压力，建议关注休息，并与信任的同学或成年人交流。"},{"minScore":13,"maxScore":20,"riskLevel":2,"warning":true,"resultSummary":"近期压力感受较明显，建议尽快联系学校心理老师或信任的成年人获得支持。"}]',
 1,0,'Agent V2 对话式测评联调数据，长期保留','1','1',b'0')
ON DUPLICATE KEY UPDATE `scale_name`=VALUES(`scale_name`),`description`=VALUES(`description`),
 `question_count`=VALUES(`question_count`),`result_rule_json`=VALUES(`result_rule_json`),
 `version_no`=1,`status`=0,`deleted`=b'0';

INSERT INTO `edu_psych_scale_question`
(`id`,`tenant_id`,`school_id`,`scale_id`,`question_no`,`question_title`,`question_type`,`dimension_code`,`required_flag`,`sort`)
VALUES
(993101,1,7,993100,1,'最近一周，我因为学习或校园生活感到紧张。',1,'PRESSURE',b'1',1),
(993102,1,7,993100,2,'最近一周，我入睡困难或睡眠后仍感到疲惫。',1,'SLEEP',b'1',2),
(993103,1,7,993100,3,'最近一周，我感到情绪低落或提不起兴趣。',1,'MOOD',b'1',3),
(993104,1,7,993100,4,'最近一周，我觉得很难集中注意力完成任务。',1,'FOCUS',b'1',4),
(993105,1,7,993100,5,'最近一周，我觉得遇到困难时找不到可以信任的人帮助。',1,'SUPPORT',b'1',5)
ON DUPLICATE KEY UPDATE `question_title`=VALUES(`question_title`),`dimension_code`=VALUES(`dimension_code`),
 `required_flag`=b'1',`sort`=VALUES(`sort`);

INSERT INTO `edu_psych_scale_option`
(`id`,`tenant_id`,`school_id`,`question_id`,`option_label`,`option_content`,`score_value`,`sort`)
SELECT 993110 + q.n * 10 + o.n, 1, 7, 993100 + q.n,
       ELT(o.n,'A','B','C','D','E'), ELT(o.n,'从不','偶尔','有时','经常','几乎每天'), o.n - 1, o.n
FROM (SELECT 1 n UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5) q
CROSS JOIN (SELECT 1 n UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5) o
WHERE 1 = 1
ON DUPLICATE KEY UPDATE `option_content`=VALUES(`option_content`),`score_value`=VALUES(`score_value`),`sort`=VALUES(`sort`);

-- 学生 200101 的 V2 待确认动作接口联调上下文。
INSERT INTO `ai_chat_conversation`
(`id`,`user_id`,`title`,`pinned`,`role_id`,`model_id`,`model`,`system_message`,`temperature`,`max_tokens`,`max_contexts`,
 `creator`,`updater`,`deleted`,`tenant_id`)
VALUES
(993200,200101,'[联调] Agent V2 对话式心理测评',b'0',NULL,3,'deepseek-v4-pro',
 '仅用于 Agent V2 心理测评待确认动作联调',0.2,2048,20,'200101','200101',b'0',1)
ON DUPLICATE KEY UPDATE `user_id`=200101,`title`=VALUES(`title`),`deleted`=b'0',`tenant_id`=1;

INSERT INTO `ai_chat_message`
(`id`,`conversation_id`,`reply_id`,`type`,`user_id`,`role_id`,`model`,`model_id`,`content`,`reasoning_content`,
 `use_context`,`segment_ids`,`web_search_pages`,`attachment_urls`,`creator`,`updater`,`deleted`,`tenant_id`)
VALUES
(993201,993200,NULL,'assistant',200101,NULL,'deepseek-v4-pro',3,
 '已逐题记录你的明确选择。确认后由服务端量表规则计分并保存。','',b'1','',NULL,NULL,
 '200101','200101',b'0',1)
ON DUPLICATE KEY UPDATE `conversation_id`=993200,`user_id`=200101,`type`='assistant',`deleted`=b'0',`tenant_id`=1;
