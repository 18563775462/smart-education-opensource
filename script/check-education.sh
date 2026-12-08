#!/usr/bin/env bash
# Non-live checks shared by local development and CI. No migration, deployment,
# paid model call, or live-test script is invoked here.
set -euo pipefail
task_repo_dir=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$task_repo_dir"

task_python() {
  if [[ -n "${EDU_PYTHON_BIN:-}" ]]; then
    printf '%s\n' "$EDU_PYTHON_BIN"
  elif [[ -x "$task_repo_dir/$1/.venv/bin/python" ]]; then
    printf '%s\n' "$task_repo_dir/$1/.venv/bin/python"
  else
    printf '%s\n' python3
  fi
}

case "${1:-all}" in
  java)
    task_maven_args=(-B -ntp)
    if [[ "${EDU_MAVEN_OFFLINE:-0}" == 1 ]]; then task_maven_args+=(-o); fi
    # Provider demos require external credentials. Select product and changed
    # shared security tests; genuine MySQL tests remain explicitly skipped.
    env -u EDU_SNAPSHOT_MYSQL_TEST -u EDU_WRONG_VIEW_MYSQL_TEST \
      mvn "${task_maven_args[@]}" -pl yudao-server -am \
      '-Dtest=Edu*Test,Education*Test,ApiAccessLogInterceptorTest,FileServiceImplTest,AdminServerConfigurationTest' \
      -Dsurefire.failIfNoSpecifiedTests=false verify
    ;;
  frontend)
    cd yudao-ui/yudao-ui-admin-vben-master
    pnpm exec vitest run --dom apps/web-ele/src internal/vite-config/src/plugins/archiver.test.ts
    pnpm --filter @vben/web-ele typecheck
    # Do not overwrite a running preview's dist or the last release package.
    task_frontend_output=$(mktemp -d "${TMPDIR:-/tmp}/education-pc-check.XXXXXX")
    VITE_GLOB_API_URL=/admin-api VITE_AGENT_V2_API_URL=/agent-v2-api \
      VITE_BASE_URL='' VITE_APP_API_ENCRYPT_ENABLE=false \
      VITE_APP_API_ENCRYPT_REQUEST_KEY='' VITE_APP_API_ENCRYPT_RESPONSE_KEY='' \
      pnpm --filter @vben/web-ele exec vite build --mode production --outDir "$task_frontend_output"
    printf 'Verified PC build: %s\n' "$task_frontend_output"
    ;;
  agent)
    task_python_bin=$(task_python agent-v2)
    cd agent-v2
    "$task_python_bin" -m pip check
    "$task_python_bin" -m ruff check src tests
    # 覆盖率门禁：防止零覆盖的孤岛模块（如未接线的编排器）悄悄进主干。
    "$task_python_bin" -m pytest -q --cov=src/education_agent_v2 --cov-branch --cov-fail-under=75
    ;;
  agent-live)
    shift
    task_python_bin=$(task_python agent-v2)
    "$task_python_bin" script/education_agent_workflow_live.py "$@"
    ;;
  reranker)
    task_python_bin=$(task_python rag-reranker)
    cd rag-reranker
    "$task_python_bin" -m pip check
    "$task_python_bin" -m ruff check reranker_service tests
    "$task_python_bin" -m pytest -q
    ;;
  tools)
    task_python_bin=$(task_python agent-v2)
    "$task_python_bin" -m pytest script/test_education_*.py deploy/education/test_release.py -q
    node deploy/education/test-frontend-proxy.mjs
    ;;
  mobile)
    cd yudao-app-flutter
    "${EDU_DART_BIN:-dart}" format --output=none --set-exit-if-changed lib test
    "${EDU_FLUTTER_BIN:-flutter}" analyze --no-pub
    "${EDU_FLUTTER_BIN:-flutter}" test --no-pub --reporter compact
    ;;
  all)
    for task_component in java frontend agent reranker tools mobile; do
      bash "$task_repo_dir/script/check-education.sh" "$task_component"
    done
    ;;
  *)
    printf 'Usage: bash script/check-education.sh [all|java|frontend|agent|agent-live|reranker|tools|mobile]\n' >&2
    exit 2
    ;;
esac
