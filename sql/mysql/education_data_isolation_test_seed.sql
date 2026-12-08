-- 智慧教育数据隔离联调数据（保留数据，可重复执行）
-- 登录密码统一为：123456
-- 主测试租户：1（芋道源码）；跨租户诱饵：122（测试租户）

SET NAMES utf8mb4;
SET @pwd = '$2y$04$o5MKd1NGVnqEk4VEePbEx.CNlUUBAMHL09P6Cz/PS.yX7J5uQs9EK';

-- 1. 角色：学校管理员沿用 30002，另建学科管理员、校区管理员、教师、学生、家长角色。
INSERT INTO system_role
    (id, name, code, sort, data_scope, data_scope_dept_ids, status, type, remark, creator, updater, deleted, tenant_id)
VALUES
    (31001, '[隔离测试] 数学学科管理员', 'edu_test_math_admin', 81, 2, '', 0, 2, '仅管理数学学科全部年级', '1', '1', b'0', 1),
    (31002, '[隔离测试] 北校区管理员', 'edu_test_north_campus_admin', 82, 2, '', 0, 2, '仅管理北校区', '1', '1', b'0', 1),
    (31003, '[隔离测试] 任课教师', 'edu_test_teacher', 83, 2, '', 0, 2, '按本人任教班级和学科隔离', '1', '1', b'0', 1),
    (31004, '[隔离测试] 学生', 'edu_test_student', 84, 2, '', 0, 2, '仅本人数据且无后台教育菜单', '1', '1', b'0', 1),
    (31005, '[隔离测试] 家长', 'edu_test_parent', 85, 2, '', 0, 2, '仅子女数据且无后台教育菜单', '1', '1', b'0', 1),
    (31103, '[隔离测试] 跨租户教师', 'edu_test_cross_teacher', 83, 2, '', 0, 2, '测试租户内按任教关系隔离', '113', '113', b'0', 122)
ON DUPLICATE KEY UPDATE name = VALUES(name), code = VALUES(code), status = 0,
    remark = VALUES(remark), deleted = b'0', tenant_id = VALUES(tenant_id);

-- 学科、校区管理员和教师复用教师菜单权限；学生、家长不授予后台菜单。
INSERT INTO system_role_menu (role_id, menu_id, creator, updater, deleted, tenant_id)
SELECT target.role_id, source.menu_id, '1', '1', b'0', target.tenant_id
FROM system_role_menu source
JOIN (
    SELECT 31001 role_id, 1 tenant_id UNION ALL
    SELECT 31002, 1 UNION ALL
    SELECT 31003, 1 UNION ALL
    SELECT 31103, 122
) target
WHERE source.role_id = 30003 AND source.deleted = b'0'
  AND NOT EXISTS (
    SELECT 1 FROM system_role_menu existed
    WHERE existed.role_id = target.role_id AND existed.menu_id = source.menu_id AND existed.deleted = b'0'
  );

-- 数学学科管理员补充学校公共题库维护权限。
INSERT INTO system_role_menu (role_id, menu_id, creator, updater, deleted, tenant_id)
SELECT 31001, id, '1', '1', b'0', 1 FROM system_menu
WHERE permission = 'edu:analysis:question-bank:public-maintain' AND deleted = b'0'
  AND NOT EXISTS (SELECT 1 FROM system_role_menu WHERE role_id = 31001 AND menu_id = system_menu.id AND deleted = b'0');

INSERT INTO edu_role_data_scope
    (role_id, scope_type, campus_id, grade_id, class_id, subject_id, creator, updater, deleted, tenant_id)
SELECT * FROM (
    SELECT 31001 role_id, 7 scope_type, NULL campus_id, NULL grade_id, NULL class_id, 992131 subject_id, '1' creator, '1' updater, b'0' deleted, 1 tenant_id
    UNION ALL SELECT 31002, 2, 992101, NULL, NULL, NULL, '1', '1', b'0', 1
    UNION ALL SELECT 31003, 5, NULL, NULL, NULL, NULL, '1', '1', b'0', 1
    UNION ALL SELECT 31004, 6, NULL, NULL, NULL, NULL, '1', '1', b'0', 1
    UNION ALL SELECT 31005, 6, NULL, NULL, NULL, NULL, '1', '1', b'0', 1
    UNION ALL SELECT 31103, 5, NULL, NULL, NULL, NULL, '113', '113', b'0', 122
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM edu_role_data_scope scope
    WHERE scope.role_id = seed.role_id AND scope.scope_type = seed.scope_type
      AND scope.tenant_id = seed.tenant_id AND scope.deleted = b'0'
);

-- 2. 主租户组织结构：两个校区、两个年级、四个班级、三个学科。
INSERT INTO edu_campus
    (id, tenant_id, school_id, campus_name, campus_code, address, status, remark, creator, updater, deleted)
