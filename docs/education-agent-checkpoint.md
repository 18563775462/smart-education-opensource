# Agent V2 本机持久检查点与恢复验收

2026-10-25。本页记录运行底座，不是自主后台任务或全项目上线完成声明。

## 已配置的边界

- 使用已安装的PostgreSQL16.14，另建本项目私有集群 `agent-v2/local/postgres`，只监听127.0.0.1:5433。原5432集群及farm等数据库没有改动。
- 角色 `education_agent_runtime` 仅拥有检查点库 `education_agent_checkpoint`，无超级用户、建库、建角色和复制权限；不能连接新集群的postgres管理员库。Host认证为SCRAM，错误密码已实测拒绝，不是trust认证。
- 所有随机密码、pgpass、namespace secret文件均在忽略目录 `agent-v2/local/`，权限0600，目录0700。`.env`只含带passfile路径的无密码URI和namespace文件路径。不得把这些文件、实际连接密码或数据库卷提交Git/静态资源。
- `AGENT_V2_CHECKPOINT_DATABASE_URL` 配置后使用真实 `AsyncPostgresSaver`，初始化失败不退回内存；使用弱/占位namespace secret时拒绝启动。运行角色可以创建本库检查点表，不等于教育业务管理员。

## 稳定身份与隔离

Java V2 `/identity` 额外返回后端当前登录身份的 `userId`。Python只信此响应，不能接受客户端自报的principal。内部检查点HMAC按版本、tenantId、稳定userId生成；刷新token不会改变命名空间，换账号或换租户仍不同。Bearer只在本次HTTP Header/运行上下文中使用，不作为检查点键或持久凭据。

持久模式下，若旧后端不返回 userId，聊天和续传入口返回 503。Java 会话历史是对话历史的事实来源，PostgreSQL 保存单轮图执行状态。新版审批编号、决定和结果保存在 Java 业务库，审批恢复与 Python 进程或 PostgreSQL 检查点无关。升级后可以从仍待确认的旧草案重新发起审批。

审批后的分析使用原始图检查点中的计划和草案编号。Java 返回审批来源和各草案的已确认状态，Agent 仅恢复只读步骤。PostgreSQL 对同一原始轮次排他执行，Java 保存一条关联原助手消息的分析结果。运行实例退出后，已登录客户端可按同一审批编号请求续跑。

`checkpointPersistent`检查实际装载的Postgres saver；不能只填写一条URL就声称持久化。`runtimeConfigurationReady`表示运行底座配置，旧`productionReady=false`、`releaseAcceptance=NOT_VERIFIED`明确全项目发布未验收。

## 本机初始化与启动

首次使用独立集群的步骤已在本机执行：

1. 在私有目录生成随机owner密码文件（0600，不能覆盖已有值）。
2. 用已有 `postgresql@16/bin/initdb` 初始化专用目录，`--username=education_agent_owner --auth-local=peer --auth-host=scram-sha-256 --pwfile=<私有文件>`；不能指向原5432数据目录。
3. `pg_ctl`启动该私有目录，固定5433、127.0.0.1和本项目socket目录。
4. 显式运行 `EDU_CHECKPOINT_SETUP=1 agent-v2/.venv/bin/python script/configure-agent-checkpoint.py`，创建受限role/数据库及随机文件。脚本拒绝接管所有者不符的数据库或扩大权限的已有role，不重置密码。
5. 将脚本输出的无密码URI和namespace文件路径配置到本机忽略的 `.env`，保持模型ID3（DeepSeek）和60秒模型超时。

后续从仓库根目录启动：

```sh
bash script/start-agent-v2.sh
```

此脚本只检查/启动本项目私有集群，再运行V2；不会重启或改动5432，也不会下载模型。凭据轮换和namespace密钥轮换需另行迁移方案，不能随机换namespace后声称旧检查点可恢复。

## 旧版审批图的历史恢复证据

- prepare：`education_checkpoint_restore_live.py prepare`，8项通过，创建会话993273、草案9000000020、审批 `821191e3-0ef4-4dcb-ba92-7cdb728bc7f8`。没有确认写入正式计划。
- 真实V2进程 **53260停止 → 57554启动**；检查点库保持运行，不用同一进程内的内存替身冒充重启恢复。
- resume：新进程重新登录、再次签发不同token后恢复；12项通过。其他教师404、篡改租户403，原账号恢复并拒绝审批，Java草案状态3取消且保留；重复恢复409，正式学习计划仍为0。
- 启动脚本又实测一次57554→68814重启，沿用原私有PG集群，已完成审批仍返回409；不是仅有shell语法检查。
- 独立PG只读验证5项通过：真实表中已有检查点记录、运行角色权限受限、错误密码拒绝、正确密码也不能进入管理员库。连接建立失败时SQLSTATE可能为空，脚本只接受明确认证/权限错误，不把连接超时当成通过。
- V2单元测试124项、Java教育/AI相关304项通过；新增身份、token轮换、客户端伪造principal、弱密钥、设置repr脱敏和健康检查不虚报等回归。原有模拟扫描测试补上真实身份契约替身。

当前脚本可验证新版审批在 Python 重启、令牌轮换后仍能恢复，同一决定返回原回执。密码从环境变量提供。

```sh
python3 script/education_checkpoint_restore_live.py prepare > /tmp/checkpoint-prepare.json
# 明确停止并启动当前V2进程，记录前后PID；不能只等待HTTP观察超时就擅自重启。
python3 script/education_checkpoint_restore_live.py resume /tmp/checkpoint-prepare.json
cd agent-v2
PYTHONPATH=src .venv/bin/python ../script/education_checkpoint_storage_live.py
```

前两个脚本需 `EDU_SCAN_CREATE_TEST_DATA=1` 和 `EDU_TEST_PASSWORD`；只保留合成会话/草案，恢复时取消，不确认业务写、不删除记录。完整报告保存在 `outputs/education-rag-20261025/`。

## 仍未完成

检查点持久化不等于后台任务：当前SSE请求关闭仍可能取消当前图执行。任务创建/持久队列、脱离浏览器运行、租约/重试/幂等、撤权与过期凭据、事件回放、任务中心、保留与清理、备份恢复、生产外部密钥管理仍需后续实现及验收。不得因为health配置项变绿就标记阶段5或全项目完成。

本轮另发现并关闭本地Java模拟登录入口；真实登录账号不重置，后续令牌边界脚本覆盖调试token、伪造token、无token及租户篡改。原5432的开发认证策略未变，不能据本项目新集群就声称整机所有数据库已加固。
