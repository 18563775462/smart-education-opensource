"""Create an isolated, retained Agent V2 demo cohort (no existing rows updated).

Local MySQL only. Requires MYSQL_PWD, EDU_DEMO_PASSWORD, EDU_DEMO_CREATE=1.
Refuses a second seed instead of resetting passwords or overwriting user test work.
Outputs IDs only, never passwords, hashes or access tokens.
"""
import json
import os
import subprocess

PREFIX = "a2"
MARK = "Agent联调20261023"


def mysql(sql):
    result = subprocess.run(
        ["mysql", "-h127.0.0.1", "-uroot", "--database=ruoyi-vue-pro",
         "--default-character-set=utf8mb4", "--batch", "--raw", "--skip-column-names"],
        input=sql, text=True, capture_output=True, check=False,
    )
    if result.returncode:
        # Do not print the SQL or password hash on a failed transaction.
        raise RuntimeError("MySQL seed failed: " + result.stderr.splitlines()[0])
    return result.stdout.strip()


def literal(value):
    if isinstance(value, Ref):
        return value.name
    if value is None:
        return "NULL"
    if isinstance(value, (int, float)):
        return str(value)
    return "'" + str(value).replace("\\", "\\\\").replace("'", "''") + "'"


class Ref:
    def __init__(self, name):
        self.name = "@" + name


