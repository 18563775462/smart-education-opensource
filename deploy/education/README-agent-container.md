# Agent V2 与本地 reranker 容器

目标是把现有能力打包为 `linux/amd64` 镜像，部署主机为 Ubuntu 22.04；不是把开发机的 macOS Python 环境搬进去。两个镜像统一使用官方 `python:3.13.13-slim-bookworm`，固定官方 manifest-index digest `sha256:355bfa66770995d7e9a0da4b3473b44d0cb451f6b56f5615ad9c39e3c4eca03f`（amd64 子 manifest `sha256:f576b530293e74140ea91d262232648d5c4f45640a95ec447757701bfcacf034`）。容器的 Debian 用户态不要求宿主系统也为 Debian；宿主运行内核与 Docker，容器携带 Python 和运行库。

不包含数据库数据、Mac `.venv`、本机配置、任何密钥、模型权重或用户附件。只接 Agent V2 / Agentic RAG，不接第一版。这里的镜像构建与健康检查不等于三端移动端验收或生产上线验收。

## 最小构建上下文

由主打包脚本使用白名单生成 `deploy/education/staging/`，不得把仓库根目录直接用作上下文。`COPY` 只引用下面这些条目：

| staging 内路径 | 源文件 |
| --- | --- |
| `agent-src/requirements-container.lock` | `deploy/education/agent-requirements-linux-amd64-py313.lock` |
| `agent-src/pyproject.toml` | `agent-v2/pyproject.toml` |
| `agent-src/README.md` | `agent-v2/README.md` |
| `agent-src/src/education_agent_v2/**/*.py` | `agent-v2/src/education_agent_v2/` 下 Python 源码，排除 `__pycache__`、`.pyc` |
| `agent-src/src/education_agent_v2/skills/*.md` | 角色技能指引，供启用技能时按角色加载 |
| `reranker-src/requirements-container.lock` | `deploy/education/reranker-requirements-linux-amd64-py313.lock` |
| `reranker-src/reranker_service/*.py` | `rag-reranker/reranker_service/` 下 Python 源码 |
| `reranker-src/model-manifest.json` | `rag-reranker/model-manifest.json` |

Dockerfile 通过 `-f deploy/education/agent.Dockerfile` / `reranker.Dockerfile` 单独指定，不要求拷入上下文。禁止 `.env`、`.env.*`、`local/`、`models/`、`data/`、日志、数据库导出、测试附件、`*.pem`、`*.key` 及其他本机凭据进入上下文。

```sh
docker buildx build --platform linux/amd64 --load \
  -f deploy/education/agent.Dockerfile \
  -t education-agent-v2:20261026 deploy/education/staging
docker buildx build --platform linux/amd64 --load \
  -f deploy/education/reranker.Dockerfile \
  -t education-reranker:20261026 deploy/education/staging
```

在 arm64 Mac 上上述构建需要 Docker 的 amd64 仿真；镜像不是 arm64 镜像。CPU 重排模型仅单 worker，内存有限时顺序构建/启动，不同时跑多份权重。

## 依赖与构建验证

`.in` 为人工维护的直接依赖输入，`.lock` 是 `uv 0.13.5` 针对 Python 3.13.13 / `x86_64-manylinux_2_36` 单独解析的完整运行版本固定（Agent 104 包、reranker 41 包），不是 macOS freeze。构建只安装二进制 wheel，拒绝意外源码编译；每个镜像执行 `pip check` 与真实模块导入，并把实际 `pip freeze --all` 保留在 `/opt/venv/requirements-linux-amd64-py313.freeze`。基础镜像、版本与 CPU Torch wheel 固定；目前其他 PyPI wheel 未逐个要求 hash、APT 未使用快照仓库，因此不把它宣称为所有操作系统包逐字节可重现的供应链。

Agent 镜像保留 `paddleocr==3.7.0` 和 `paddlex==3.7.2` 的锁定依赖，构建验证 SDK 可以导入。业务判卷直接使用飞桨托管 HTTP API，镜像内无本地 PaddlePaddle 推理引擎或 OCR 权重。`PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK=True` 用于构建时的 SDK 导入。

