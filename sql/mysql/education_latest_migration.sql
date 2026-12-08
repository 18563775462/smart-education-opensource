-- 智慧教育旧模型 -> 最新模型一次性迁移脚本
-- 目标库：ruoyi-vue-pro；来源库：ruoyi-vue-pro-jdk8（仅迁移，不删除来源数据）

USE `ruoyi-vue-pro`;

-- 教师档案需要稳定关联 HRM 教职工；新版通用表在本项目中补充 employee_id。
SET @employee_column_exists = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'edu_teacher_profile' AND column_name = 'employee_id'
);
SET @employee_column_sql = IF(@employee_column_exists = 0,
    'ALTER TABLE edu_teacher_profile ADD COLUMN employee_id BIGINT NULL COMMENT ''HRM 教职工编号'' AFTER school_id, ADD UNIQUE KEY uk_teacher_employee_id (school_id, employee_id)',
    'SELECT 1');
PREPARE employee_column_stmt FROM @employee_column_sql;
EXECUTE employee_column_stmt;
DEALLOCATE PREPARE employee_column_stmt;

-- 按需开通账号时 user_id 允许为空；唯一索引允许存在多条 NULL。
ALTER TABLE edu_teacher_profile MODIFY COLUMN user_id BIGINT NULL COMMENT '后台用户编号';
ALTER TABLE edu_student_profile MODIFY COLUMN user_id BIGINT NULL COMMENT '门户用户编号';
ALTER TABLE edu_parent_profile MODIFY COLUMN user_id BIGINT NULL COMMENT '家长用户编号';

SET @target_school_id = 7;

INSERT INTO edu_school_year
    (tenant_id, school_id, year_name, start_date, end_date, current_flag, status,
     creator, create_time, updater, update_time, deleted)
SELECT y.tenant_id, @target_school_id, y.name, y.start_date, y.end_date, y.current, y.status,
       y.creator, y.create_time, y.updater, y.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_academic_year y
WHERE y.deleted = b'0'
  AND NOT EXISTS (SELECT 1 FROM edu_school_year n
                  WHERE n.school_id = @target_school_id
                    AND n.year_name = (y.name COLLATE utf8mb4_unicode_ci) AND n.deleted = b'0');

INSERT INTO edu_semester
    (tenant_id, school_id, school_year_id, semester_name, semester_no, start_date, end_date,
     current_flag, status, creator, create_time, updater, update_time, deleted)
SELECT y.tenant_id, @target_school_id, ny.id, CONCAT(ny.year_name, '第一学期'), 1,
       ny.start_date, LEAST(DATE_SUB(DATE_ADD(ny.start_date, INTERVAL 5 MONTH), INTERVAL 1 DAY), ny.end_date),
       ny.current_flag, ny.status, y.creator, y.create_time, y.updater, y.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_academic_year y
JOIN edu_school_year ny ON ny.school_id = @target_school_id
                       AND ny.year_name = (y.name COLLATE utf8mb4_unicode_ci) AND ny.deleted = b'0'
WHERE y.deleted = b'0'
  AND NOT EXISTS (SELECT 1 FROM edu_semester s WHERE s.school_year_id = ny.id AND s.semester_no = 1 AND s.deleted = b'0');

INSERT INTO edu_semester
    (tenant_id, school_id, school_year_id, semester_name, semester_no, start_date, end_date,
     current_flag, status, creator, create_time, updater, update_time, deleted)
SELECT y.tenant_id, @target_school_id, ny.id, CONCAT(ny.year_name, '第二学期'), 2,
       DATE_ADD(LEAST(DATE_SUB(DATE_ADD(ny.start_date, INTERVAL 5 MONTH), INTERVAL 1 DAY), ny.end_date), INTERVAL 1 DAY),
       ny.end_date, b'0', ny.status, y.creator, y.create_time, y.updater, y.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_academic_year y
JOIN edu_school_year ny ON ny.school_id = @target_school_id
                       AND ny.year_name = (y.name COLLATE utf8mb4_unicode_ci) AND ny.deleted = b'0'
WHERE y.deleted = b'0'
  AND DATE_ADD(LEAST(DATE_SUB(DATE_ADD(ny.start_date, INTERVAL 5 MONTH), INTERVAL 1 DAY), ny.end_date), INTERVAL 1 DAY) <= ny.end_date
  AND NOT EXISTS (SELECT 1 FROM edu_semester s WHERE s.school_year_id = ny.id AND s.semester_no = 2 AND s.deleted = b'0');

INSERT INTO edu_campus
    (id, tenant_id, school_id, campus_name, campus_code, address, status,
     creator, create_time, updater, update_time, deleted)
SELECT c.id, c.tenant_id, @target_school_id, c.name, c.code, COALESCE(c.address, ''), c.status,
       c.creator, c.create_time, c.updater, c.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_campus c
WHERE c.deleted = b'0'
ON DUPLICATE KEY UPDATE campus_name = VALUES(campus_name), address = VALUES(address), status = VALUES(status), deleted = b'0';

