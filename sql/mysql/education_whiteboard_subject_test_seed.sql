-- 白板学科联动与 Agent V2 教材检索联调数据（保留，不删除）
-- 租户 1：七年级北校区，数学/语文/英语各一份教材资料和一块白板。

INSERT INTO ai_knowledge_document
  (knowledge_id, name, url, content, content_length, tokens, segment_max_tokens,
   retrieval_count, status, scope_type, subject_ids, curriculum_grade_ids, semester,
   material_type, textbook_version, volume, unit_name, lesson_name,
   creator, updater, deleted, tenant_id)
SELECT 1, '[白板联调] 七年级数学函数基础', NULL,
       '一次函数可以写成 y=kx+b，其中 k 不等于 0。二次函数 y=ax²+bx+c 的图像是抛物线。函数作图时应先确定定义域、坐标轴、关键点和变化趋势。',
       76, 60, 800, 0, 0, 1, '992131', '992111', 1,
       'TEXTBOOK', '人教版', '七年级上册', '函数入门', '函数与坐标图像',
       '1', '1', b'0', 1
WHERE NOT EXISTS (SELECT 1 FROM ai_knowledge_document
                  WHERE tenant_id=1 AND name='[白板联调] 七年级数学函数基础' AND deleted=b'0');

INSERT INTO ai_knowledge_document
  (knowledge_id, name, url, content, content_length, tokens, segment_max_tokens,
   retrieval_count, status, scope_type, subject_ids, curriculum_grade_ids, semester,
   material_type, textbook_version, volume, unit_name, lesson_name,
   creator, updater, deleted, tenant_id)
SELECT 1, '[白板联调] 《论语》十二章节选', NULL,
       '学而时习之，不亦说乎？有朋自远方来，不亦乐乎？人不知而不愠，不亦君子乎？\n译文：学习了知识并按时温习，不也是很愉快吗？有志同道合的人从远方来，不也是很快乐吗？别人不了解自己却不恼怒，不也是有才德的人吗？',
       123, 92, 800, 0, 0, 1, '992132', '992111', 1,
       'TEXTBOOK', '人教版', '七年级上册', '第二单元', '《论语》十二章',
       '1', '1', b'0', 1
WHERE NOT EXISTS (SELECT 1 FROM ai_knowledge_document
                  WHERE tenant_id=1 AND name='[白板联调] 《论语》十二章节选' AND deleted=b'0');

INSERT INTO ai_knowledge_document
  (knowledge_id, name, url, content, content_length, tokens, segment_max_tokens,
   retrieval_count, status, scope_type, subject_ids, curriculum_grade_ids, semester,
   material_type, textbook_version, volume, unit_name, lesson_name,
   creator, updater, deleted, tenant_id)
SELECT 1, '[白板联调] English Unit 1', NULL,
       'My name is Li Hua. I am a student. I like reading books after school. The sentence “I like reading books” uses like followed by a gerund to express a hobby.',
       151, 48, 800, 0, 0, 1, '992133', '992111', 1,
       'TEXTBOOK', '人教版', '七年级上册', 'Unit 1', 'My name is Li Hua',
       '1', '1', b'0', 1
WHERE NOT EXISTS (SELECT 1 FROM ai_knowledge_document
                  WHERE tenant_id=1 AND name='[白板联调] English Unit 1' AND deleted=b'0');

INSERT INTO ai_knowledge_segment
  (knowledge_id, document_id, content, content_length, vector_id, tokens,
   retrieval_count, status, creator, updater, deleted, tenant_id)
SELECT d.knowledge_id, d.id, d.content, d.content_length, '', d.tokens,
       0, 0, '1', '1', b'0', d.tenant_id
FROM ai_knowledge_document d
WHERE d.tenant_id=1 AND d.deleted=b'0'
  AND d.name IN ('[白板联调] 七年级数学函数基础', '[白板联调] 《论语》十二章节选', '[白板联调] English Unit 1')
  AND NOT EXISTS (SELECT 1 FROM ai_knowledge_segment s
                  WHERE s.tenant_id=d.tenant_id AND s.document_id=d.id AND s.deleted=b'0');

INSERT INTO edu_whiteboard
  (tenant_id, school_id, owner_user_id, semester, grade_id, subject_id, title,
   description, whiteboard_type, page_count, current_page_no, status, version,
   last_saved_time, remark, creator, updater, deleted)