reranker 使用官方 PyTorch CPU wheel `torch==2.14.1+cpu`，CPython 3.13 / manylinux 2.28 / x86_64，SHA256 `331fa474e26e428e2e6af1143b2fdab19cee492d7d21897b8899ce1c14755662`；不安装 PyPI 的 CUDA 依赖，不使用 macOS Torch。`transformers==5.20.2`。构建验证 `torch.version.cuda is None` 和固定模型 manifest，但不加载 2.27 GB 权重、不执行模型推理。

不连接任何服务的镜像 smoke：

```sh
docker run --rm --platform linux/amd64 --network none \
  --entrypoint /opt/venv/bin/python education-agent-v2:20261026 \
  -c 'from paddleocr import AsyncPaddleOCRClient; from education_agent_v2.main import app; import psycopg; assert AsyncPaddleOCRClient and app'
docker run --rm --platform linux/amd64 --network none \
  --entrypoint /opt/venv/bin/python education-reranker:20261026 \
  -c 'import torch; from reranker_service.app import app; assert torch.__version__=="2.14.1+cpu" and torch.version.cuda is None and app'
```

需要更新依赖时显式重新解析、审阅完整版本差异，再在 Linux 镜像中验证；不得用本机 `pip freeze` 覆盖锁文件：

```sh
uv pip compile deploy/education/agent-requirements.in \
  --python-version 3.13.13 --python-platform x86_64-manylinux_2_36 \
  --only-binary :all: --no-header --no-annotate
uv pip compile deploy/education/reranker-requirements.in \
  --python-version 3.13.13 --python-platform x86_64-manylinux_2_36 \
  --only-binary :all: --no-header --no-annotate
```

## Agent V2 运行参数和密钥

非 root `UID:GID=10001:10001`。默认 Java 地址 `http://server:48080/admin-api`，仅一个 `yudao_proxy` 模型供应者；`AGENT_V2_YUDAO_MODEL_ID` 默认 `3`，部署时设置为目标 Java 数据库中已配置的 **DeepSeek** 正整数模型 ID。Python 镜像不含 DeepSeek API Key，也不允许通过 OpenAI Key 或 `model_providers` 偷偷回退到外部模型。API Key 仍由 Java 的模型配置管理。

必须私有只读挂载：

- `/run/secrets/agent-namespace`：32～256 字节可见 ASCII 稳定随机值，文件权限 `0600` 或 `0400`，不可是符号链接，容器 UID 10001 可读。更换会改变历史 checkpoint 命名空间，不能每次启动随机生成。
- `/run/secrets/java/education.agent.runtime-key` 由 `init-secrets.py` 生成。Java 和 Agent 只读挂载同一文件，用于会话写入和工具审计。此文件使用 UID 10001 和 `0600`，其值独立于检查点命名空间。
- `/run/secrets/agent-checkpoint-url`：一行完整 PostgreSQL 16 DSN，权限 `0600` 或 `0400`，属主 UID 10001，不是符号链接，最多 8192 字节。文件位于仓库外，由运维预先创建，不能把真实 DSN 写进镜像或命令行。

原 `Settings` **不原生支持** `checkpoint_database_url_file`。镜像内 `/usr/local/bin/agent-container-entrypoint.py` 在启动时安全读取 `AGENT_V2_CHECKPOINT_DATABASE_URL_FILE`，再通过当前进程环境传给原有 Settings，不打印内容；文件无效会以固定提示停止。不要绕过入口启动 Uvicorn，否则不会加载此文件。完整 DSN 可用百分号编码的密码，也可使用 libpq 的 `passfile=/run/secrets/checkpoint.pgpass` 参数；后者还须挂载 UID 10001 私有可读的 `0600` pgpass 文件，不能使用公开默认口令。

使用宿主文件 bind mount 时，Linux 宿主将对应秘密文件设为 `10001:10001` 所有、`0600`，父目录可遍历，挂载 `read_only`；Docker Desktop 的文件权限映射必须实际验证。普通 Compose file-backed `secrets` 可能呈现 `0444` 且不执行 `uid/gid/mode`，不能通过放宽应用校验解决；应用必须继续拒绝宽权限秘密文件。

不要把 DSN/密码放在 build ARG、shell 历史、报告、Git 或日志。入口导出的 DSN 仍存在该容器进程内存/子进程环境；具备宿主 root/Docker 控制权的人仍可读取，不宣称抵御宿主管理员。