VALUES
    (992101, 1, 7, '[隔离测试] 北校区', 'ISO-NORTH', '测试路1号', 0, '数据隔离联调，保留', '1', '1', b'0'),
    (992102, 1, 7, '[隔离测试] 南校区', 'ISO-SOUTH', '测试路2号', 0, '数据隔离联调，保留', '1', '1', b'0')
ON DUPLICATE KEY UPDATE campus_name=VALUES(campus_name), status=0, deleted=b'0';

INSERT INTO edu_grade
    (id, tenant_id, school_id, campus_id, grade_name, grade_code, stage, entry_year, graduate_year, status, remark, creator, updater, deleted)
VALUES
    (992111, 1, 7, 992101, '[隔离测试] 七年级北校区', 'ISO-G7-N', 3, 2026, 2029, 0, '数据隔离联调，保留', '1', '1', b'0'),
    (992112, 1, 7, 992102, '[隔离测试] 七年级南校区', 'ISO-G7-S', 3, 2026, 2029, 0, '数据隔离联调，保留', '1', '1', b'0')
ON DUPLICATE KEY UPDATE grade_name=VALUES(grade_name), campus_id=VALUES(campus_id), status=0, deleted=b'0';

INSERT INTO edu_subject
    (id, tenant_id, school_id, subject_name, subject_code, stage, sort, status, remark, creator, updater, deleted)
VALUES
    (992131, 1, 7, '数学', 'ISO-MATH', 3, 10, 0, '数据隔离联调，保留', '1', '1', b'0'),
    (992132, 1, 7, '语文', 'ISO-CHINESE', 3, 20, 0, '数据隔离联调，保留', '1', '1', b'0'),
    (992133, 1, 7, '英语', 'ISO-ENGLISH', 3, 30, 0, '数据隔离联调，保留', '1', '1', b'0')
ON DUPLICATE KEY UPDATE subject_name=VALUES(subject_name), status=0, deleted=b'0';

INSERT INTO edu_class
    (id, tenant_id, school_id, campus_id, grade_id, class_name, class_code, class_no, head_teacher_id, classroom_name, student_count, status, remark, creator, updater, deleted)
VALUES
    (992121, 1, 7, 992101, 992111, '[隔离测试] 北校七年级1班', 'ISO-N-G7-C1', 1, 992141, '北A101', 3, 0, '数据隔离联调，保留', '1', '1', b'0'),
    (992122, 1, 7, 992101, 992111, '[隔离测试] 北校七年级2班', 'ISO-N-G7-C2', 2, 992142, '北A102', 3, 0, '数据隔离联调，保留', '1', '1', b'0'),
    (992123, 1, 7, 992102, 992112, '[隔离测试] 南校七年级1班', 'ISO-S-G7-C1', 1, 992144, '南B101', 3, 0, '数据隔离联调，保留', '1', '1', b'0'),
    (992124, 1, 7, 992102, 992112, '[隔离测试] 南校七年级2班', 'ISO-S-G7-C2', 2, 992146, '南B102', 3, 0, '数据隔离联调，保留', '1', '1', b'0')
ON DUPLICATE KEY UPDATE class_name=VALUES(class_name), campus_id=VALUES(campus_id), grade_id=VALUES(grade_id),
    head_teacher_id=VALUES(head_teacher_id), student_count=3, status=0, deleted=b'0';

-- 3. 登录账号。主租户 1 个学校管理员、1 个学科管理员、1 个校区管理员、6 个教师、12 个学生、2 个家长。
INSERT INTO system_users
    (id, username, password, nickname, remark, dept_id, post_ids, email, mobile, sex, avatar, status, creator, updater, deleted, tenant_id)
