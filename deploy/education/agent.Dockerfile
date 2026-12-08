# syntax=docker/dockerfile:1
# Ubuntu 22.04 is the deployment HOST. The official Debian-based Python image
# brings its own compatible userspace; never copy a macOS venv into Linux.
ARG PYTHON_BASE=python:3.13.13-slim-bookworm@sha256:355bfa66770995d7e9a0da4b3473b44d0cb451f6b56f5615ad9c39e3c4eca03f
FROM ${PYTHON_BASE} AS dependencies
ENV PIP_DISABLE_PIP_VERSION_CHECK=1 PIP_NO_CACHE_DIR=1 \
    PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK=True \
    PADDLE_PDX_CACHE_HOME=/tmp/paddlex
RUN apt-get update && apt-get install -y --no-install-recommends \
      libgl1 libglib2.0-0 libgomp1 \
    && rm -rf /var/lib/apt/lists/*
COPY agent-src/requirements-container.lock /build/requirements.lock
RUN python -m venv /opt/venv \
    && /opt/venv/bin/python -m pip install --only-binary=:all: -r /build/requirements.lock \
    && /opt/venv/bin/python -m pip check \
    && /opt/venv/bin/python -m pip freeze --all > /opt/venv/requirements-linux-amd64-py313.freeze
COPY agent-src/pyproject.toml agent-src/README.md /build/project/
COPY agent-src/src/ /build/project/src/
RUN PYTHONPATH=/build/project/src /opt/venv/bin/python - <<'PY'
import importlib.metadata as metadata
import platform
import tomllib
from packaging.requirements import Requirement
from paddleocr import AsyncPaddleOCRClient
from education_agent_v2.main import app
from langgraph.checkpoint.postgres.aio import AsyncPostgresSaver
import psycopg
assert platform.machine() == 'x86_64', 'Build with --platform linux/amd64'
assert AsyncPaddleOCRClient and AsyncPostgresSaver and app and psycopg
for value in tomllib.load(open('/build/project/pyproject.toml', 'rb'))['project']['dependencies']:
    requirement = Requirement(value)
    assert metadata.version(requirement.name) in requirement.specifier, requirement.name
PY

FROM ${PYTHON_BASE} AS runtime
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 \
    PATH=/opt/venv/bin:$PATH PYTHONPATH=/app/src HOME=/tmp \
    PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK=True PADDLE_PDX_CACHE_HOME=/tmp/paddlex \
    AGENT_V2_YUDAO_BASE_URL=http://server:48080/admin-api \
    AGENT_V2_USE_YUDAO_MODEL_PROXY=true AGENT_V2_YUDAO_MODEL_ID=3 \
    AGENT_V2_OPENAI_API_KEY= AGENT_V2_MODEL_PROVIDERS=[] \
    AGENT_V2_THREAD_NAMESPACE_SECRET_FILE=/run/secrets/agent-namespace \
    AGENT_V2_RUNTIME_KEY_FILE=/run/secrets/java/education.agent.runtime-key \
    AGENT_V2_CHECKPOINT_DATABASE_URL_FILE=/run/secrets/agent-checkpoint-url \
    AGENT_V2_REQUEST_TIMEOUT_SECONDS=60 AGENT_V2_STREAM_HEARTBEAT_SECONDS=60
RUN apt-get update && apt-get install -y --no-install-recommends \
      libgl1 libglib2.0-0 libgomp1 \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 education \
    && useradd --uid 10001 --gid 10001 --no-create-home --home-dir /tmp education \
    && install -d -m 0755 /app
COPY --from=dependencies /opt/venv/ /opt/venv/
COPY agent-src/src/ /app/src/
COPY agent-src/pyproject.toml agent-src/README.md /app/
# Current Settings has no CHECKPOINT_DATABASE_URL_FILE setting. Resolve it only
# at process startup, never in a build ARG, layer, command argument or log.
RUN /usr/local/bin/python - <<'PY'
from pathlib import Path
Path('/usr/local/bin/agent-container-entrypoint.py').write_text('''import os
import stat
import sys
from pathlib import Path

os.umask(0o077)
try:
    path = Path(os.environ["AGENT_V2_CHECKPOINT_DATABASE_URL_FILE"])
    if not path.is_absolute():
        raise ValueError()
    fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW)
    with os.fdopen(fd, "rb") as source:
        info = os.fstat(source.fileno())
        if (not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid()
                or stat.S_IMODE(info.st_mode) & 0o077 or not 1 <= info.st_size <= 8192):
            raise ValueError()
        value = source.read(8193).decode("ascii").strip()
    if not value or "\\n" in value or "\\r" in value:
        raise ValueError()
    os.environ["AGENT_V2_CHECKPOINT_DATABASE_URL"] = value
    from education_agent_v2.config import get_settings
    settings = get_settings()
    providers = settings.resolved_model_providers()
    if (settings.yudao_base_url != "http://server:48080/admin-api"
            or not settings.use_yudao_model_proxy or settings.openai_api_key
            or len(providers) != 1 or providers[0].transport != "yudao_proxy"
            or providers[0].model_id is None or providers[0].model_id <= 0):
        raise ValueError()
    if (not settings.checkpoint_database_url or not settings.thread_namespace_secret_file
            or not settings.namespace_secret_configured() or not settings.runtime_key()):
        raise ValueError()
except Exception:
    sys.exit("Agent container configuration is missing or invalid; inspect private mounts and proxy settings")
os.execv("/opt/venv/bin/uvicorn", ["uvicorn", "education_agent_v2.main:app", "--host",
         "0.0.0.0", "--port", "48090", "--workers", "1", "--no-access-log"])
''')
PY
WORKDIR /app
USER 10001:10001
EXPOSE 48090
STOPSIGNAL SIGTERM
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
    CMD ["/opt/venv/bin/python", "-c", "import json,urllib.request; d=json.load(urllib.request.urlopen('http://127.0.0.1:48090/api/v2/education-agent/health',timeout=3)); assert d.get('status')=='UP' and d.get('runtimeConfigurationReady') is True and d.get('checkpointPersistent') is True"]
# Fail closed instead of silently starting in-memory checkpoints or an external
# model fallback. No connection/model/paid request occurs in the image build.
CMD ["/opt/venv/bin/python", "/usr/local/bin/agent-container-entrypoint.py"]