建议根文件系统只读、`cap_drop: [ALL]`、`no-new-privileges`，`/tmp` 提供有大小上限的私有 tmpfs（临时 OCR 文件与 SDK 缓存需要写入），限制 CPU/内存。只允许前端网关/Java 的必要网络访问；不要把 48090 直接暴露到公网。保留正常用户 Bearer 与租户身份转发，不用通用服务账号替换业务鉴权。

健康接口 `/api/v2/education-agent/health` 必须返回 `UP`，且 checkpoint 持久化、命名空间和运行配置均就绪。启动会连接 PostgreSQL 并初始化表。模型、OCR、RAG 和用户权限需要用真实测试租户独立验收。

启用托管 OCR 时，将已安全保存的 AI Studio Token 文件安装到部署目录的 `secrets/paddleocr-token`，属主为 `10001:10001`，权限为 `0600`。覆盖配置仅把该文件以只读方式挂到 Agent V2。

```bash
sudo install -m 0600 -o 10001 -g 10001 /path/to/private/paddleocr-token secrets/paddleocr-token
docker compose -f compose.yaml -f paddleocr.compose.yaml up -d agent-v2
```

首次启用后用合成扫描件验证 OCR 和原轮次恢复。使用自定义服务地址时，服务需兼容飞桨任务的批次查询接口。

同一 PostgreSQL 数据库保存短期 SSE 事件和停止请求。Agent 数据库用户需能在启动时创建相关表和索引。已完成事件默认保留 120 秒，每轮默认最多保留 500 个事件，超过游标保留范围时客户端回到会话历史。Compose 的 `AGENT_STREAM_REPLAY_GRACE_SECONDS` 默认 30 秒，适用于同时发送 `requestId` 和 `resumeOnDisconnect=true` 的客户端。旧客户端继续在断线时取消。PC、桌面和 Flutter 的手动停止会另发鉴权请求，按原请求编号取消执行。

## reranker 权重与 loopback

只读挂载 `rag-reranker/model-manifest.json` 对应的固定快照至 `/models/bge-reranker-v2-m3`，不拷进镜像。公开权重文件容器 UID 10001 可读即可，目录需可遍历；不通过赋予模型目录写权限来解决。固定 revision `953dc6f6f85a1b2dbfca4c34a2796e7dde08d41e`，启动逐文件校验大小/哈希，只接受 safetensors，禁止 remote code 和运行时下载，缺失/变更则启动失败。

独立随机 reranker Token 文件只读挂载 `/run/secrets/reranker-token`，可见 ASCII 32～512 字节、私有 `0600` 或 `0400`、UID 10001 可读；Java 必须读取同一文件内容。不要复用用户 Bearer、数据库密码或 namespace secret，不把真实 Token 放在 compose 文本里。

Java 的现有安全规则只允许 `http://127.0.0.1:48091/v1/rerank`；因此 Compose 使用 `network_mode: service:server`，reranker 仅监听 `127.0.0.1:48091`，不添加 `ports`、不改成 `0.0.0.0`、不关闭 Java loopback 校验。Java 通过自己的挂载路径设置 `EDUCATION_AGENT_V2_LOCAL_RERANK_TOKEN_FILE` 并显式启用重排。共享网络命名空间不等于共享文件系统，两个容器分别挂载该 Token；Java 用户也必须有私有读取权限（可统一容器 UID，不能通过 `0644` 公开密钥）。

默认 CPU 2 线程、batch 2、最大 512 token、单并发推理，单 Uvicorn worker。启动期间哈希和加载约 2.27 GB 权重，探针给予 300 秒 startup 宽限；实际 amd64 仿真耗时仍需测量。`/health` 在模型真实加载之后才可用，但只证明本地配置/加载，不证明质量、容量或严格重排的端到端成功；仍需执行既有 RAG 质量与权限回归。

## 验收边界

本文件完成时已通过 Linux 目标平台的二进制依赖**解析**；Docker 真正安装、`pip check`、镜像 smoke、挂载权限、PG 启动、真实权重和 Java 链路以主打包流程的实测为准，不能把仅写了 Dockerfile 宣称为镜像构建成功。所有本机数据继续由原部署保留，镜像构建本身不连接数据库、不写 checkpoint、不调用模型，也不发布到镜像仓库或生产环境。