VALUES
    (200001, 'eduadmin01', @pwd, '隔离测试学校管理员', '全校范围测试账号，密码123456', NULL, '', '', '', 0, '', 0, '1', '1', b'0', 1),
    (200002, 'edumathmgr', @pwd, '隔离测试数学管理员', '数学全部年级范围，密码123456', NULL, '', '', '', 0, '', 0, '1', '1', b'0', 1),
    (200003, 'educampusn', @pwd, '隔离测试北校区管理员', '仅北校区范围，密码123456', NULL, '', '', '', 0, '', 0, '1', '1', b'0', 1),
    (200011, 'edutmathn1', @pwd, '北校1班数学教师', '仅北校1班数学，密码123456', NULL, '', '', '13900000003', 1, '', 0, '1', '1', b'0', 1),
    (200012, 'demo_math_teacher', @pwd, '北校2班数学教师', '仅北校2班数学，密码123456', NULL, '', '', '13900000004', 2, '', 0, '1', '1', b'0', 1),
    (200013, 'edutchinesen', @pwd, '北校语文教师', '北校两个班语文，密码123456', NULL, '', '', '13900000005', 2, '', 0, '1', '1', b'0', 1),
    (200014, 'edutmaths', @pwd, '南校数学教师', '南校两个班数学，密码123456', NULL, '', '', '13900000006', 1, '', 0, '1', '1', b'0', 1),
    (200015, 'edutenglishs1', @pwd, '南校1班英语教师', '仅南校1班英语，密码123456', NULL, '', '', '13900000007', 1, '', 0, '1', '1', b'0', 1),
    (200016, 'edutenglishs2', @pwd, '南校2班英语教师', '仅南校2班英语，密码123456', NULL, '', '', '13900000008', 2, '', 0, '1', '1', b'0', 1),
    (200101, 'demo_student', @pwd, '北一班学生01', '学生自有数据测试，密码123456', NULL, '', '', '', 1, '', 0, '1', '1', b'0', 1),
    (200102, 'edusn02', @pwd, '北一班学生02', '学生自有数据测试，密码123456', NULL, '', '', '', 2, '', 0, '1', '1', b'0', 1),
    (200103, 'edusn03', @pwd, '北一班学生03', '学生自有数据测试，密码123456', NULL, '', '', '', 1, '', 0, '1', '1', b'0', 1),
    (200104, 'edusn04', @pwd, '北二班学生04', '学生自有数据测试，密码123456', NULL, '', '', '', 2, '', 0, '1', '1', b'0', 1),
    (200105, 'edusn05', @pwd, '北二班学生05', '学生自有数据测试，密码123456', NULL, '', '', '', 1, '', 0, '1', '1', b'0', 1),
    (200106, 'edusn06', @pwd, '北二班学生06', '学生自有数据测试，密码123456', NULL, '', '', '', 2, '', 0, '1', '1', b'0', 1),
    (200107, 'eduss01', @pwd, '南一班学生01', '学生自有数据测试，密码123456', NULL, '', '', '', 1, '', 0, '1', '1', b'0', 1),
    (200108, 'eduss02', @pwd, '南一班学生02', '学生自有数据测试，密码123456', NULL, '', '', '', 2, '', 0, '1', '1', b'0', 1),
    (200109, 'eduss03', @pwd, '南一班学生03', '学生自有数据测试，密码123456', NULL, '', '', '', 1, '', 0, '1', '1', b'0', 1),
    (200110, 'eduss04', @pwd, '南二班学生04', '学生自有数据测试，密码123456', NULL, '', '', '', 2, '', 0, '1', '1', b'0', 1),
    (200111, 'eduss05', @pwd, '南二班学生05', '学生自有数据测试，密码123456', NULL, '', '', '', 1, '', 0, '1', '1', b'0', 1),
    (200112, 'eduss06', @pwd, '南二班学生06', '学生自有数据测试，密码123456', NULL, '', '', '', 2, '', 0, '1', '1', b'0', 1),
    (200201, 'demo_parent', @pwd, '北校学生家长', '仅绑定学生01，密码123456', NULL, '', '', '13800000001', 1, '', 0, '1', '1', b'0', 1),
    (200202, 'eduparent02', @pwd, '南校学生家长', '仅绑定学生01，密码123456', NULL, '', '', '13800000002', 2, '', 0, '1', '1', b'0', 1)
ON DUPLICATE KEY UPDATE password=@pwd, nickname=VALUES(nickname), remark=VALUES(remark), status=0, deleted=b'0', tenant_id=VALUES(tenant_id);

INSERT INTO system_user_role (user_id, role_id, creator, updater, deleted, tenant_id)
SELECT * FROM (
    SELECT 200001 user_id, 30002 role_id, '1' creator, '1' updater, b'0' deleted, 1 tenant_id
    UNION ALL SELECT 200002, 31001, '1', '1', b'0', 1
    UNION ALL SELECT 200003, 31002, '1', '1', b'0', 1
    UNION ALL SELECT 200011, 31003, '1', '1', b'0', 1
    UNION ALL SELECT 200012, 31003, '1', '1', b'0', 1
    UNION ALL SELECT 200013, 31003, '1', '1', b'0', 1
    UNION ALL SELECT 200014, 31003, '1', '1', b'0', 1
    UNION ALL SELECT 200015, 31003, '1', '1', b'0', 1
    UNION ALL SELECT 200016, 31003, '1', '1', b'0', 1
    UNION ALL SELECT 200101, 31004, '1', '1', b'0', 1
    UNION ALL SELECT 200102, 31004, '1', '1', b'0', 1
    UNION ALL SELECT 200103, 31004, '1', '1', b'0', 1
    UNION ALL SELECT 200104, 31004, '1', '1', b'0', 1
    UNION ALL SELECT 200105, 31004, '1', '1', b'0', 1
    UNION ALL SELECT 200106, 31004, '1', '1', b'0', 1
    UNION ALL SELECT 200107, 31004, '1', '1', b'0', 1
    UNION ALL SELECT 200108, 31004, '1', '1', b'0', 1
    UNION ALL SELECT 200109, 31004, '1', '1', b'0', 1
    UNION ALL SELECT 200110, 31004, '1', '1', b'0', 1
    UNION ALL SELECT 200111, 31004, '1', '1', b'0', 1
    UNION ALL SELECT 200112, 31004, '1', '1', b'0', 1
    UNION ALL SELECT 200201, 31005, '1', '1', b'0', 1
    UNION ALL SELECT 200202, 31005, '1', '1', b'0', 1
) seed
WHERE NOT EXISTS (SELECT 1 FROM system_user_role rel WHERE rel.user_id=seed.user_id AND rel.role_id=seed.role_id AND rel.deleted=b'0');