def main():
    assert os.environ.get("EDU_DEMO_CREATE") == "1", "Explicit retained-data consent required"
    password = os.environ["EDU_DEMO_PASSWORD"]
    assert len(password) >= 10
    assert mysql("SELECT COUNT(*) FROM system_users WHERE username LIKE 'a2%';") == "0", \
        "Demo users already exist: refusing to overwrite them"
    assert mysql("SELECT COUNT(*) FROM system_role WHERE code LIKE 'agentv2_demo_%';") == "0"
    assert mysql("SELECT COUNT(*) FROM edu_school_year WHERE id=1 AND school_id=7 "
                 "AND tenant_id=1 AND deleted=0 AND current_flag=1;") == "1"
    hashed = subprocess.run(["/usr/sbin/htpasswd", "-niBC", "10", "demo"],
                            input=password + "\n", text=True, capture_output=True, check=True)
    password_hash = hashed.stdout.strip().split(":", 1)[1]
    statements = ["SET NAMES utf8mb4;", "START TRANSACTION;"]
    refs = {}

    def insert(table, key, **values):
        values = {"tenant_id": 1, "creator": "200001", "updater": "200001",
                  "deleted": 0, **values}
        statements.append(f"INSERT INTO {table} ({','.join(values)}) VALUES "
                          f"({','.join(literal(v) for v in values.values())});")
        ref = Ref(key)
        statements.append(f"SET {ref.name} = LAST_INSERT_ID();")
        refs[key] = ref
        return ref

    campuses = [insert("edu_campus", f"campus{i}", school_id=7,
                      campus_name=f"[Agent联调] {name}校区", campus_code=f"A2-{i}",
                      address="虚构联调数据", status=0, remark=MARK)
                for i, name in enumerate(["东", "西"], 1)]
    grades = [insert("edu_grade", f"grade{i}", school_id=7, campus_id=campuses[c],
                     grade_name=f"[Agent联调] {name}", grade_code=f"A2-G{i}", stage=3,
                     entry_year=year, graduate_year=year+3, status=0, remark=MARK)
              for i, (c, name, year) in enumerate([
                  (0, "东校七年级", 2026), (1, "西校七年级", 2026), (1, "西校八年级", 2025)], 1)]
    classes = [insert("edu_class", f"class{i}", school_id=7, campus_id=campuses[c],
                      grade_id=grades[g], class_name=f"[Agent联调] {name}", class_code=f"A2-C{i}",
                      class_no=no, classroom_name=room, student_count=3, status=0, remark=MARK)
               for i, (c, g, name, no, room) in enumerate([
                   (0, 0, "东校七1班", 1, "东A101"), (0, 0, "东校七2班", 2, "东A102"),
                   (1, 1, "西校七1班", 1, "西B101"), (1, 2, "西校八1班", 1, "西B201")], 1)]

    roles = {}
    for key, name, source, scope in [
        ("admin", "学校管理员", 30002, 1), ("campus", "东校区管理员", 30003, 2),
        ("subject", "数学学科管理员", 30003, 7), ("teacher", "任课教师", 30003, 5),
        ("student", "学生", 31004, 6), ("parent", "家长", 31005, 6),
    ]:
        role = insert("system_role", "role_" + key, name="[Agent联调] " + name,
                      code="agentv2_demo_" + key, sort=90, data_scope=5,
                      data_scope_dept_ids="", status=0, type=2, remark=MARK)
        roles[key] = role
        statements.append("INSERT INTO system_role_menu (role_id,menu_id,creator,updater,deleted,tenant_id) "
                          f"SELECT DISTINCT {role.name},menu_id,'200001','200001',0,1 "
                          f"FROM system_role_menu WHERE role_id={source} AND tenant_id=1 AND deleted=0;")
        insert("edu_role_data_scope", "scope_" + key, role_id=role, scope_type=scope,
               campus_id=campuses[0] if key == "campus" else None,
               subject_id=992131 if key == "subject" else None)

    accounts = []

    def account(suffix, name, role):
        username = (PREFIX + suffix).replace("_", "")
        uid = insert("system_users", "user_" + suffix, username=username,
                     password=password_hash, nickname=name, remark=MARK + "；仅本机合成测试",
                     post_ids="", email="", mobile="", sex=0, avatar="", status=0)
        insert("system_user_role", "ur_" + suffix, user_id=uid, role_id=roles[role])
        accounts.append({"username": username, "name": name, "role": role, "ref": uid})
        return uid

    account("admin", "Agent联调学校管理员", "admin")
    account("campus", "Agent联调东校区管理员", "campus")
    account("subject", "Agent联调数学管理员", "subject")
    teachers = []
    for suffix, name, c in [("math_e", "林老师（东校数学）", 0),
                            ("english_e", "陈老师（东校英语）", 0),
                            ("math_w", "周老师（西校数学）", 1),
                            ("english_w", "吴老师（西校英语）", 1)]:
        uid = account(suffix, name, "teacher")
        teachers.append(insert("edu_teacher_profile", "teacher_" + suffix, school_id=7,
                               user_id=uid, teacher_no="A2-" + suffix, teacher_name=name,
                               gender=0, mobile="", id_card_no="", campus_id=campuses[c],
                               teacher_type=1, entry_date="2026-09-01", status=0, remark=MARK))

    student_names = ["晨星01", "晨星02", "晨星03", "晨星04", "晨星05", "晨星06",
                     "晨星07", "晨星08", "晨星09", "晨星10", "晨星11", "晨星12"]
    students = []
    for i, name in enumerate(student_names, 1):
        c = (i - 1) // 3
        uid = account(f"s{i:02}", name, "student")
        students.append(insert("edu_student_profile", f"student{i}", school_id=7, user_id=uid,
                               student_no=f"A2-S{i:02}", student_name=name, gender=0,
                               birthday="2013-01-01" if c < 3 else "2012-01-01", mobile="", id_card_no="",
                               campus_id=campuses[0 if c < 2 else 1], grade_id=grades[[0, 0, 1, 2][c]],
                               class_id=classes[c], seat_no=str((i-1) % 3 + 1), boarding_flag=0,
                               enrollment_status=1, status=0, remark=MARK))
    for i, children in enumerate([[1, 4], [7, 10], [2]], 1):
        uid = account(f"p{i:02}", f"晨星家长{i:02}（合成）", "parent")
        parent = insert("edu_parent_profile", f"parent{i}", school_id=7, user_id=uid,
                        parent_name=f"晨星家长{i:02}", mobile="", id_card_no="",
                        relation_type=1, status=0, remark=MARK)
        for child in children:
            insert("edu_student_guardian", f"guardian{i}_{child}", school_id=7,
                   student_id=students[child-1], parent_id=parent, relation_type=1,
                   primary_flag=1, bind_status=1, remark=MARK)

    assignments = []
    for i, (c, t, subject) in enumerate([(0, 0, 992131), (1, 0, 992131),
                                         (0, 1, 992133), (1, 1, 992133),
                                         (2, 2, 992131), (3, 2, 992131), (3, 3, 992133)], 1):
        assignments.append(insert("edu_class_teacher_rel", f"assignment{i}", school_id=7,
                                  class_id=classes[c], teacher_id=teachers[t], subject_id=subject,
                                  role_type=1, main_flag=1, start_date="2026-09-01",
                                  end_date="2027-01-31", status=0, remark=MARK))
    statements.append("COMMIT;")
    statements.append("SELECT JSON_OBJECT(" + ",".join(
        literal(key) + "," + ref.name for key, ref in refs.items()) + ");")
    ids = json.loads(mysql("\n".join(statements)))
    # SQL seeding bypasses Spring's assignment cache eviction. Invalidate only
    # menu->role entries affected by these newly inserted roles, never flush Redis.
    role_ids = ",".join(str(ids["role_" + key]) for key in roles)
    menu_ids = mysql(f"SELECT DISTINCT menu_id FROM system_role_menu WHERE tenant_id=1 "
                     f"AND role_id IN ({role_ids}) AND deleted=0;").splitlines()
    keys = ["menu_role_ids:1:" + value for value in menu_ids if value.isdigit()]
    if keys:
        subprocess.run(["redis-cli", "-h", "127.0.0.1", "-n", "0", "UNLINK", *keys],
                       text=True, capture_output=True, check=True)
    print(json.dumps({"mark": MARK, "tenantId": 1, "schoolId": 7, "academicYearId": 1,
                      "semester": 1, "ids": ids, "accounts": [
                          {k: v for k, v in a.items() if k != "ref"} | {"userId": ids[a["ref"].name[1:]]}
                          for a in accounts]}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
