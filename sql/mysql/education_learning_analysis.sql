-- 考场安排菜单 + 学情分析（适配当前 30000+ 智慧教育动态菜单）
-- MySQL 8+，可重复执行。

SET @exam_parent_id := (SELECT id FROM system_menu WHERE deleted=b'0' AND type=1
  AND (path='exam' OR name='考试成绩') ORDER BY id DESC LIMIT 1);
SET @analysis_parent_id := (SELECT id FROM system_menu WHERE deleted=b'0' AND type=1
  AND (path='analysis' OR name='学情分析') ORDER BY id DESC LIMIT 1);

SET @exam_room_id := COALESCE((SELECT id FROM system_menu WHERE deleted=b'0'
  AND component='education/examRoom/index' LIMIT 1), (SELECT MAX(id) + 1 FROM system_menu));
INSERT INTO system_menu
(id,name,permission,type,sort,parent_id,path,icon,component,component_name,status,visible,keep_alive,always_show,creator,create_time,updater,update_time,deleted)
SELECT @exam_room_id,'考场安排','edu:exam:room:query',2,6,@exam_parent_id,'exam-room','ep:place',
       'education/examRoom/index','EducationExamRoom',0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM system_menu WHERE deleted=b'0' AND component='education/examRoom/index');

SET @analysis_menu_id := COALESCE((SELECT id FROM system_menu WHERE deleted=b'0'
  AND component='edu/analysis/performance/index' LIMIT 1), (SELECT MAX(id) + 1 FROM system_menu));
INSERT INTO system_menu
(id,name,permission,type,sort,parent_id,path,icon,component,component_name,status,visible,keep_alive,always_show,creator,create_time,updater,update_time,deleted)
SELECT @analysis_menu_id,'成绩学情分析','edu:analysis:performance:query',2,0,@analysis_parent_id,
       'performance-analysis','ep:data-analysis','edu/analysis/performance/index','EduLearningPerformanceAnalysis',
       0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM system_menu WHERE deleted=b'0' AND component='edu/analysis/performance/index');

-- 创建考场按钮权限。
SET @room_query_id := COALESCE((SELECT id FROM system_menu WHERE deleted=b'0' AND parent_id=@exam_room_id AND permission='edu:exam:room:query' LIMIT 1),(SELECT MAX(id)+1 FROM system_menu));
INSERT INTO system_menu
(id,name,permission,type,sort,parent_id,path,icon,component,component_name,status,visible,keep_alive,always_show,creator,create_time,updater,update_time,deleted)
SELECT @room_query_id,'Query','edu:exam:room:query',3,1,@exam_room_id,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM system_menu WHERE deleted=b'0' AND parent_id=@exam_room_id AND permission='edu:exam:room:query');
SET @room_create_id := COALESCE((SELECT id FROM system_menu WHERE deleted=b'0' AND parent_id=@exam_room_id AND permission='edu:exam:room:create' LIMIT 1),(SELECT MAX(id)+1 FROM system_menu));
INSERT INTO system_menu
(id,name,permission,type,sort,parent_id,path,icon,component,component_name,status,visible,keep_alive,always_show,creator,create_time,updater,update_time,deleted)
SELECT @room_create_id,'Create','edu:exam:room:create',3,2,@exam_room_id,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM system_menu WHERE deleted=b'0' AND parent_id=@exam_room_id AND permission='edu:exam:room:create');
SET @room_update_id := COALESCE((SELECT id FROM system_menu WHERE deleted=b'0' AND parent_id=@exam_room_id AND permission='edu:exam:room:update' LIMIT 1),(SELECT MAX(id)+1 FROM system_menu));
INSERT INTO system_menu
(id,name,permission,type,sort,parent_id,path,icon,component,component_name,status,visible,keep_alive,always_show,creator,create_time,updater,update_time,deleted)
SELECT @room_update_id,'Update','edu:exam:room:update',3,3,@exam_room_id,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM system_menu WHERE deleted=b'0' AND parent_id=@exam_room_id AND permission='edu:exam:room:update');
SET @room_delete_id := COALESCE((SELECT id FROM system_menu WHERE deleted=b'0' AND parent_id=@exam_room_id AND permission='edu:exam:room:delete' LIMIT 1),(SELECT MAX(id)+1 FROM system_menu));
INSERT INTO system_menu
(id,name,permission,type,sort,parent_id,path,icon,component,component_name,status,visible,keep_alive,always_show,creator,create_time,updater,update_time,deleted)
SELECT @room_delete_id,'Delete','edu:exam:room:delete',3,4,@exam_room_id,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM system_menu WHERE deleted=b'0' AND parent_id=@exam_room_id AND permission='edu:exam:room:delete');
SET @room_generate_id := COALESCE((SELECT id FROM system_menu WHERE deleted=b'0' AND parent_id=@exam_room_id AND permission='edu:exam:room:generate' LIMIT 1),(SELECT MAX(id)+1 FROM system_menu));
INSERT INTO system_menu
(id,name,permission,type,sort,parent_id,path,icon,component,component_name,status,visible,keep_alive,always_show,creator,create_time,updater,update_time,deleted)
SELECT @room_generate_id,'Generate','edu:exam:room:generate',3,5,@exam_room_id,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM system_menu WHERE deleted=b'0' AND parent_id=@exam_room_id AND permission='edu:exam:room:generate');
SET @analysis_query_id := COALESCE((SELECT id FROM system_menu WHERE deleted=b'0' AND parent_id=@analysis_menu_id AND permission='edu:analysis:performance:query' LIMIT 1),(SELECT MAX(id)+1 FROM system_menu));
INSERT INTO system_menu
(id,name,permission,type,sort,parent_id,path,icon,component,component_name,status,visible,keep_alive,always_show,creator,create_time,updater,update_time,deleted)
SELECT @analysis_query_id,'Query','edu:analysis:performance:query',3,1,@analysis_menu_id,'','',NULL,NULL,0,b'1',b'1',b'1','0',NOW(),'0',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM system_menu WHERE deleted=b'0' AND parent_id=@analysis_menu_id AND permission='edu:analysis:performance:query');