INSERT INTO edu_teacher_profile
    (id, tenant_id, school_id, employee_id, user_id, teacher_no, teacher_name, gender, mobile, id_card_no, campus_id, title_level, teacher_type, entry_date, status, remark, creator, updater, deleted)
VALUES
    (992141, 1, 7, NULL, 200011, 'ISO-T-N-M01', '北校1班数学教师', 1, '13900000003', '', 992101, '一级教师', 1, '2024-09-01', 0, '数据隔离联调，保留', '1', '1', b'0'),
    (992142, 1, 7, NULL, 200012, 'ISO-T-N-M02', '北校2班数学教师', 2, '13900000004', '', 992101, '一级教师', 1, '2023-09-01', 0, '数据隔离联调，保留', '1', '1', b'0'),
    (992143, 1, 7, NULL, 200013, 'ISO-T-N-C01', '北校语文教师', 2, '13900000005', '', 992101, '高级教师', 1, '2020-09-01', 0, '数据隔离联调，保留', '1', '1', b'0'),
    (992144, 1, 7, NULL, 200014, 'ISO-T-S-M01', '南校数学教师', 1, '13900000006', '', 992102, '高级教师', 1, '2019-09-01', 0, '数据隔离联调，保留', '1', '1', b'0'),
    (992145, 1, 7, NULL, 200015, 'ISO-T-S-E01', '南校1班英语教师', 1, '13900000007', '', 992102, '二级教师', 1, '2025-09-01', 0, '数据隔离联调，保留', '1', '1', b'0'),
    (992146, 1, 7, NULL, 200016, 'ISO-T-S-E02', '南校2班英语教师', 2, '13900000008', '', 992102, '一级教师', 1, '2022-09-01', 0, '数据隔离联调，保留', '1', '1', b'0')
ON DUPLICATE KEY UPDATE user_id=VALUES(user_id), teacher_name=VALUES(teacher_name), campus_id=VALUES(campus_id), status=0, deleted=b'0';

INSERT INTO edu_student_profile
    (id, tenant_id, school_id, user_id, student_no, student_name, gender, birthday, mobile, id_card_no, campus_id, grade_id, class_id, seat_no, boarding_flag, enrollment_status, status, remark, creator, updater, deleted)
VALUES
    (992201,1,7,200101,'ISO-N1-01','北一班学生01',1,'2013-03-01','','',992101,992111,992121,'01',b'0',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992202,1,7,200102,'ISO-N1-02','北一班学生02',2,'2013-04-02','','',992101,992111,992121,'02',b'0',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992203,1,7,200103,'ISO-N1-03','北一班学生03',1,'2013-05-03','','',992101,992111,992121,'03',b'0',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992204,1,7,200104,'ISO-N2-04','北二班学生04',2,'2013-06-04','','',992101,992111,992122,'01',b'0',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992205,1,7,200105,'ISO-N2-05','北二班学生05',1,'2013-07-05','','',992101,992111,992122,'02',b'0',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992206,1,7,200106,'ISO-N2-06','北二班学生06',2,'2013-08-06','','',992101,992111,992122,'03',b'0',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992207,1,7,200107,'ISO-S1-01','南一班学生01',1,'2013-03-07','','',992102,992112,992123,'01',b'0',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992208,1,7,200108,'ISO-S1-02','南一班学生02',2,'2013-04-08','','',992102,992112,992123,'02',b'0',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992209,1,7,200109,'ISO-S1-03','南一班学生03',1,'2013-05-09','','',992102,992112,992123,'03',b'0',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992210,1,7,200110,'ISO-S2-04','南二班学生04',2,'2013-06-10','','',992102,992112,992124,'01',b'0',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992211,1,7,200111,'ISO-S2-05','南二班学生05',1,'2013-07-11','','',992102,992112,992124,'02',b'0',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992212,1,7,200112,'ISO-S2-06','南二班学生06',2,'2013-08-12','','',992102,992112,992124,'03',b'0',1,0,'数据隔离联调，保留','1','1',b'0')
