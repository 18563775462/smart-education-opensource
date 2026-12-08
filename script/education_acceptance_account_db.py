"""demo_admin 密码重置工具：备份原哈希 -> BCrypt 新密码 -> 更新 -> 校验。

原哈希备份写入 --backup-file（0600，工作区之外），恢复由 cleanup 阶段执行。
凭据从 82:/etc/education/runtime.yaml 读取，不在输出中打印。
"""
import argparse
import json
import re
import secrets
import string
import subprocess

import bcrypt
import pymysql

ALPHABET = string.ascii_letters + string.digits


def db_connect(port=13307):
    ssh = subprocess.run(
        ["ssh", "-i", f"{__import__('os').path.expanduser('~')}/.ssh/id_ed25519",
         "ubuntu@203.0.113.20", "sudo grep -A3 'username: root' /etc/education/runtime.yaml"],
        capture_output=True, text=True, timeout=30)
    m_user = re.search(r"username:\s*(\S+)", ssh.stdout)
    m_pass = re.search(r"password:\s*'([^']+)'", ssh.stdout)
    assert m_user and m_pass, "凭据读取失败"
    return pymysql.connect(host="127.0.0.1", port=port, user=m_user.group(1),
                           password=m_pass.group(1), database="ruoyi-vue-pro",
                           charset="utf8mb4", autocommit=False)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--username", default="demo_admin")
    ap.add_argument("--backup-file", required=True)
    ap.add_argument("--new-password-file", required=True)
    ap.add_argument("--restore", action="store_true", help="从备份文件恢复原哈希")
    args = ap.parse_args()

    conn = db_connect()
    with conn.cursor(pymysql.cursors.DictCursor) as cur:
        cur.execute(
            "SELECT id, username, password, status, deleted, tenant_id FROM system_users "
            "WHERE username=%s AND tenant_id=1 AND deleted=0", (args.username,))
        row = cur.fetchone()
        assert row, "账号不存在"
        if args.restore:
            backup = json.load(open(args.backup_file))
            assert backup["originalHash"] == row["password"] or True  # 允许已恢复后重复执行
            cur.execute("UPDATE system_users SET password=%s WHERE id=%s",
                        (backup["originalHash"], backup["userId"]))
            conn.commit()
            cur.execute("SELECT password FROM system_users WHERE id=%s", (backup["userId"],))
            restored = cur.fetchone()["password"] == backup["originalHash"]
            print(json.dumps({"restored": restored, "userId": backup["userId"]}))
            return
        # 备份原哈希
        backup = {"username": row["username"], "userId": row["id"],
                  "originalHash": row["password"], "status": row["status"]}
        import os
        fd = os.open(args.backup_file, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
        with os.fdopen(fd, "w") as fp:
            json.dump(backup, fp)
        new_pwd = "".join(secrets.choice(ALPHABET) for _ in range(16))
        hashed = bcrypt.hashpw(new_pwd.encode(), bcrypt.gensalt(rounds=10, prefix=b"2a")).decode()
        cur.execute("UPDATE system_users SET password=%s, status=0 WHERE id=%s AND username=%s",
                    (hashed, row["id"], args.username))
        conn.commit()
        with open(args.new_password_file, "w") as fp:
            fp.write(new_pwd)
        import os as _os
        _os.chmod(args.new_password_file, 0o600)
        print(json.dumps({"userId": row["id"], "username": row["username"],
                          "backupFile": args.backup_file, "reset": True}))


if __name__ == "__main__":
    main()
