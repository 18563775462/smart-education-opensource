#!/usr/bin/env bash
set -euo pipefail
task_repo_dir=$(cd "$(dirname "$0")/.." && pwd)
cd "$task_repo_dir/agent-v2"
exec .venv/bin/python -m education_agent_v2.grading.worker
