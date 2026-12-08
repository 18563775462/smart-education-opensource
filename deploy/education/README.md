# 智慧教育 Docker 部署（Ubuntu 22.04 / x86_64）

> 构建前端时请通过 `EDU_PUBLIC_ORIGIN` 指定部署域名，不要把本机地址写进产物；本地开发使用 `.env` 配置后端地址即可。

此包是可迁移的 PC + 后端 + Agent V2 部署包，不是“已完成生产上线验收”的声明。
镜像不包含学校数据、已有账号、API Key、数据库密码或本机配置。原有数据和运行环境未删除。
移动端安装包不属于 Docker 镜像；已有 Flutter App 可在修改 API 地址后单独构建发布。

## 1. 服务器要求

- `uname -m` 必须为 `x86_64`。Ubuntu 22.04 不代表 CPU 架构；`aarch64` 需另行构建。
- 建议 8 核、至少 16 GB 内存，生产建议 24 GB；SSD 可用空间至少 60 GB，另留数据库/附件/备份空间。
- 安装 Docker Engine 和 Compose 插件；不需要在宿主机安装 Java/Node/Python。
- 镜像含 Java 25、Element Plus Nginx、Python 3.13 Agent V2、CPU BGE reranker，以及 MySQL 9.6、Redis 7.4、PostgreSQL 16、Qdrant 1.19。
- 使用 HTTPS 域名和可信反向代理。默认只监听服务器 `127.0.0.1:8080`；不向公网开放数据库/48080/48090/48091/6333/6334。

## 2. 导入镜像与准备配置

将整个交付目录上传至服务器的私有目录，先核对校验和：

```bash
sha256sum -c SHA256SUMS
docker load -i images-linux-amd64.tar.gz
tar -xzf deployment.tar.gz
cd education
tar -xzf ../reranker-model.tar.gz
cp .env.example .env
```

编辑 `.env`：设置 `PUBLIC_ORIGIN` 为实际 HTTPS 域名；`DEEPSEEK_MODEL_ID` 为数据库中已启用的 DeepSeek 模型编号。
默认编号 3 只对应当前开发数据，不能假设其他数据库相同。

生成服务器专属密码（脚本不覆盖已有文件，也不输出密码）：

```bash
sudo python3 init-secrets.py
python3 configure-edge.py
docker compose config --quiet
```

脚本提示的 **MyBatis 加密密钥必须与原数据库一致**，否则已加密配置无法解密。不要使用 `--new-database` 迁移已有库。
`secrets/` 不提交 Git，不发送给第三方；离线加密备份并限制服务器访问。Agent namespace/DSN/rerank token 的文件须 UID/GID 10001、0600。
`init-secrets.py` 会创建 `secrets/java/education.agent.runtime-key`，同一个私有文件挂载给 Java 和 Agent。已有部署先重跑脚本补齐文件，重新生成网关配置，再同时升级两个服务。公网网关会清除客户端传来的运行服务凭证头。
继续使用已有 Agent checkpoint 时，需安全迁移原 namespace secret，并用相同逻辑命名空间恢复 PG 数据；不要生成新 secret 后声称历史 checkpoint 完整可用。

## 3. 先迁移最新业务数据，再启动应用

此包刻意不附带业务 SQL 数据；仅启动空数据库不能得到现有菜单、账号、教育表和测试成绩。
从当前实际使用的“最新教育库”做逻辑备份，保留所有菜单、学校/教师/学生/任课/监护关系、成绩和 AI 配置，不混用旧教育库。
使用 MySQL 9.6 客户端导出，建议 `--single-transaction --set-gtid-purged=OFF --no-tablespaces`，部署前先验证备份可恢复；SQL 必须通过私有通道传输。
不要直接复制 Mac MySQL 数据目录，也不要降级导入 MySQL 8。此 Compose 对新数据目录固定 `lower_case_table_names=1`，兼容 Mac 大小写不敏感的表名；已有卷不能修改该参数。

```bash
docker compose up -d mysql redis postgres qdrant
# 等待 mysql 健康后；以下只操作新部署的 education 库，文件为私有完整逻辑备份。
docker compose exec -T mysql sh -ec 'MYSQL_PWD="$(cat /run/secrets/mysql-password)" exec mysql -u education "$MYSQL_DATABASE"' < /private/path/education.sql
docker compose exec -T mysql sh -ec 'MYSQL_PWD="$(cat /run/secrets/mysql-password)" exec mysql -u education "$MYSQL_DATABASE"' < education_agent_approval.sql
docker compose exec -T mysql sh -ec 'MYSQL_PWD="$(cat /run/secrets/mysql-password)" exec mysql -u education "$MYSQL_DATABASE"' < education_agent_context_summary.sql
```

导入后核对业务表行数、学校租户、账号/角色、任课/监护关系和考试成绩。备份若含 `CREATE DATABASE`、`USE`、DEFINER、存储过程或系统权限语句，需要先审阅并按目标库调整，不能盲目执行。
已有 PostgreSQL Agent checkpoint 使用 `pg_dump/pg_restore` 单独迁移到 `education_agent`，新用户不是超级用户。
升级已有库时，在启动新版后端前执行可重复运行的 `education_agent_approval.sql` 和 `education_agent_context_summary.sql`。发布包将两份 SQL 放在 Compose 同级目录。已执行过旧版脚本的数据库也要重跑，以加入草案去重索引和题目续接字段。旧草案保留，新审批从草案卡片重新发起。

