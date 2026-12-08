"""创建 edu1121* 四角色测试账号（11-05 DB 复制模式）。

- users + 角色绑定 + 学生/教师/家长档案 + 监护绑定 + 任课关系，全部新行
- 密码：每账号随机 16 位，bcrypt $2a$10，写入 /tmp/edu1121-accept/edu1121-passwords.json (0600)
- 所有新行 id 记录到 /tmp/edu1121-accept/creation-internal.json（敏感，不入库）
- 脱敏 creation.json 输出到报告目录
"""
import json
import os
import secrets
import string
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from education_acceptance_account_db import db_connect

import bcrypt
import pymysql

TAG = "[功能验收20261121] 独立合成测试，保留"
ALPHABET = string.ascii_letters + string.digits
REPORT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "deploy", "education", "reports")


def insert_row(cur, table, row, time_cols=("create_time", "update_time")):
    cols, vals = [], []
    for k, v in row.items():
        if k in time_cols:
            cols.append(f"`{k}`=NOW()")
        else:
            cols.append(f"`{k}`=%s")
            vals.append(v)
    cur.execute(f"INSERT INTO {table} SET {', '.join(cols)}", vals)
    return cur.lastrowid


def fetch_ref(cur, table, rid):
    cur.execute(f"SELECT * FROM {table} WHERE id=%s", (rid,))
    row = cur.fetchone()
    assert row, f"{table}#{rid} 参考行不存在"
    return row


def main():
    passwords = {n: "".join(secrets.choice(ALPHABET) for _ in range(16))
                 for n in ("admin", "teacher", "student", "parent")}
    names = {"admin": "[功能验收] 学校管理员", "teacher": "[功能验收] 数学教师",
             "student": "李验收", "parent": "[功能验收] 家长"}

    conn = db_connect()
    ids = {"accounts": [], "ids": {}}
    try:
        with conn.cursor(pymysql.cursors.DictCursor) as cur:
            # 参考行
            refs = {
                "user": fetch_ref(cur, "system_users", 201027),
                "ur": fetch_ref(cur, "system_user_role", 111),
                "student": fetch_ref(cur, "edu_student_profile", 992921),
                "teacher": fetch_ref(cur, "edu_teacher_profile", 992911),
                "parent": fetch_ref(cur, "edu_parent_profile", 992226),
                "sg": fetch_ref(cur, "edu_student_guardian", 992238),
                "ctr": fetch_ref(cur, "edu_class_teacher_rel", 992916),
            }
            role_ids = {"admin": 31104, "teacher": 31107, "student": 31108, "parent": 31109}
            user_ids, profile_ids = {}, {}
            now = None  # 未使用，时间列由 insert_row 内联 NOW()

            for role in ("admin", "teacher", "student", "parent"):
                hashed = bcrypt.hashpw(passwords[role].encode(), bcrypt.gensalt(rounds=10, prefix=b"2a")).decode()
                u = dict(refs["user"])
                u.pop("id")
                u.update({"username": f"edu1121{role}", "nickname": names[role], "password": hashed,
                          "email": "", "avatar": "", "status": 0, "login_ip": "", "login_date": None,
                          "creator": "selftest20261121", "create_time": now, "updater": None,
                          "update_time": now, "remark": TAG, "deleted": 0, "tenant_id": 1,
                          "mobile": None, "id_number": None})
                u.pop("id_number", None); u.pop("mobile", None)
                uid = insert_row(cur, "system_users", u)
                user_ids[role] = uid

                ur = dict(refs["ur"]); ur.pop("id")
                ur.update({"user_id": uid, "role_id": role_ids[role], "creator": "selftest20261121",
                           "create_time": now, "updater": None, "update_time": now, "tenant_id": 1, "deleted": 0})
                insert_row(cur, "system_user_role", ur)
                ids["accounts"].append({"username": f"edu1121{role}", "role": role,
                                        "roleId": role_ids[role], "userId": uid})

            # 学生档案
            s = dict(refs["student"]); sid = s.pop("id")
            s.update({"user_id": user_ids["student"], "student_name": names["student"], "student_no": "ACC1121S1",
                      "mobile": None, "id_card_no": None, "creator": "selftest20261121", "create_time": None,
                      "updater": "selftest20261121", "update_time": None, "remark": TAG})
            s.pop("name", None); s.pop("sex", None)
            insert_row(cur, "edu_student_profile", s)
            profile_ids["student"] = cur.lastrowid

            # 教师档案
            t = dict(refs["teacher"]); t.pop("id")
            t.update({"user_id": user_ids["teacher"], "teacher_name": names["teacher"], "teacher_no": "ACC1121T1",
                      "mobile": None, "id_card_no": None, "creator": "selftest20261121", "create_time": None,
                      "updater": "selftest20261121", "update_time": None, "remark": TAG})
            t.pop("name", None); t.pop("sex", None)
            insert_row(cur, "edu_teacher_profile", t)
            profile_ids["teacher"] = cur.lastrowid

            # 家长档案
            g = dict(refs["parent"]); g.pop("id")
            g.update({"user_id": user_ids["parent"], "parent_name": names["parent"], "mobile": None,
                      "id_card_no": None, "creator": "selftest20261121", "create_time": None,
                      "updater": "selftest20261121", "update_time": None, "remark": TAG})
            g.pop("name", None)
            insert_row(cur, "edu_parent_profile", g)
            profile_ids["parent"] = cur.lastrowid

            # 监护绑定
            sg = dict(refs["sg"]); sg.pop("id")
            sg.update({"student_id": profile_ids["student"], "parent_id": profile_ids["parent"],
                       "creator": "selftest20261121", "create_time": now,
                       "updater": "selftest20261121", "update_time": now, "remark": TAG})
            insert_row(cur, "edu_student_guardian", sg)
            profile_ids["guardian"] = cur.lastrowid

            # 任课关系
            c = dict(refs["ctr"]); c.pop("id")
            c.pop("teacher_user_id", None)
            c.update({"teacher_id": profile_ids["teacher"],
                      "creator": "selftest20261121", "create_time": None,
                      "updater": "selftest20261121", "update_time": None, "remark": TAG})
            insert_row(cur, "edu_class_teacher_rel", c)
            profile_ids["assignment"] = cur.lastrowid

            conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()

    ids["ids"] = {
        "user_admin": user_ids["admin"], "user_teacher": user_ids["teacher"],
        "user_student": user_ids["student"], "user_parent": user_ids["parent"],
        "student": profile_ids["student"], "teacher": profile_ids["teacher"],
        "parent": profile_ids["parent"], "guardian": profile_ids["guardian"],
        "assignment": profile_ids["assignment"],
    }
    internal = {"ids": ids["ids"], "accounts": ids["accounts"], "passwords": passwords}
    with open("/tmp/edu1121-accept/creation-internal.json", "w") as fp:
        json.dump(internal, fp, ensure_ascii=False, indent=1)
    os.chmod("/tmp/edu1121-accept/creation-internal.json", 0o600)

    # 脱敏 creation.json（报告）
    pub = {"tenantId": 1, "schoolId": 7, "semesterId": 1, "ids": ids["ids"],
           "accounts": ids["accounts"], "mode": "db-replicate-1105",
           "note": "教师档案与任课经 DB 直插（API 路径要求 hrm_employee/edu_academic_year，生产库无该数据），其余账号/角色经 DB 创建（school_admin 无建号权限）"}
    with open(os.path.join(REPORT, "creation.json"), "w") as fp:
        json.dump(pub, fp, ensure_ascii=False, indent=1)
    print(json.dumps({"created": ids["ids"]}))


if __name__ == "__main__":
    main()
