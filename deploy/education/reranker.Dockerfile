# syntax=docker/dockerfile:1
ARG PYTHON_BASE=python:3.13.13-slim-bookworm@sha256:355bfa66770995d7e9a0da4b3473b44d0cb451f6b56f5615ad9c39e3c4eca03f
FROM ${PYTHON_BASE} AS dependencies
ENV PIP_DISABLE_PIP_VERSION_CHECK=1 PIP_NO_CACHE_DIR=1
COPY reranker-src/requirements-container.lock /build/requirements.lock
RUN python -m venv /opt/venv \
    && /opt/venv/bin/python -m pip install --only-binary=:all: -r /build/requirements.lock \
    && /opt/venv/bin/python -m pip check \
    && /opt/venv/bin/python -m pip freeze --all > /opt/venv/requirements-linux-amd64-py313.freeze
COPY reranker-src/reranker_service/ /build/reranker_service/
COPY reranker-src/model-manifest.json /build/model-manifest.json
RUN PYTHONPATH=/build /opt/venv/bin/python - <<'PY'
import json
import platform
import torch
from transformers import AutoModelForSequenceClassification, AutoTokenizer
from reranker_service.app import app
assert platform.machine() == 'x86_64', 'Build with --platform linux/amd64'
assert torch.__version__ == '2.14.1+cpu' and torch.version.cuda is None
assert AutoModelForSequenceClassification and AutoTokenizer and app
manifest = json.load(open('/build/model-manifest.json'))
assert manifest['repository'] == 'BAAI/bge-reranker-v2-m3'
assert manifest['revision'] == '953dc6f6f85a1b2dbfca4c34a2796e7dde08d41e'
PY

FROM ${PYTHON_BASE} AS runtime
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 \
    PATH=/opt/venv/bin:$PATH PYTHONPATH=/app HOME=/tmp \
    HF_HUB_OFFLINE=1 TRANSFORMERS_OFFLINE=1 HF_HOME=/tmp/huggingface \
    TOKENIZERS_PARALLELISM=false \
    RERANKER_MODEL_DIR=/models/bge-reranker-v2-m3 \
    RERANKER_TOKEN_FILE=/run/secrets/reranker-token \
    RERANKER_DEVICE=cpu RERANKER_CPU_THREADS=2 \
    RERANKER_BATCH_SIZE=2 RERANKER_MAX_LENGTH=512
RUN groupadd --gid 10001 education \
    && useradd --uid 10001 --gid 10001 --no-create-home --home-dir /tmp education \
    && install -d -m 0755 /app
COPY --from=dependencies /opt/venv/ /opt/venv/
COPY reranker-src/reranker_service/ /app/reranker_service/
COPY reranker-src/model-manifest.json /app/model-manifest.json
WORKDIR /app
USER 10001:10001
STOPSIGNAL SIGTERM
# Startup verifies every mounted weight hash and loads the real model. This
# proves local prerequisites, not ranking quality or full release readiness.
HEALTHCHECK --interval=30s --timeout=5s --start-period=300s --retries=3 \
    CMD ["/opt/venv/bin/python", "-c", "import json,urllib.request; d=json.load(urllib.request.urlopen('http://127.0.0.1:48091/health',timeout=3)); assert d.get('status')=='UP' and d.get('model')=='BAAI/bge-reranker-v2-m3' and d.get('device')=='cpu'"]
# Shares server's network namespace so the existing Java loopback allowlist is
# unchanged. Do not publish this port or bind it to 0.0.0.0.
CMD ["/opt/venv/bin/uvicorn", "reranker_service.app:app", "--host", "127.0.0.1", "--port", "48091", "--workers", "1", "--no-access-log"]