-- 拥有考试查询的角色可看到考场，拥有考试创建/更新权限的角色得到对应操作权限。
INSERT INTO system_role_menu(role_id,menu_id,creator,create_time,updater,update_time,deleted,tenant_id)
SELECT DISTINCT rm.role_id, target.menu_id,'0',NOW(),'0',NOW(),b'0',rm.tenant_id
FROM system_role_menu rm JOIN system_menu source ON source.id=rm.menu_id
JOIN (SELECT @exam_room_id menu_id UNION ALL SELECT @room_query_id) target
WHERE rm.deleted=b'0' AND source.deleted=b'0' AND source.permission='edu:exam:exam:query'
AND NOT EXISTS (SELECT 1 FROM system_role_menu x WHERE x.role_id=rm.role_id AND x.menu_id=target.menu_id AND x.deleted=b'0');

INSERT INTO system_role_menu(role_id,menu_id,creator,create_time,updater,update_time,deleted,tenant_id)
SELECT DISTINCT rm.role_id, target.menu_id,'0',NOW(),'0',NOW(),b'0',rm.tenant_id
FROM system_role_menu rm JOIN system_menu source ON source.id=rm.menu_id
JOIN (SELECT @room_create_id menu_id) target
WHERE rm.deleted=b'0' AND source.deleted=b'0' AND source.permission='edu:exam:exam:create'
AND NOT EXISTS (SELECT 1 FROM system_role_menu x WHERE x.role_id=rm.role_id AND x.menu_id=target.menu_id AND x.deleted=b'0');

INSERT INTO system_role_menu(role_id,menu_id,creator,create_time,updater,update_time,deleted,tenant_id)
SELECT DISTINCT rm.role_id, target.menu_id,'0',NOW(),'0',NOW(),b'0',rm.tenant_id
FROM system_role_menu rm JOIN system_menu source ON source.id=rm.menu_id
JOIN (SELECT @room_update_id menu_id UNION ALL SELECT @room_delete_id UNION ALL SELECT @room_generate_id) target
WHERE rm.deleted=b'0' AND source.deleted=b'0' AND source.permission='edu:exam:exam:update'
AND NOT EXISTS (SELECT 1 FROM system_role_menu x WHERE x.role_id=rm.role_id AND x.menu_id=target.menu_id AND x.deleted=b'0');

-- 拥有成绩查询的角色可使用学情分析，实际数据继续由教育数据权限裁剪。
INSERT INTO system_role_menu(role_id,menu_id,creator,create_time,updater,update_time,deleted,tenant_id)
SELECT DISTINCT rm.role_id, target.menu_id,'0',NOW(),'0',NOW(),b'0',rm.tenant_id
FROM system_role_menu rm JOIN system_menu source ON source.id=rm.menu_id
JOIN (SELECT @analysis_menu_id menu_id UNION ALL SELECT @analysis_query_id) target
WHERE rm.deleted=b'0' AND source.deleted=b'0' AND source.permission='edu:exam:score:query'
AND NOT EXISTS (SELECT 1 FROM system_role_menu x WHERE x.role_id=rm.role_id AND x.menu_id=target.menu_id AND x.deleted=b'0');