SELECT 1, 7, 1, 1, 992111, s.id, CONCAT('[白板联调] 七年级', s.subject_name),
       'Agent V2 学科知识联动与教材选择联调，保留', 0, 1, 1, 0, 1,
       NOW(), '联调数据，保留', '1', '1', b'0'
FROM edu_subject s
WHERE s.tenant_id=1 AND s.id IN (992131, 992132, 992133) AND s.deleted=b'0'
  AND NOT EXISTS (SELECT 1 FROM edu_whiteboard w
                  WHERE w.tenant_id=1 AND w.subject_id=s.id
                    AND w.title=CONCAT('[白板联调] 七年级', s.subject_name) AND w.deleted=b'0');

INSERT INTO edu_whiteboard_page
  (tenant_id, whiteboard_id, page_no, title, background_type, content_json,
   version, creator, updater, deleted)
SELECT w.tenant_id, w.id, 1, '第 1 页', 1, '[]', 1, '1', '1', b'0'
FROM edu_whiteboard w
WHERE w.tenant_id=1 AND w.title LIKE '[白板联调] 七年级%' AND w.deleted=b'0'
  AND NOT EXISTS (SELECT 1 FROM edu_whiteboard_page p
                  WHERE p.tenant_id=w.tenant_id AND p.whiteboard_id=w.id
                    AND p.page_no=1 AND p.deleted=b'0');

UPDATE edu_whiteboard_page p
JOIN edu_whiteboard w ON w.id=p.whiteboard_id AND w.tenant_id=p.tenant_id AND w.deleted=b'0'
SET p.content_json='[{"id":"math-source-1","type":"text","x":120,"y":100,"width":420,"height":90,"text":"y=x的平方+1","fill":"#1f2937","fontSize":34}]'
WHERE w.tenant_id=1 AND w.title='[白板联调] 七年级数学' AND p.page_no=1
  AND p.content_json='[]' AND p.deleted=b'0';

UPDATE edu_whiteboard_page p
JOIN edu_whiteboard w ON w.id=p.whiteboard_id AND w.tenant_id=p.tenant_id AND w.deleted=b'0'
SET p.content_json='[{"id":"chinese-source-1","type":"text","x":120,"y":100,"width":760,"height":150,"text":"学而时习之，不亦说乎？有朋自远方来，不亦乐乎？","fill":"#1f2937","fontSize":30}]'
WHERE w.tenant_id=1 AND w.title='[白板联调] 七年级语文' AND p.page_no=1
  AND p.content_json='[]' AND p.deleted=b'0';

UPDATE edu_whiteboard_page p
JOIN edu_whiteboard w ON w.id=p.whiteboard_id AND w.tenant_id=p.tenant_id AND w.deleted=b'0'
SET p.content_json='[{"id":"english-source-1","type":"text","x":120,"y":100,"width":760,"height":120,"text":"I like reading books after school.","fill":"#1f2937","fontSize":32}]'
WHERE w.tenant_id=1 AND w.title='[白板联调] 七年级英语' AND p.page_no=1
  AND p.content_json='[]' AND p.deleted=b'0';

-- 第二批学科：道德与法治、信息科技、美术、音乐、体育。
INSERT INTO edu_subject
  (id, tenant_id, school_id, subject_name, subject_code, stage, sort, status,
   remark, creator, updater, deleted)
VALUES
  (992911, 1, 7, '道德与法治', 'ISO-CIVICS', 3, 60, 0, '白板 Agent V2 联调，保留', '1', '1', b'0'),
  (992912, 1, 7, '信息科技', 'ISO-IT', 3, 70, 0, '白板 Agent V2 联调，保留', '1', '1', b'0'),
  (992913, 1, 7, '美术', 'ISO-ART', 3, 80, 0, '白板 Agent V2 联调，保留', '1', '1', b'0'),
  (992914, 1, 7, '音乐', 'ISO-MUSIC', 3, 90, 0, '白板 Agent V2 联调，保留', '1', '1', b'0'),
  (992915, 1, 7, '体育', 'ISO-PE', 3, 100, 0, '白板 Agent V2 联调，保留', '1', '1', b'0')
ON DUPLICATE KEY UPDATE subject_name=VALUES(subject_name), status=VALUES(status), updater='1';

INSERT INTO ai_knowledge_document
  (knowledge_id, name, url, content, content_length, tokens, segment_max_tokens,
   retrieval_count, status, scope_type, subject_ids, curriculum_grade_ids, semester,
   material_type, textbook_version, volume, unit_name, lesson_name,
   creator, updater, deleted, tenant_id)
