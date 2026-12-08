#!/usr/bin/env bash
set -euo pipefail
task_repo_dir=$(cd "$(dirname "$0")/.." && pwd)
task_agent_dir="$task_repo_dir/agent-v2"
cd "$task_agent_dir"
if .venv/bin/python -c 'from education_agent_v2.config import get_settings; import sys; sys.exit(0 if get_settings().checkpoint_database_url else 1)'; then
  task_pg_ctl="${EDU_PG_CTL:-/opt/homebrew/opt/postgresql@16/bin/pg_ctl}"
  task_pg_data="$task_agent_dir/local/postgres"
  if ! test -f "$task_pg_data/PG_VERSION"; then
    echo '检查点已配置，但本机私有PG集群尚未初始化；停止，不退回内存。' >&2
    exit 1
  fi
  if ! "$task_pg_ctl" -D "$task_pg_data" status >/dev/null 2>&1; then
    "$task_pg_ctl" -D "$task_pg_data" -l "$task_agent_dir/local/postgres-server.log" \
      -o "-p 5433 -h 127.0.0.1 -k $task_agent_dir/local/postgres-socket" start
  fi
fi
exec .venv/bin/uvicorn education_agent_v2.main:app --host 127.0.0.1 --port 48090