INSERT INTO edu_grade
    (id, tenant_id, school_id, campus_id, grade_name, grade_code, stage, entry_year, graduate_year,
     status, creator, create_time, updater, update_time, deleted)
SELECT g.id, g.tenant_id, @target_school_id, g.campus_id, g.name,
       CONCAT('LEGACY-', g.id), COALESCE(g.stage, 1), YEAR(y.start_date), YEAR(y.end_date),
       g.status, g.creator, g.create_time, g.updater, g.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_grade g
JOIN `ruoyi-vue-pro-jdk8`.edu_academic_year y ON y.id = g.academic_year_id
WHERE g.deleted = b'0'
ON DUPLICATE KEY UPDATE grade_name = VALUES(grade_name), campus_id = VALUES(campus_id), status = VALUES(status), deleted = b'0';

INSERT INTO edu_class
    (id, tenant_id, school_id, campus_id, grade_id, class_name, class_code, class_no,
     head_teacher_id, classroom_name, student_count, status,
     creator, create_time, updater, update_time, deleted)
SELECT c.id, c.tenant_id, @target_school_id, c.campus_id, c.grade_id, c.name, c.code,
       COALESCE(c.sort, 1), COALESCE(c.head_teacher_id, 0), '', 0, c.status,
       c.creator, c.create_time, c.updater, c.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_class c
WHERE c.deleted = b'0'
ON DUPLICATE KEY UPDATE class_name = VALUES(class_name), grade_id = VALUES(grade_id), status = VALUES(status), deleted = b'0';

INSERT INTO edu_subject
    (id, tenant_id, school_id, subject_name, subject_code, stage, sort, status,
     creator, create_time, updater, update_time, deleted)
SELECT s.id, s.tenant_id, @target_school_id, s.name, s.code, COALESCE(s.stage, 1), COALESCE(s.sort, 0), s.status,
       s.creator, s.create_time, s.updater, s.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_subject s
WHERE s.deleted = b'0'
ON DUPLICATE KEY UPDATE subject_name = VALUES(subject_name), stage = VALUES(stage), status = VALUES(status), deleted = b'0';

INSERT INTO edu_teacher_profile
    (id, tenant_id, school_id, employee_id, user_id, teacher_no, teacher_name, gender, mobile,
     id_card_no, campus_id, title_level, teacher_type, entry_date, status,
     creator, create_time, updater, update_time, deleted)
SELECT t.id, t.tenant_id, @target_school_id, t.employee_id, t.user_id, t.teacher_no,
       COALESCE(e.name, CONCAT('教师-', t.teacher_no)), 0, COALESCE(e.mobile, ''), '', t.campus_id,
       COALESCE(t.professional_title, ''), 1, NULL, t.status,
       t.creator, t.create_time, t.updater, t.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_teacher t
LEFT JOIN hrm_employee e ON e.id = t.employee_id AND e.deleted = b'0'
WHERE t.deleted = b'0'
ON DUPLICATE KEY UPDATE employee_id = VALUES(employee_id), teacher_name = VALUES(teacher_name),
                        campus_id = VALUES(campus_id), status = VALUES(status), deleted = b'0';

INSERT INTO edu_student_profile
    (id, tenant_id, school_id, user_id, student_no, student_name, gender, birthday, mobile,
     id_card_no, campus_id, grade_id, class_id, seat_no, boarding_flag, enrollment_status, status,
     creator, create_time, updater, update_time, deleted)
SELECT s.id, s.tenant_id, @target_school_id, s.user_id, s.student_no, s.name, COALESCE(s.sex, 0), NULL,
       COALESCE(s.mobile, ''), COALESCE(s.id_number, ''), s.campus_id, s.grade_id, s.class_id, '', b'0',
       s.status, s.status, s.creator, s.create_time, s.updater, s.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_student s
WHERE s.deleted = b'0'
ON DUPLICATE KEY UPDATE student_name = VALUES(student_name), grade_id = VALUES(grade_id),
                        class_id = VALUES(class_id), status = VALUES(status), deleted = b'0';

INSERT INTO edu_class_teacher_rel
    (id, tenant_id, school_id, class_id, teacher_id, subject_id, role_type, main_flag,
     start_date, end_date, status, creator, create_time, updater, update_time, deleted)
SELECT a.id, a.tenant_id, @target_school_id, a.class_id, a.teacher_id, a.subject_id, 1, b'0',
       y.start_date, y.end_date, a.status, a.creator, a.create_time, a.updater, a.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_teaching_assignment a
JOIN `ruoyi-vue-pro-jdk8`.edu_academic_year y ON y.id = a.academic_year_id
WHERE a.deleted = b'0'
ON DUPLICATE KEY UPDATE start_date = VALUES(start_date), end_date = VALUES(end_date), status = VALUES(status), deleted = b'0';

INSERT INTO edu_exam
    (id, tenant_id, school_id, semester_id, exam_name, exam_type, grade_id, class_id, subject_id,
     start_date, end_date, publish_status, archive_status, remark,
     creator, create_time, updater, update_time, deleted)