SELECT 1, CONCAT('[白板联调] 七年级', seed.subject_name, '教学要点'), NULL,
       seed.content, CHAR_LENGTH(seed.content), 80, 800, 0, 0, 1,
       CAST(seed.subject_id AS CHAR), '992111', 1, 'TEXTBOOK', '校本版', '七年级上册',
       '学科基础', seed.lesson_name, '1', '1', b'0', 1
FROM (
  SELECT 992911 subject_id, '道德与法治' subject_name, '网络生活中的权利与义务' lesson_name,
         '分析网络案例时，应区分事实与观点，识别行为主体、权利、义务和规则依据，再评价行为后果；不得凭空补充材料没有提供的事实。' content
  UNION ALL SELECT 992912, '信息科技', '顺序与分支算法',
         '算法讲解应明确输入、处理和输出。条件分支根据布尔条件选择执行路径；调试时检查变量初值、边界条件、缩进和循环终止条件。'
  UNION ALL SELECT 992913, '美术', '构图与色彩',
         '作品赏析可以从构图、色彩、造型、明暗、空间和媒介技法展开。对作者、年代和流派等事实判断必须有教材证据，不能只凭画面猜测。'
  UNION ALL SELECT 992914, '音乐', '节拍与旋律',
         '乐谱分析应识别谱号、调号、拍号、音高、时值、休止符、力度和表情记号，并结合小节组织说明节奏与旋律特点。'
  UNION ALL SELECT 992915, '体育', '动作技术与安全',
         '体育动作分析应按准备、发力、腾空或完成阶段观察身体姿态和发力顺序，指出常见错误并强调热身、场地、器材和保护帮助等安全要求。'
) seed
WHERE NOT EXISTS (
  SELECT 1 FROM ai_knowledge_document d
  WHERE d.tenant_id=1 AND d.name=CONCAT('[白板联调] 七年级', seed.subject_name, '教学要点')
    AND d.deleted=b'0'
);

INSERT INTO ai_knowledge_segment
  (knowledge_id, document_id, content, content_length, vector_id, tokens,
   retrieval_count, status, creator, updater, deleted, tenant_id)
SELECT d.knowledge_id, d.id, d.content, d.content_length, '', d.tokens,
       0, 0, '1', '1', b'0', d.tenant_id
FROM ai_knowledge_document d
WHERE d.tenant_id=1 AND d.deleted=b'0'
  AND d.name IN ('[白板联调] 七年级道德与法治教学要点', '[白板联调] 七年级信息科技教学要点',
                 '[白板联调] 七年级美术教学要点', '[白板联调] 七年级音乐教学要点',
                 '[白板联调] 七年级体育教学要点')
  AND NOT EXISTS (SELECT 1 FROM ai_knowledge_segment s
                  WHERE s.tenant_id=d.tenant_id AND s.document_id=d.id AND s.deleted=b'0');

INSERT INTO edu_whiteboard
  (tenant_id, school_id, owner_user_id, semester, grade_id, subject_id, title,
   description, whiteboard_type, page_count, current_page_no, status, version,
   last_saved_time, remark, creator, updater, deleted)
SELECT 1, 7, 1, 1, 992111, s.id, CONCAT('[白板联调] 七年级', s.subject_name),
       '第二批学科 Agent V2 知识联动联调，保留', 0, 1, 1, 0, 1,
       NOW(), '联调数据，保留', '1', '1', b'0'
FROM edu_subject s
WHERE s.tenant_id=1 AND s.id IN (992911, 992912, 992913, 992914, 992915) AND s.deleted=b'0'
  AND NOT EXISTS (SELECT 1 FROM edu_whiteboard w
                  WHERE w.tenant_id=1 AND w.subject_id=s.id
                    AND w.title=CONCAT('[白板联调] 七年级', s.subject_name) AND w.deleted=b'0');

INSERT INTO edu_whiteboard_page
  (tenant_id, whiteboard_id, page_no, title, background_type, content_json,
   version, creator, updater, deleted)
SELECT w.tenant_id, w.id, 1, '第 1 页', 1, '[]', 1, '1', '1', b'0'
FROM edu_whiteboard w
WHERE w.tenant_id=1 AND w.subject_id IN (992911, 992912, 992913, 992914, 992915)
  AND w.deleted=b'0'
  AND NOT EXISTS (SELECT 1 FROM edu_whiteboard_page p
                  WHERE p.tenant_id=w.tenant_id AND p.whiteboard_id=w.id
                    AND p.page_no=1 AND p.deleted=b'0');