ON DUPLICATE KEY UPDATE user_id=VALUES(user_id), student_name=VALUES(student_name), campus_id=VALUES(campus_id),
    grade_id=VALUES(grade_id), class_id=VALUES(class_id), status=0, deleted=b'0';

INSERT INTO edu_parent_profile
    (id, tenant_id, school_id, user_id, parent_name, mobile, id_card_no, relation_type, status, remark, creator, updater, deleted)
VALUES
    (992221,1,7,200201,'北一班学生01家长','13800000001','',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992222,1,7,200202,'南一班学生01家长','13800000002','',1,0,'数据隔离联调，保留','1','1',b'0')
ON DUPLICATE KEY UPDATE user_id=VALUES(user_id), parent_name=VALUES(parent_name), status=0, deleted=b'0';

INSERT INTO edu_student_guardian
    (id, tenant_id, school_id, student_id, parent_id, relation_type, primary_flag, bind_status, remark, creator, updater, deleted)
VALUES
    (992231,1,7,992201,992221,1,b'1',1,'数据隔离联调，保留','1','1',b'0'),
    (992232,1,7,992207,992222,1,b'1',1,'数据隔离联调，保留','1','1',b'0')
ON DUPLICATE KEY UPDATE parent_id=VALUES(parent_id), bind_status=1, deleted=b'0';

INSERT INTO edu_class_teacher_rel
    (id, tenant_id, school_id, class_id, teacher_id, subject_id, role_type, main_flag, start_date, end_date, status, remark, creator, updater, deleted)
VALUES
    (992251,1,7,992121,992141,992131,1,b'1','2026-09-01','2027-07-15',0,'仅北1班数学','1','1',b'0'),
    (992252,1,7,992122,992142,992131,1,b'1','2026-09-01','2027-07-15',0,'仅北2班数学','1','1',b'0'),
    (992253,1,7,992121,992143,992132,1,b'1','2026-09-01','2027-07-15',0,'北1班语文','1','1',b'0'),
    (992254,1,7,992122,992143,992132,1,b'1','2026-09-01','2027-07-15',0,'北2班语文','1','1',b'0'),
    (992255,1,7,992123,992144,992131,1,b'1','2026-09-01','2027-07-15',0,'南1班数学','1','1',b'0'),
    (992256,1,7,992124,992144,992131,1,b'1','2026-09-01','2027-07-15',0,'南2班数学','1','1',b'0'),
    (992257,1,7,992123,992145,992133,1,b'1','2026-09-01','2027-07-15',0,'仅南1班英语','1','1',b'0'),
    (992258,1,7,992124,992146,992133,1,b'1','2026-09-01','2027-07-15',0,'仅南2班英语','1','1',b'0')
ON DUPLICATE KEY UPDATE teacher_id=VALUES(teacher_id), subject_id=VALUES(subject_id), status=0, deleted=b'0';

-- 4. 两次考试、三个学科，共 8 个考试记录和 48 条成绩。
INSERT INTO edu_exam
    (id, tenant_id, school_id, semester_id, exam_name, exam_type, grade_id, class_id, subject_id, start_date, end_date, publish_status, archive_status, remark, creator, updater, deleted)
VALUES
    (992301,1,7,1,'[隔离测试] 9月北校数学月考',1,992111,NULL,992131,'2026-09-20','2026-09-20',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992302,1,7,1,'[隔离测试] 9月北校语文月考',1,992111,NULL,992132,'2026-09-21','2026-09-21',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992303,1,7,1,'[隔离测试] 10月北校数学月考',1,992111,NULL,992131,'2026-10-20','2026-10-20',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992304,1,7,1,'[隔离测试] 10月北校语文月考',1,992111,NULL,992132,'2026-10-21','2026-10-21',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992305,1,7,1,'[隔离测试] 9月南校数学月考',1,992112,NULL,992131,'2026-09-20','2026-09-20',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992306,1,7,1,'[隔离测试] 9月南校英语月考',1,992112,NULL,992133,'2026-09-21','2026-09-21',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992307,1,7,1,'[隔离测试] 10月南校数学月考',1,992112,NULL,992131,'2026-10-20','2026-10-20',1,0,'数据隔离联调，保留','1','1',b'0'),
    (992308,1,7,1,'[隔离测试] 10月南校英语月考',1,992112,NULL,992133,'2026-10-21','2026-10-21',1,0,'数据隔离联调，保留','1','1',b'0')
ON DUPLICATE KEY UPDATE exam_name=VALUES(exam_name), grade_id=VALUES(grade_id), subject_id=VALUES(subject_id), publish_status=1, deleted=b'0';