SELECT x.id, x.tenant_id, @target_school_id, sem.id, x.name, x.type, x.grade_id, x.class_id, x.subject_id,
       DATE(x.start_time), DATE(x.end_time), x.status, 0, COALESCE(x.remark, ''),
       x.creator, x.create_time, x.updater, x.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_exam x
JOIN `ruoyi-vue-pro-jdk8`.edu_academic_year ly ON ly.id = x.academic_year_id
JOIN edu_school_year ny ON ny.school_id = @target_school_id
                       AND ny.year_name = (ly.name COLLATE utf8mb4_unicode_ci) AND ny.deleted = b'0'
JOIN edu_semester sem ON sem.school_year_id = ny.id AND sem.semester_no = x.semester AND sem.deleted = b'0'
WHERE x.deleted = b'0' AND x.grade_id IS NOT NULL AND x.class_id IS NOT NULL AND x.subject_id IS NOT NULL
ON DUPLICATE KEY UPDATE exam_name = VALUES(exam_name), semester_id = VALUES(semester_id),
                        subject_id = VALUES(subject_id), deleted = b'0';

INSERT INTO edu_exam_subject
    (tenant_id, school_id, exam_id, subject_id, full_score, pass_score, weight, sort,
     creator, create_time, updater, update_time, deleted)
SELECT x.tenant_id, @target_school_id, x.id, x.subject_id, COALESCE(sc.full_score, 100),
       COALESCE(sc.full_score, 100) * 0.6, 1, 1, x.creator, x.create_time, x.updater, x.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_exam x
LEFT JOIN `ruoyi-vue-pro-jdk8`.edu_exam_score sc ON sc.exam_id = x.id AND sc.deleted = b'0'
WHERE x.deleted = b'0' AND x.subject_id IS NOT NULL
  AND EXISTS (SELECT 1 FROM edu_exam ne WHERE ne.id = x.id AND ne.deleted = b'0')
ON DUPLICATE KEY UPDATE full_score = VALUES(full_score), pass_score = VALUES(pass_score), deleted = b'0';

INSERT INTO edu_exam_score
    (id, tenant_id, school_id, exam_id, exam_subject_id, student_id, grade_id, class_id, subject_id,
     objective_score, subjective_score, final_score, review_status, review_user_id, absent_flag, remark,
     creator, create_time, updater, update_time, deleted)
SELECT sc.id, sc.tenant_id, @target_school_id, sc.exam_id, es.id, sc.student_id, sc.grade_id, sc.class_id,
       sc.subject_id, 0, 0, COALESCE(sc.score, 0), 0, 0, IF(sc.score_status = 1, b'1', b'0'), COALESCE(sc.remark, ''),
       sc.creator, sc.create_time, sc.updater, sc.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_exam_score sc
JOIN edu_exam_subject es ON es.exam_id = sc.exam_id AND es.subject_id = sc.subject_id AND es.deleted = b'0'
WHERE sc.deleted = b'0'
ON DUPLICATE KEY UPDATE final_score = VALUES(final_score), absent_flag = VALUES(absent_flag), deleted = b'0';

INSERT INTO edu_exam_rank_snapshot
    (tenant_id, school_id, exam_id, student_id, grade_id, class_id, subject_id, rank_scope, rank_type,
     rank_no, participant_count, score_value, snapshot_time, creator, create_time, updater, update_time, deleted)
SELECT sc.tenant_id, @target_school_id, sc.exam_id, sc.student_id, sc.grade_id, sc.class_id, sc.subject_id,
       r.rank_scope, 1,
       IF(r.rank_scope = 1, sc.rank_no, sc.grade_rank_no),
       IF(r.rank_scope = 1, sc.rank_total, sc.grade_rank_total), COALESCE(sc.score, 0), NOW(),
       sc.creator, sc.create_time, sc.updater, sc.update_time, b'0'
FROM `ruoyi-vue-pro-jdk8`.edu_exam_score sc
JOIN (SELECT 1 rank_scope UNION ALL SELECT 2) r
WHERE sc.deleted = b'0' AND sc.score_status = 0
  AND NOT EXISTS (SELECT 1 FROM edu_exam_rank_snapshot n
                  WHERE n.exam_id = sc.exam_id AND n.student_id = sc.student_id
                    AND n.subject_id = sc.subject_id AND n.rank_scope = r.rank_scope
                    AND n.rank_type = 1 AND n.deleted = b'0');

-- 清理旧脚本因菜单编号冲突写入的孤立成绩菜单；保留 Agent 页面，仅切换到新版权限码。
UPDATE system_menu SET deleted = b'1', update_time = NOW()
WHERE id IN (2159, 2163)
  AND (component = 'education/exam/score-entry' OR permission = 'education:score:delete');
UPDATE system_menu SET permission = 'edu:schedule:timetable:create', update_time = NOW()
WHERE id = 31324 AND permission = 'education:schedule:create';