## 4. 附件、向量与模型

- **附件**：检查数据库 `infra_file_config`。本地文件模式须把原附件复制到 `uploads` 卷，并把对应 `basePath` 改为 `/app/uploads`、公开业务域名改为新域名。S3/MinIO 则保留私有凭据及桶策略，单独验证。不要全库替换私有文件 URL，不要公开树洞/学生附件目录。
- **Qdrant**：迁移现有 collection snapshot，或在后台用原知识文件重新向量化；关系库不是向量索引的替代品。无 snapshot 时 RAG 不会自动拥有旧向量。
- **Embedding**：AI 控制台的 embedding API URL 不得仍为 Mac 的 `127.0.0.1:11434`。使用本地 Ollama 时改为 `http://ollama:11434`，启动 `docker compose --profile embedding up -d ollama`，拉取原知识库使用的同名模型。可选 Ollama 镜像/embedding 权重不在离线镜像包，需联网获取。
- **Reranker**：交付包单独附带固定 revision 的 BGE v2-m3 权重（约 2.27 GB），启动时校验全部文件哈希，只读加载，不自动下载。它与 Java 共享网络命名空间以保留 loopback 安全限制。
- **DeepSeek**：保留数据库中已创建的 DeepSeek API Key/模型和授权关系；V2 只通过 Java 模型代理，未配置 OpenAI 回退。若库中 key 使用 `${DEEPSEEK_API_KEY}` 占位符，请在 `secrets/java/DEEPSEEK_API_KEY` 私密文件提供值，root:root/0444（父目录私有）。不要写入镜像、命令行或公开 `.env`。
- **OCR/多模态**：完整 OCR SDK 在镜像中，但默认未启用第三方托管 OCR，未配置 token 不能声称 OCR 可用。启用方式见 `README-agent-container.md`。DeepSeek 文本模型不等于原生视觉模型；图片经已配置 OCR/附件流程处理。

## 5. 启动与验收

```bash
docker compose up -d
docker compose ps
curl -f http://127.0.0.1:8080/healthz
docker compose exec server curl -fsS http://127.0.0.1:48080/actuator/health
docker compose exec agent-v2 python -c 'import urllib.request; print(urllib.request.urlopen("http://127.0.0.1:48090/api/v2/education-agent/health").read().decode())'
```

公网反向代理将 HTTPS 域名转发到 `127.0.0.1:8080`，须支持 WebSocket、上传 110 MB、SSE 禁止缓冲/压缩、读超时至少 300 秒。
`configure-edge.py` 从 `.env` 的 `PUBLIC_ORIGIN` 生成 `nginx-runtime.conf`，将 API 和 WebSocket 的 Host/Proto/Port 固定为自己的 HTTPS 域名，清除外部伪造的转发头。更换域名后需重新运行并重启前端。外层反向代理还应校验域名白名单，不可无条件信任公网自带 `Forwarded` 头。
首次启动 Java/CPU reranker 需要等待。`healthz` 只证明 Nginx 存活，不代表数据库迁移、模型调用或全流程已验收。

滚动升级时先更新 Java，再更新 Agent V2。发布配置默认拒绝旧版 Java 返回的教职工空工具名单。

上线前必须实际通过：三角色登录、不同租户/班级/监护关系越权拒绝、真实 DeepSeek 多轮 SSE/停止/切换会话、RAG 引用和重排、作业/成绩/扫描/上传下载核心流程、数据备份恢复与 HTTPS 安全检查。
Agent 健康接口 `productionReady=false` / `releaseAcceptance=NOT_VERIFIED` 是保留的上线验收边界，不应为了展示成功而移除。

题库写入验收须用有权限的测试账号，在同一会话先发送“生成一个题目”，再发送“加入到题库”。核对草案确实引用原题，确认草案后从题库读取新记录，核对题干、答案及分类；确认前和取消后均应没有新增。缺少知识点、未生成草案、仍待确认或缺少写入回执时，题库写入验收记为未通过。发布记录须分别写明服务健康检查结果和业务写入验收结果。

## 6. 升级、回滚与注意事项

- `docker compose down` 保留命名卷；**不要执行 `down -v` 或清理这些卷**。
- 更新代码应换新镜像 tag 并备份数据库、上传文件、Qdrant、PG 和私有 secrets；镜像回滚不会自动回滚数据库迁移。
- Docker 日志已限额；应用日志在 `server-logs`，另配置日志轮转和脱敏保留期限。
- 不包含厂商离线推送、移动端上架、管理员移动后台和未完成的业务验收；不能将本次镜像打包等同于这些工作已完成。

从源码重建：安装本项目 JDK25/Maven、Node/pnpm、Agent Python venv + PyYAML 后执行 `bash deploy/education/build.sh`，再执行 `python3 deploy/education/export-release.py`。构建脚本跳过单测，测试应在交付前独立执行并记录。