INSERT INTO edu_exam_subject
    (id, tenant_id, school_id, exam_id, subject_id, full_score, pass_score, weight, sort, remark, creator, updater, deleted)
VALUES
    (992401,1,7,992301,992131,100,60,1,1,'隔离测试','1','1',b'0'),
    (992402,1,7,992302,992132,100,60,1,1,'隔离测试','1','1',b'0'),
    (992403,1,7,992303,992131,100,60,1,1,'隔离测试','1','1',b'0'),
    (992404,1,7,992304,992132,100,60,1,1,'隔离测试','1','1',b'0'),
    (992405,1,7,992305,992131,100,60,1,1,'隔离测试','1','1',b'0'),
    (992406,1,7,992306,992133,100,60,1,1,'隔离测试','1','1',b'0'),
    (992407,1,7,992307,992131,100,60,1,1,'隔离测试','1','1',b'0'),
    (992408,1,7,992308,992133,100,60,1,1,'隔离测试','1','1',b'0')
ON DUPLICATE KEY UPDATE subject_id=VALUES(subject_id), full_score=100, pass_score=60, deleted=b'0';

INSERT INTO edu_exam_score
    (tenant_id, school_id, exam_id, exam_subject_id, student_id, grade_id, class_id, subject_id,
     objective_score, subjective_score, final_score, review_status, review_user_id, absent_flag, remark, creator, updater, deleted)
SELECT 1, 7, exam.id, exam.subject_record_id, student.id, student.grade_id, student.class_id, exam.subject_id,
       38 + MOD(student.id + exam.id, 13), 34 + MOD(student.id * 2 + exam.id, 15),
       72 + MOD(student.id * 3 + exam.id, 27), 0, 0, b'0', '数据隔离联调，保留', '1', '1', b'0'
FROM edu_student_profile student
JOIN (
    SELECT 992301 id, 992401 subject_record_id, 992111 grade_id, 992131 subject_id UNION ALL
    SELECT 992302, 992402, 992111, 992132 UNION ALL
    SELECT 992303, 992403, 992111, 992131 UNION ALL
    SELECT 992304, 992404, 992111, 992132 UNION ALL
    SELECT 992305, 992405, 992112, 992131 UNION ALL
    SELECT 992306, 992406, 992112, 992133 UNION ALL
    SELECT 992307, 992407, 992112, 992131 UNION ALL
    SELECT 992308, 992408, 992112, 992133
) exam ON exam.grade_id = student.grade_id
WHERE student.id BETWEEN 992201 AND 992212 AND student.deleted=b'0'
ON DUPLICATE KEY UPDATE final_score=VALUES(final_score), objective_score=VALUES(objective_score),
    subjective_score=VALUES(subjective_score), class_id=VALUES(class_id), grade_id=VALUES(grade_id), deleted=b'0';

-- 班级排名与年级排名快照（按单科考试生成）。
INSERT INTO edu_exam_rank_snapshot
    (tenant_id, school_id, exam_id, student_id, grade_id, class_id, subject_id, rank_scope, rank_type,
     rank_no, participant_count, score_value, snapshot_time, creator, updater, deleted)
SELECT ranked.tenant_id, ranked.school_id, ranked.exam_id, ranked.student_id, ranked.grade_id, ranked.class_id,
       ranked.subject_id, 1, 1, ranked.rank_no, ranked.participant_count, ranked.final_score, NOW(), '1', '1', b'0'
FROM (
    SELECT score.*, RANK() OVER (PARTITION BY exam_id, class_id, subject_id ORDER BY final_score DESC) rank_no,
           COUNT(*) OVER (PARTITION BY exam_id, class_id, subject_id) participant_count
    FROM edu_exam_score score WHERE exam_id BETWEEN 992301 AND 992308 AND deleted=b'0'
) ranked
WHERE NOT EXISTS (
    SELECT 1 FROM edu_exam_rank_snapshot snapshot WHERE snapshot.exam_id=ranked.exam_id
      AND snapshot.student_id=ranked.student_id AND snapshot.subject_id=ranked.subject_id
      AND snapshot.rank_scope=1 AND snapshot.rank_type=1 AND snapshot.deleted=b'0'
);

INSERT INTO edu_exam_rank_snapshot
    (tenant_id, school_id, exam_id, student_id, grade_id, class_id, subject_id, rank_scope, rank_type,
     rank_no, participant_count, score_value, snapshot_time, creator, updater, deleted)
SELECT ranked.tenant_id, ranked.school_id, ranked.exam_id, ranked.student_id, ranked.grade_id, ranked.class_id,
       ranked.subject_id, 2, 1, ranked.rank_no, ranked.participant_count, ranked.final_score, NOW(), '1', '1', b'0'
