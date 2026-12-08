"""只读验证本项目独立PG的持久行、SCRAM认证与运行角色权限，不打印凭据。"""
import json
from pathlib import Path

import psycopg

from education_agent_v2.config import get_settings


def main():
    settings = get_settings()
    assert settings.checkpoint_database_url and settings.namespace_secret_configured()
    checks = []
    with psycopg.connect(settings.checkpoint_database_url, connect_timeout=5) as connection:
        row = connection.execute("SELECT current_user, inet_server_port()").fetchone()
        assert row == ("education_agent_runtime", 5433)
        checks.append("只连接独立5433集群和指定运行角色")
        row = connection.execute("SELECT rolsuper,rolcreatedb,rolcreaterole,rolreplication FROM pg_roles WHERE rolname=current_user").fetchone()
        assert row == (False, False, False, False)
        checks.append("运行角色无超级用户/建库/建角色/复制权限")
        count = connection.execute("SELECT COUNT(*) FROM checkpoints").fetchone()[0]
        assert count > 0
        checks.append("真实检查点记录已落库")
    try:
        psycopg.connect(settings.checkpoint_database_url, password="invalid-synthetic-password", connect_timeout=5).close()
        raise AssertionError("Wrong password accepted")
    except psycopg.OperationalError as error:
        # libpq连接建立阶段可能不提供sqlstate；只接受明确的认证失败，不把网络故障当通过。
        assert error.sqlstate == "28P01" or (error.sqlstate is None and "password authentication failed" in str(error))
        checks.append("错误密码被真实SCRAM认证拒绝")
    password = (Path(__file__).resolve().parents[1] / "agent-v2/local/checkpoint.password").read_text().strip()
    try:
        psycopg.connect(settings.checkpoint_database_url, dbname="postgres", password=password, connect_timeout=5).close()
        raise AssertionError("Runtime connected to admin database")
    except psycopg.OperationalError as error:
        assert error.sqlstate == "42501" or (error.sqlstate is None and "permission denied for database" in str(error))
        checks.append("正确密码也不能连接管理员数据库")
    print(json.dumps({"passedCount":len(checks),"passed":checks,"checkpointCount":count,"writes":0},ensure_ascii=False,indent=2))


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(json.dumps({"failed":True,"errorType":type(error).__name__,"credentialsPrinted":False}))
        raise SystemExit(1) from None
