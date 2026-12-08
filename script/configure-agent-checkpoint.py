"""独立本机PG集群初始化后的窄权限账号/数据库配置。凭据只落0600本地文件。

需EDU_CHECKPOINT_SETUP=1；不会重置已有role/password/database，也不接触原5432集群。
首次initdb/pg_ctl由明确部署命令完成，脚本只连接127.0.0.1:5433。
"""
import json
import os
import secrets
import stat
from pathlib import Path
from urllib.parse import urlencode

import psycopg
from psycopg import sql


ROOT = Path(__file__).resolve().parents[1]
LOCAL = ROOT / "agent-v2/local"
DATABASE = "education_agent_checkpoint"
ROLE = "education_agent_runtime"


def private_file(path, content=None):
    if path.exists() or path.is_symlink():
        info = path.lstat()
        if not stat.S_ISREG(info.st_mode) or stat.S_IMODE(info.st_mode) & 0o077:
            raise RuntimeError("Existing credential file is unsafe")
        value = path.read_text().strip()
        if content is not None and value != content.strip():
            raise RuntimeError("Existing credential differs; refusing overwrite")
        return value
    if content is None:
        content = secrets.token_urlsafe(48)
    descriptor = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "w") as output:
        output.write(content.rstrip() + "\n")
    return content.strip()


def main():
    assert os.environ.get("EDU_CHECKPOINT_SETUP") == "1", "Explicit setup authorization required"
    assert (LOCAL / "postgres/PG_VERSION").read_text().strip() == "16", "Expected private PG16 cluster"
    owner_password = private_file(LOCAL / "postgres-owner.password")
    owner_passfile = LOCAL / "postgres-owner.pgpass"
    private_file(owner_passfile, f"127.0.0.1:5433:*:education_agent_owner:{owner_password}")
    runtime_password = private_file(LOCAL / "checkpoint.password")
    runtime_passfile = LOCAL / "checkpoint.pgpass"
    private_file(runtime_passfile, f"127.0.0.1:5433:{DATABASE}:{ROLE}:{runtime_password}")
    private_file(LOCAL / "namespace.secret")
    with psycopg.connect(host="127.0.0.1", port=5433, user="education_agent_owner", dbname="postgres",
                         passfile=str(owner_passfile), connect_timeout=5, autocommit=True) as connection:
        assert connection.execute("SHOW log_statement").fetchone()[0] == "none", "Do not provision passwords with SQL statement logging enabled"
        role = connection.execute("SELECT rolname,rolsuper,rolcreatedb,rolcreaterole,rolreplication FROM pg_roles WHERE rolname=%s", (ROLE,)).fetchone()
        if role is None:
            connection.execute(sql.SQL("CREATE ROLE {} LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION PASSWORD {}")
                               .format(sql.Identifier(ROLE), sql.Literal(runtime_password)))
        else:
            assert role[1:] == (False, False, False, False), "Runtime role privileges differ; refusing automatic changes"
        database = connection.execute("SELECT pg_get_userbyid(datdba) FROM pg_database WHERE datname=%s", (DATABASE,)).fetchone()
        if database is None:
            connection.execute(sql.SQL("CREATE DATABASE {} OWNER {} ENCODING 'UTF8'").format(sql.Identifier(DATABASE), sql.Identifier(ROLE)))
        else:
            assert database[0] == ROLE, "Database owner differs; refusing takeover"
        # 仅这个新建的私有集群：runtime不能进入管理员/模板数据库。
        for name in ("postgres", "template1", DATABASE):
            connection.execute(sql.SQL("REVOKE CONNECT ON DATABASE {} FROM PUBLIC").format(sql.Identifier(name)))
    with psycopg.connect(host="127.0.0.1",port=5433,user=ROLE,dbname=DATABASE,
                         passfile=str(runtime_passfile),connect_timeout=5) as connection:
        assert connection.execute("SELECT current_user").fetchone()[0] == ROLE
    uri = f"postgresql://{ROLE}@127.0.0.1:5433/{DATABASE}?" + urlencode({"passfile":str(runtime_passfile)})
    print(json.dumps({"databaseUrlWithoutPassword":uri, "namespaceSecretFile":str(LOCAL / "namespace.secret"),
                      "privateClusterPort":5433,"runtimeSuperuser":False,"credentialsPrinted":False},ensure_ascii=False))


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(json.dumps({"setupFailed":True,"errorType":type(error).__name__,"credentialsPrinted":False}))
        raise SystemExit(1)