FROM (
    SELECT score.*, RANK() OVER (PARTITION BY exam_id, grade_id, subject_id ORDER BY final_score DESC) rank_no,
           COUNT(*) OVER (PARTITION BY exam_id, grade_id, subject_id) participant_count
    FROM edu_exam_score score WHERE exam_id BETWEEN 992301 AND 992308 AND deleted=b'0'
) ranked
WHERE NOT EXISTS (
    SELECT 1 FROM edu_exam_rank_snapshot snapshot WHERE snapshot.exam_id=ranked.exam_id
      AND snapshot.student_id=ranked.student_id AND snapshot.subject_id=ranked.subject_id
      AND snapshot.rank_scope=2 AND snapshot.rank_type=1 AND snapshot.deleted=b'0'
);

-- 5. 跨租户诱饵：测试租户 122 下另建学校、账号、教师、学生和一条成绩。
-- 原测试租户已过期，续期到联调周期后，保证跨租户账号可以真实登录验证。
-- 给跨租户账号配置独立测试套餐。若套餐不含教育菜单，租户套餐拦截器会在
-- 数据权限规则执行前返回 404，无法验证真正的跨租户边界。
INSERT INTO system_tenant_package
    (id, name, status, remark, menu_ids, creator, updater, deleted)
SELECT 992900, '[隔离测试] 教育权限套餐', 0, '跨租户数据权限验证，保留',
       CAST(JSON_ARRAYAGG(menu_id) AS CHAR), '1', '1', b'0'
FROM system_role_menu
WHERE role_id=31103 AND deleted=b'0'
ON DUPLICATE KEY UPDATE status=0, remark=VALUES(remark), menu_ids=VALUES(menu_ids), deleted=b'0';

UPDATE system_tenant
SET expire_time=GREATEST(expire_time, '2027-12-31 23:59:59'), status=0, package_id=992900, updater='1'
WHERE id=122;
INSERT INTO edu_school
    (id, tenant_id, bureau_id, school_name, school_code, school_type, school_stage, principal_name, contact_phone,
     address, running_status, student_count, teacher_count, class_count, status, remark, creator, updater, deleted)
VALUES (992901,122,0,'[隔离测试] 跨租户学校','ISO-T122-SCHOOL',1,3,'测试校长','','',1,1,1,1,1,'跨租户诱饵，保留','113','113',b'0')
ON DUPLICATE KEY UPDATE school_name=VALUES(school_name), status=1, deleted=b'0';
INSERT INTO edu_campus (id,tenant_id,school_id,campus_name,campus_code,address,status,remark,creator,updater,deleted)
VALUES (992902,122,992901,'[隔离测试] 租户122校区','ISO-T122-CAMPUS','',0,'跨租户诱饵','113','113',b'0')
ON DUPLICATE KEY UPDATE campus_name=VALUES(campus_name), deleted=b'0';
INSERT INTO edu_grade (id,tenant_id,school_id,campus_id,grade_name,grade_code,stage,entry_year,graduate_year,status,remark,creator,updater,deleted)
VALUES (992903,122,992901,992902,'[隔离测试] 租户122七年级','ISO-T122-G7',3,2026,2029,0,'跨租户诱饵','113','113',b'0')
ON DUPLICATE KEY UPDATE grade_name=VALUES(grade_name), deleted=b'0';
INSERT INTO edu_class (id,tenant_id,school_id,campus_id,grade_id,class_name,class_code,class_no,head_teacher_id,classroom_name,student_count,status,remark,creator,updater,deleted)
VALUES (992904,122,992901,992902,992903,'[隔离测试] 租户122一班','ISO-T122-C1',1,992906,'',1,0,'跨租户诱饵','113','113',b'0')
ON DUPLICATE KEY UPDATE class_name=VALUES(class_name), deleted=b'0';
INSERT INTO edu_subject (id,tenant_id,school_id,subject_name,subject_code,stage,sort,status,remark,creator,updater,deleted)
VALUES (992905,122,992901,'数学','ISO-T122-MATH',3,1,0,'跨租户诱饵','113','113',b'0')
ON DUPLICATE KEY UPDATE subject_name=VALUES(subject_name), deleted=b'0';
INSERT INTO system_users (id,username,password,nickname,remark,dept_id,post_ids,email,mobile,sex,avatar,status,creator,updater,deleted,tenant_id)
VALUES
 (201001,'educrosst1',@pwd,'租户122教师','跨租户测试，密码123456',NULL,'','','',1,'',0,'113','113',b'0',122),
 (201002,'educrosss1',@pwd,'租户122学生','跨租户测试，密码123456',NULL,'','','',1,'',0,'113','113',b'0',122)
