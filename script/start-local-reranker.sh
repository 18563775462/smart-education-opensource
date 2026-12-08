#!/usr/bin/env bash
set -euo pipefail
task_repo_dir=$(cd "$(dirname "$0")/.." && pwd)
export RERANKER_MODEL_DIR="${RERANKER_MODEL_DIR:-$task_repo_dir/rag-reranker/models/bge-reranker-v2-m3}"
export RERANKER_TOKEN_FILE="${RERANKER_TOKEN_FILE:-$task_repo_dir/rag-reranker/local/rerank.token}"
export RERANKER_DEVICE="${RERANKER_DEVICE:-cpu}"
export RERANKER_CPU_THREADS="${RERANKER_CPU_THREADS:-2}"
if ! test -f "$RERANKER_MODEL_DIR/model.safetensors" || ! test -f "$RERANKER_MODEL_DIR/config.json"; then
  echo '本地固定版本重排权重尚未准备好；不会在运行期自动下载。' >&2
  exit 1
fi
if ! test -f "$RERANKER_TOKEN_FILE"; then
  echo '缺少本地重排服务密钥文件；请按部署文档生成，不要将密钥写入命令或URL。' >&2
  exit 1
fi
cd "$task_repo_dir/rag-reranker"
exec .venv/bin/uvicorn reranker_service.app:app --host 127.0.0.1 --port 48091 --no-access-log