UPDATE edu_whiteboard_page p JOIN edu_whiteboard w ON w.id=p.whiteboard_id AND w.deleted=b'0'
SET p.content_json='[{"id":"civics-source-1","type":"text","x":120,"y":100,"width":900,"height":180,"text":"小明未经同学同意，将包含同学姓名和照片的视频发布到公共网络。请分析其中涉及的权利、义务和正确做法。","fill":"#1f2937","fontSize":30}]'
WHERE w.tenant_id=1 AND w.subject_id=992911 AND p.page_no=1 AND p.content_json='[]' AND p.deleted=b'0';

UPDATE edu_whiteboard_page p JOIN edu_whiteboard w ON w.id=p.whiteboard_id AND w.deleted=b'0'
SET p.content_json=JSON_ARRAY(JSON_OBJECT(
  'id', 'it-source-1', 'type', 'text', 'x', 120, 'y', 100, 'width', 900, 'height', 260,
  'text', 'score = 86\nif score >= 60:\n    print("通过")\nelse:\n    print("继续努力")',
  'fill', '#1f2937', 'fontSize', 30, 'fontFamily', 'monospace'))
WHERE w.tenant_id=1 AND w.subject_id=992912 AND p.page_no=1
  AND (p.content_json='[]' OR JSON_VALID(p.content_json)=0) AND p.deleted=b'0';

UPDATE edu_whiteboard_page p JOIN edu_whiteboard w ON w.id=p.whiteboard_id AND w.deleted=b'0'
SET p.content_json='[{"id":"art-sky","type":"rect","x":160,"y":100,"width":760,"height":430,"fill":"#bfdbfe","stroke":"#60a5fa","strokeWidth":2},{"id":"art-sun","type":"ellipse","x":760,"y":190,"radiusX":70,"radiusY":70,"fill":"#fbbf24","stroke":"#f59e0b","strokeWidth":3},{"id":"art-mountain","type":"line","x":160,"y":250,"points":[0,260,220,20,380,210,520,70,760,260],"stroke":"#166534","strokeWidth":18},{"id":"art-title","type":"text","x":180,"y":560,"width":720,"height":70,"text":"冷暖色与三角形构图练习","fill":"#1f2937","fontSize":34}]'
WHERE w.tenant_id=1 AND w.subject_id=992913 AND p.page_no=1 AND p.content_json='[]' AND p.deleted=b'0';

UPDATE edu_whiteboard_page p JOIN edu_whiteboard w ON w.id=p.whiteboard_id AND w.deleted=b'0'
SET p.content_json=JSON_ARRAY(JSON_OBJECT(
  'id', 'music-source-1', 'type', 'text', 'x', 120, 'y', 100, 'width', 1050, 'height', 230,
  'text', '高音谱号  C大调  4/4\n| 1  2  3  4 | 5  -  5  - | 6  5  4  3 | 2  -  1  - |\n请识别节拍、音高走向和节奏特点。',
  'fill', '#1f2937', 'fontSize', 34))
WHERE w.tenant_id=1 AND w.subject_id=992914 AND p.page_no=1
  AND (p.content_json='[]' OR JSON_VALID(p.content_json)=0) AND p.deleted=b'0';

UPDATE edu_whiteboard_page p JOIN edu_whiteboard w ON w.id=p.whiteboard_id AND w.deleted=b'0'
SET p.content_json='[{"id":"pe-head","type":"ellipse","x":500,"y":150,"radiusX":45,"radiusY":45,"fill":"transparent","stroke":"#1d4ed8","strokeWidth":8},{"id":"pe-body","type":"line","x":500,"y":195,"points":[0,0,0,220],"stroke":"#1d4ed8","strokeWidth":10},{"id":"pe-arm","type":"line","x":500,"y":245,"points":[0,0,-150,70,0,25,160,-65],"stroke":"#1d4ed8","strokeWidth":10},{"id":"pe-leg-left","type":"line","x":500,"y":415,"points":[0,0,-120,180],"stroke":"#1d4ed8","strokeWidth":10},{"id":"pe-leg-right","type":"line","x":500,"y":415,"points":[0,0,170,105],"stroke":"#1d4ed8","strokeWidth":10},{"id":"pe-title","type":"text","x":250,"y":650,"width":700,"height":80,"text":"立定跳远起跳动作示意","fill":"#1f2937","fontSize":38}]'
WHERE w.tenant_id=1 AND w.subject_id=992915 AND p.page_no=1 AND p.content_json='[]' AND p.deleted=b'0';