ON DUPLICATE KEY UPDATE password=@pwd,nickname=VALUES(nickname),status=0,deleted=b'0',tenant_id=122;
INSERT INTO system_user_role (user_id,role_id,creator,updater,deleted,tenant_id)
SELECT 201001,31103,'113','113',b'0',122 WHERE NOT EXISTS (SELECT 1 FROM system_user_role WHERE user_id=201001 AND role_id=31103 AND deleted=b'0');
INSERT INTO edu_teacher_profile (id,tenant_id,school_id,employee_id,user_id,teacher_no,teacher_name,gender,mobile,id_card_no,campus_id,title_level,teacher_type,entry_date,status,remark,creator,updater,deleted)
VALUES (992906,122,992901,NULL,201001,'ISO-T122-T1','租户122数学教师',1,'','','992902','',1,'2026-09-01',0,'跨租户诱饵','113','113',b'0')
ON DUPLICATE KEY UPDATE user_id=VALUES(user_id),campus_id=992902,status=0,deleted=b'0';
INSERT INTO edu_student_profile (id,tenant_id,school_id,user_id,student_no,student_name,gender,birthday,mobile,id_card_no,campus_id,grade_id,class_id,seat_no,boarding_flag,enrollment_status,status,remark,creator,updater,deleted)
VALUES (992907,122,992901,201002,'ISO-T122-S1','租户122学生',1,'2013-01-01','','',992902,992903,992904,'01',b'0',1,0,'跨租户诱饵','113','113',b'0')
ON DUPLICATE KEY UPDATE user_id=VALUES(user_id),class_id=992904,status=0,deleted=b'0';
INSERT INTO edu_class_teacher_rel (id,tenant_id,school_id,class_id,teacher_id,subject_id,role_type,main_flag,start_date,end_date,status,remark,creator,updater,deleted)
VALUES (992908,122,992901,992904,992906,992905,1,b'1','2026-09-01','2027-07-15',0,'跨租户诱饵','113','113',b'0')
ON DUPLICATE KEY UPDATE teacher_id=VALUES(teacher_id),status=0,deleted=b'0';
INSERT INTO edu_exam (id,tenant_id,school_id,semester_id,exam_name,exam_type,grade_id,class_id,subject_id,start_date,end_date,publish_status,archive_status,remark,creator,updater,deleted)
VALUES (992909,122,992901,0,'[隔离测试] 租户122数学考试',1,992903,NULL,992905,'2026-09-20','2026-09-20',1,0,'跨租户诱饵','113','113',b'0')
ON DUPLICATE KEY UPDATE exam_name=VALUES(exam_name),publish_status=1,deleted=b'0';
INSERT INTO edu_exam_subject (id,tenant_id,school_id,exam_id,subject_id,full_score,pass_score,weight,sort,remark,creator,updater,deleted)
VALUES (992910,122,992901,992909,992905,100,60,1,1,'跨租户诱饵','113','113',b'0')
ON DUPLICATE KEY UPDATE subject_id=VALUES(subject_id),deleted=b'0';
INSERT INTO edu_exam_score (id,tenant_id,school_id,exam_id,exam_subject_id,student_id,grade_id,class_id,subject_id,objective_score,subjective_score,final_score,review_status,review_user_id,absent_flag,remark,creator,updater,deleted)
VALUES (992911,122,992901,992909,992910,992907,992903,992904,992905,45,43,88,0,0,b'0','跨租户诱饵','113','113',b'0')
ON DUPLICATE KEY UPDATE final_score=88,deleted=b'0';

-- 汇总数量，便于执行后核对。
SELECT 'roles' item, COUNT(*) amount FROM system_role WHERE id BETWEEN 31001 AND 31103 AND deleted=b'0'
UNION ALL SELECT 'main_tenant_accounts', COUNT(*) FROM system_users WHERE id BETWEEN 200001 AND 200202 AND tenant_id=1 AND deleted=b'0'
UNION ALL SELECT 'main_tenant_teachers', COUNT(*) FROM edu_teacher_profile WHERE id BETWEEN 992141 AND 992146 AND tenant_id=1 AND deleted=b'0'
UNION ALL SELECT 'main_tenant_students', COUNT(*) FROM edu_student_profile WHERE id BETWEEN 992201 AND 992212 AND tenant_id=1 AND deleted=b'0'
UNION ALL SELECT 'main_tenant_scores', COUNT(*) FROM edu_exam_score WHERE exam_id BETWEEN 992301 AND 992308 AND tenant_id=1 AND deleted=b'0'
UNION ALL SELECT 'rank_snapshots', COUNT(*) FROM edu_exam_rank_snapshot WHERE exam_id BETWEEN 992301 AND 992308 AND tenant_id=1 AND deleted=b'0'
UNION ALL SELECT 'cross_tenant_scores', COUNT(*) FROM edu_exam_score WHERE tenant_id=122 AND exam_id=992909 AND deleted=b'0';
