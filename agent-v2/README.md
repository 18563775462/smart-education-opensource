# 智慧教育 Agent V2

教育对话通过 Agent V2 入口编排，Java 管理业务数据和授权。独立 PostgreSQL 保存图检查点、短期 SSE 事件和运行回执。

## 历史 Agent 盘点（非当前工具总数）

原系统共有 8 个逻辑 Agent：1 个总协调器，以及文件视觉、知识库、学情分析、教务执行、权限审查、学生、家长 7 个专项 Agent。教育工具共 38 个，覆盖身份、成绩、学情、错题、学习计划、考位、课表、任课、考试、题库、教师、学生、HRM、RAG 和受控写草案。

以上是早期盘点；当前V2集合已扩展，实际入口及当前账号可用工具以源码catalog和 `GET /tools` 为准，不由这段历史数量推断权限。

## V2 技术栈

- Python 3.13
- LangGraph 1.2：状态图、并行专项 Agent、检查点、暂停恢复、流式事件
- LangChain 1.4 + Java Spring AI 模型代理：默认复用后台模型配置，支持 DeepSeek、Gemini、OpenAI 等平台
- FastAPI：独立 HTTP/SSE Runtime
- PostgreSQL Checkpointer：生产环境持久化图状态
- 多供应商模型路由：OpenAI-compatible 协议、优先级故障切换、超时、重试、并发/每分钟限流、熔断与 Token/费用统计
- Agentic RAG：LangGraph 自主检索决策、证据评分、查询改写与有界重试
- 混合检索：Qdrant/BGE-M3 Dense TopK 与 BM25 TopK 双路召回，RRF 融合后经 Reranker 返回 TopN
- MCP：后续把低风险外部工具标准化；核心教育工具继续经过 Java 业务服务
- A2A：后续跨服务 Agent 协作预留，不在首阶段扩大网络攻击面

## 安全原则

1. V2 不把请求参数当作可信的数据范围：移动端可选的子女编号只作为目标提示，
   由 Java 身份接口验证归属后绑定；租户、学校、角色和数据范围始终由 Java 裁定。
2. 每次运行先使用登录令牌向 Java 后端解析身份。
3. 学生只能路由到学生 Agent，家长只能路由到家长 Agent。
4. Bearer Token 只放在服务间 Header，不进入模型提示词和 SSE 公共事件，
   也不写入内存或 PostgreSQL checkpoint；内部会话键按Java验明的租户和稳定用户编号做HMAC隔离，令牌刷新不改变审批命名空间。
5. 所有业务访问由 Java 后端再次执行租户、学校、角色和人员数据权限。
6. 所有写操作继续使用草案、人工确认、确认时重新鉴权的机制。
7. 默认部署下模型 API Key 只由 Java `AiModelService` 读取，Python V2 只接收模型输出；
   仅当显式配置外部 OpenAI-compatible 供应商时，对应 Key 才会保存在 Python 进程的
   `SecretStr` 中，且不进入提示词、SSE、checkpoint 或审计。

## 本地运行

会话落库与工具审计需要 Java 与 Agent 共用的运行服务凭证。生成一个独立的 32 字节随机值，以 64 位小写十六进制保存到当前用户的 `0600` 文件。Python 的 `AGENT_V2_RUNTIME_KEY_FILE` 指向该绝对路径，Java 使用私有配置的 `education.agent.runtime-key` 或 `EDU_AGENT_RUNTIME_KEY`。同一环境的两端使用相同值，重启两端加载配置。浏览器、Flutter 和桌面端继续使用用户令牌。直连 Java 的本机合成验收脚本也从 `AGENT_V2_RUNTIME_KEY_FILE` 读取凭证。

使用本目录的开发 Compose 时，设置 `AGENT_V2_DEV_USER="$(id -u):$(id -g)"`，让容器以宿主机文件的属主读取挂载凭证。
在 `.env` 里另设 `AGENT_V2_THREAD_NAMESPACE_SECRET`，可用 `openssl rand -hex 32` 生成一次。
保留该值供后续重启使用，否则现有会话的 PostgreSQL 检查点将无法按原会话键读取。

```bash
cd agent-v2
cp .env.example .env
# 使用 Python 3.13
python3.13 -m venv .venv
.venv/bin/pip install -e '.[dev]'
.venv/bin/uvicorn education_agent_v2.main:app --host 127.0.0.1 --port 48090
```

健康检查：`GET http://127.0.0.1:48090/api/v2/education-agent/health`（无鉴权，仅返回
状态与上线验收字段）；模型、OCR、RAG、上下文预算与准入阈值等内部配置在
`GET /api/v2/education-agent/health/detail`，需要管理员登录 Header。

本机已有受限PG检查点集群（5433）时可使用 `bash script/start-agent-v2.sh`，它只管理本项目私有集群，不碰原有5432数据库。私有文件位于忽略的 `agent-v2/local/`；不要复制凭据入版本控制。具体初始化与恢复见 `docs/education-agent-checkpoint.md`（仓库根docs）。

`checkpointPersistent`依据实际装载的Postgres saver，而非只看URL是否填写；`runtimeConfigurationReady`只表示运行配置底座。旧`productionReady`保留为false，`releaseAcceptance=NOT_VERIFIED`明确全项目未完成上线验收。

模型运行统计：`GET /api/v2/education-agent/model-runtime`，需要登录 Header；响应不包含 API Key。
运行指标：`GET /api/v2/education-agent/metrics`，需要管理员登录 Header；只返回 SSE 活跃数、成功/失败数、
延迟、重连、幂等复用、模型供应商熔断/费用计数，不返回提示词、成绩或附件正文。

流式对话：`POST /api/v2/education-agent/chat-stream`，必须携带原系统的 `Authorization: Bearer ...` 和 `tenant-id` Header。

SSE 事件带单调递增 `id:` 行。连接中断后可调用 `GET /api/v2/education-agent/chat-stream/replay?conversationId=...&assistantMessageId=...`
（携带 `Last-Event-ID` 头或 `after` 参数）从游标处续传缓冲事件；缓冲不存在或已过期时返回 404，前端应回退到会话历史加载。
配置 PostgreSQL 检查点数据库后，SSE 事件同时写入同库的短期日志。请求可以在另一实例按原会话、
助手消息编号及游标继续读取。事件按 `AGENT_V2_STREAM_REPLAY_MAX_EVENTS` 保留，结束后按
`AGENT_V2_STREAM_REPLAY_TTL_SECONDS` 清理。游标超出保留范围返回 409，生产进程失联则返回已有事件和
`ReplayProducerLost`。如果原轮次已有完整检查点，重连的实例先补存原助手消息，再续接 SSE 的结束事件。游标失效时补存的回复可从 Java 历史读取。已提交的手动停止和先前保存的正文会保留。未配置 PostgreSQL 时仍使用单进程内存缓冲。

`AGENT_V2_STREAM_REPLAY_GRACE_SECONDS` 在本地默认 0，Compose 默认 30 秒。发送
`resumeOnDisconnect: true` 和唯一 `requestId` 的客户端可在宽限期内续传。未声明续传的连接断开时仍会取消。
Flutter 和 PC／桌面端使用 GET 重放端点恢复已收到服务端编号的对话。手动停止通过
`POST /api/v2/education-agent/chat-stream/stop` 提交原 `requestId`，即使首个事件尚未返回也可提交。
停止请求以当前租户和登录账号隔离，在持久模式下可跨实例送达。已生成的片段标记为未完成并保存。

已登记续传的 PostgreSQL 轮次在执行直连工具前保存模型决策，确认收到后保存工具回执。原检查点连接消失后，另一实例可凭当前登录令牌继续原轮次。接管前核对 Java 的角色、业务权限及教育数据范围，复用已确认回执。草案回执丢失时按原参数重试，由 Java 返回原草案。接管继续使用原 SSE 游标，最多接管三次。事件日志到期时一并清理决策和回执。
文件共享准入应在使用同一目录的工作进程间配置相同并发上限。并发名额由文件锁持有，工作进程退出时
由操作系统回收，分钟级额度和熔断状态继续保存在配额文件中。升级时应一并替换共享该文件的旧工作进程。

### 扫描判卷与百度飞桨 OCR

PC 端“扫描答疑工作台”以 `taskType=EXAM_GRADING` 发起判卷：Agent V2 先从 Java 附件接口取回当前用户有权限的图片/PDF，调用百度飞桨官方托管任务 HTTP API（默认 `PP-OCRv6`），再把 OCR 文字证据和考试上下文交给后台已配置的大模型判卷。HTTP 适配遵循官方 SDK 的提交、状态及 JSONL 结果协议，不导入 PaddleX/OpenCV 本地推理依赖。判卷任务不会把原始图片继续交给视觉模型；普通 `CHAT` 对话仍使用原有附件行为。

部署前在 `agent-v2/.env` 配置从 AI Studio 获取的令牌：

```text
AGENT_V2_PADDLEOCR_ENABLED=true
AGENT_V2_PADDLEOCR_ACCESS_TOKEN=your-aistudio-access-token
AGENT_V2_PADDLEOCR_MODEL=PP-OCRv6
```

官方 SDK 说明见 [PaddleOCR Python SDK](https://www.paddleocr.ai/main/version3.x/inference_deployment/serving/paddleocr_official_api/python.html)。OCR 未配置或识别失败时，判卷会明确失败，不会静默把原始图片绕过 OCR 交给模型。

启用 PostgreSQL 和断线续传后，判卷在上传前登记每份附件的随机批次编号，随后保存供应商任务编号及有长度限制的识别文字。即使进程在首个图检查点之前退出，重连实例也可按原批次找回已接收的任务、读取结果或复用已保存的文字。批次无法唯一核对时，原轮次显示失败，供应商提交次数保持不变。识别后重新核对附件、学生和试卷快照，再向模型请求教师复核建议。自定义 OCR 地址需要兼容官方批次查询接口。 [PaddleOCR 批次查询](https://github.com/PaddlePaddle/PaddleOCR/blob/main/docs/version3.x/inference_deployment/serving/paddleocr_official_api/python.en.md#batch-status)

白板手写选区使用 `PaddleOCR-VL-1.6`：公式任务传 `promptLabel=formula`，普通文字传 `ocr`，均禁用文档版面检测，按 0.5 秒间隔查询任务结果。白板识别总等待默认限制为 35 秒（`AGENT_V2_WHITEBOARD_RECOGNITION_TIMEOUT_SECONDS`）；超时不重复提交 OCR 任务，页面允许手动校正继续。服务商未提供置信度时，返回 `confidenceAvailable=false` 且 `confidence=null`。视觉模型提供的 OCR 自评标记为 `MODEL_ESTIMATE`。生成内容与化学配平的核验结果使用各自的证据字段。扫描判卷保留独立的长任务等待设置。

Element Plus PC 端已经直接使用此 V2 SSE 接口。开发环境通过 `/agent-v2-api` 代理到 `48090`；
生产环境也需要在 Nginx 或网关中把 `/agent-v2-api` 反向代理到 Agent V2，并关闭响应缓冲。
每轮对话开始和结束时，V2 会调用 Java 会话桥接接口保存会话、消息、附件、引用片段和写操作
草案上下文，因此切换到 Python 编排后仍兼容原历史会话、反馈、审计与人工确认能力。
SSE 默认每 60 秒发送一次 keep-alive comment；客户端应为每轮生成唯一 `requestId`，网络重试时复用该编号。
Java 后端对 `tenant_id + user_id + requestId` 建立唯一约束，保证重试不会重复创建用户消息。

工具与草案接口：

- `GET /api/v2/education-agent/tools`：按当前登录身份列出工具；
- `POST /api/v2/education-agent/tools/invoke`：调用细粒度工具；写工具还需在请求体提供当前 `conversationId` 和 `messageId`；
- `GET /api/v2/education-agent/actions?conversationId=...`：查询本人会话草案；
- `POST /api/v2/education-agent/approvals` 校验草案归属并返回持久审批编号。重复发起同一草案返回同一编号。
- `POST /api/v2/education-agent/approvals/{approvalId}/resume` 提交确认或取消决定。同一决定可安全重试并返回原结果，已处理的决定不能改写。
- `POST /api/v2/education-agent/approvals/{approvalId}/continuation` 按已确认审批查询或恢复后续分析。PC 和 Flutter 在 Java 确认成功后调用此接口。前置草案全部确认后，Agent 从原检查点恢复只读步骤，在同一会话中追加一条分析消息。
- `POST /api/v2/education-agent/conversations/{conversationId}/approval-continuations` 按当前会话分页找回待分析任务。客户端打开历史会话时发现任务并跟踪结果。已保存的分析消息通过 `replyId` 关联原助手消息。

同一助手轮次、同一写工具和相同结构化参数复用 Java 草案。草案与去重指纹同事务提交，重复请求返回原草案的当前状态。专项的草案回执已进入 PostgreSQL 检查点后，即使原进程还没保存回复就退出，用户也可以确认草案并恢复只读分析。
- PC、Flutter 与 Python 代理使用同一套 Java 审批接口。Java 在同一数据库事务中锁定本人草案、复核权限、写入业务数据并保存结果。直连草案确认与取消接口已停用。

成绩后续分析从 Java 已确认草案取得考试编号，按本次授权重新查询正式成绩。多实例使用 PostgreSQL
排除同一原始任务的并行执行，重试完成后返回同一条结果消息。进程中断后可用当前登录凭据再次请求续跑。

每次细粒度工具调用都会返回 32 位 `traceId` 和 `auditRecorded`。审计只保存工具名、成功状态、
耗时、结果数量、当前教育数据范围快照和脱敏错误，不保存访问令牌、提示词、工具参数或结果正文。
流式对话会在专项 Agent 完成状态事件的 `toolTraces` 中返回本轮工具链路编号。

默认启用 `AGENT_V2_USE_YUDAO_MODEL_PROXY=true`，使用后台“AI 大模型”中排序最前的已启用聊天模型；
可通过 `AGENT_V2_YUDAO_MODEL_ID` 固定指定模型记录。模型代理继续使用当前登录令牌和租户 Header，
并受 `edu:agent:use` 权限保护。

如需跨供应商故障切换，可通过 `.env` 的 `AGENT_V2_MODEL_PROVIDERS` JSON 数组显式配置，
按 `priority` 从小到大调用。Java 代理项使用 `transport=yudao_proxy` 且不需要 `api_key`；
外部 OpenAI-compatible 项使用 `transport=openai_compatible`。
每个供应商可独立设置 `timeout_seconds`、`max_retries`、`max_concurrency`、
`requests_per_minute`、`failure_threshold`、`cooldown_seconds` 和百万 Token 单价。
原有 `AGENT_V2_MODEL`、`AGENT_V2_OPENAI_API_KEY`、`AGENT_V2_OPENAI_BASE_URL`
仍可作为外部回退配置。运行统计当前保存在进程内，服务重启后重新计数；生产环境应由 Prometheus 定期
抓取 `/api/v2/education-agent/metrics/prometheus` 并在网关侧配置 429、5xx、SSE 延迟和模型熔断告警。
Prometheus 端点同样要求管理员 Authorization 和对应的 tenant-id。

每轮对话最多发起 16 次编排层模型调用，可通过 `AGENT_V2_MAX_MODEL_CALLS_PER_TURN` 调整。
并行专项和断线接管共享该轮预算，已保存的模型决定可直接重放。供应商内部重试与故障切换仍由供应商配置控制。

流式每分钟配额按 Java 鉴权后的租户和稳定账号编号计算，刷新登录令牌不会重置配额；后端未返回
账号编号时返回 503，不信任请求体自报的 `userId`。过期账号桶会在后续请求中清理，不随历史登录
账号持续累积。并发名额、配额及模型限流仍是单进程状态；部署多个 worker 或副本时需要网关或
共享配额服务统一限流，不能将单进程上限当作集群总上限。

流式指标保留 `latencyMsTotal` 和 `averageLatencyMs`，二者统计所有已结束请求（成功、失败和取消），
未结束请求不参与平均值；另提供 `completed/failed/cancelledLatencyMsTotal` 和
`averageCompleted/Failed/CancelledLatencyMs` 分项，便于区分成功耗时与故障或取消耗时。

并发冒烟测试：`scripts/sse_load_test.py` 支持唯一 requestId、SSE 完成率和 P95 延迟统计；应在预发布环境
使用真实测试账号执行，不要使用学生真实数据。

当前工具目录共 70 个工具且均已建立类型化契约并直连：44 个只读工具直接返回权限范围内数据；
26 个写工具只创建 30 分钟有效的待确认草案。写工具仅在请求携带属于当前登录人的会话和助手消息上下文时向模型开放，正式数据必须经过人工确认和 Java 后端二次鉴权后才会写入。
Java V2 根据教职工业务权限下发工具白名单。权威白名单为空时，Agent 不开放工具。
只有旧版 Java 未声明权威白名单时才使用 `AGENT_V2_STAFF_EMPTY_WHITELIST_MODE`。
Compose 默认 `deny`，升级时先部署 Java V2。确需临时兼容旧版 Java 时，可用 `warn` 并在审计中查看 `wildcardGrant`。

未配置 PostgreSQL 时使用内存检查点，适合开发；生产或完整本地环境执行 `docker compose up --build`，图状态会保存到独立 PostgreSQL。
持久化检查点默认按整轮最新快照保留 180 天，可通过 `AGENT_V2_CHECKPOINT_RETENTION_DAYS` 调整。
该期限也清理旧版留下的审批后续分析检查点。新版后续分析从原审批计划恢复，分析结果由 Java 保存。
超过期限后，会话历史仍由 Java 保留，依赖旧图状态的审批后续步骤无法再恢复。

## V2 混合 RAG 参数

知识库工具不再把 `topK` 当作最终答案数量：`topK` 表示 Dense、BM25 召回及 RRF 候选池深度，
`topN` 表示最终进入 Agent 上下文的证据数量，默认分别为 20 和 5。Java 后端配置项：

```text
EDUCATION_AGENT_V2_RAG_TOP_K=20
EDUCATION_AGENT_V2_RAG_TOP_N=5
EDUCATION_AGENT_V2_BM25_MAX_SEGMENTS=20000
SPRING_AI_MODEL_RERANK=dashscope  # 已配置 DashScope Key 时启用 gte-rerank-v2
```

检索顺序为：MySQL 计算当前账号可见文档白名单 → Qdrant Dense TopK 与 BM25 TopK →
RRF 融合并保留 TopK → Cross-Encoder Reranker TopN。未配置 Rerank 服务时安全回退到 RRF TopN，
不会绕开权限或中断知识问答。返回结果包含 dense、BM25、fusion 和最终分数，便于离线评测调参。

## Agentic RAG

知识库 Agent 不再使用固定的“一次检索、直接生成”流程，而是运行独立 LangGraph 子图：

```text
判断是否需要学校知识 → Dense + BM25 混合检索 → 证据相关性评分
                                           ├─ 充分 → 基于证据生成 → 一致性校验
                                           └─ 不足 → 改写查询 → 再检索
```

重试是有界的，默认只允许改写一次、修正答案一次；仍无证据或修正后仍不受证据支持时返回
“证据不足”，不会让模型凭自身知识补齐学校事实。
模型只能决定检索时机和查询文本，租户、学校、人员和文档范围仍由 Java 后端根据登录身份强制计算。
Python 端不会接受模型生成的租户、用户或数据范围参数。

```text
AGENT_V2_AGENTIC_RAG_ENABLED=true
AGENT_V2_AGENTIC_RAG_TOP_K=20
AGENT_V2_AGENTIC_RAG_TOP_N=5
AGENT_V2_AGENTIC_RAG_MAX_REWRITES=1
AGENT_V2_AGENTIC_RAG_MAX_GROUNDING_REPAIRS=1
AGENT_V2_AGENTIC_RAG_MAX_EVIDENCE_CHARS=12000
```

健康检查响应 `/health/detail` 的 `agenticRag` 字段会返回当前生效参数，但不会暴露密钥。SSE 的专项完成状态会
返回 `ragExecution`，用于前端展示检索、评分、改写、生成、校验和修正轨迹；轨迹不包含提示词、
知识正文和令牌。涉及学校业务主题的问题会被强制进入授权检索，不允许模型用自身知识补齐学校事实。

## 编排级闭环（有界重规划）

专项执行结束后，主图不再直接进入合成，而是先经过 `sufficiency_judge`：

```text
specialist_team → sufficiency_judge ─┬─ SUFFICIENT → response_synthesizer
                                     ├─ REPLAN → specialist_team（换一个未尝试的专项）
                                     └─ CLARIFY → response_synthesizer（带可点击选项收敛）
```

- 判定只读本轮结构化结果（是否取到可核验证据、哪些专项失败），**不额外调用模型**；
- `REPLAN` 时按身份挑选未尝试的兜底专项（教职工 operations/analytics，学生与家长本人专项/knowledge），
  `general` 没有业务工具，不作为兜底，避免空跑；
- 次数由 `AGENT_V2_MAX_REPLANS` 控制，默认 1，范围 0-2，设为 0 即关闭；
- 重规划成功后会清除上一轮“仅基于已完成部分”的降级提示；用尽后仍给出可执行的下一步选项。

## 离线评测基线

| 数据/用例 | 作用 |
| --- | --- |
| `tests/data/routing_cases.jsonl` | 路由“必须命中 / 必须排除”用例，准确率低于 95% 直接失败 |
| `tests/data/crisis_cases.jsonl` | 核对高危、支持和教学语境，确保危机混合学业诉求时只进心理专项 |
| `tests/data/trajectory_cases.jsonl` | 核对路由、计划、工具顺序和参数、权限、翻页、重规划、审计与最终答案 |
| `tests/test_closed_loop.py` | 重规划、预算收敛、身份白名单断言的端到端回归 |
| `tests/test_route_accuracy.py` | 评测集加载与基线阈值校验 |
| `tests/test_e2e_acceptance.py` | 契约级端到端：真 FastAPI + 真编排图 + 真 HTTP 链路，只替换 Java 后端与模型 |
| `script/acceptance_agent_v2.py` | 真实环境验收：健康、账号身份、工具白名单、越权拒绝、路由和 SSE，输出 PASS/FAIL 清单 |
| `script/education_agent_v2_score_write_regression.py --followup` | 本机合成考试验收，验证真实模型生成草案、确认后精确写入、自动分析、审计和重试幂等 |

使用测试账号运行验收。脚本会保存测试会话，令牌从 `EDU_AGENT_ACCEPTANCE_TOKEN` 读取。

```bash
python script/acceptance_agent_v2.py --base-url https://agent.example.edu/agent-v2-api \
    --expected-audience STAFF --tenant-id 1
```

评测集是纯数据文件，可直接追加线上 badcase；新增用例不需要改测试代码。
运行指标新增 `modelCalls` 与 `averageModelCallsPerRequest`，用于观察每轮对话的真实模型调用成本。

## 后续迁移

当前所有工具通过 V2 Tool Gateway 调用鉴权后的 Java 业务接口。系统支持 Java 持久化审批回执、逐工具 trace 审计、多供应商模型治理、附件多模态，
以及编排闭环（分析需求 → 任务拆解 → 工具观察 → 调整优化：终态失败的工具会被移出下一轮工具集，
全部不可用时如实收尾）与心理危机护栏（高危词表与心理路由共用同一套词表与归一化，
危机语义绝对优先，本轮只进心理专项并返回确定性安全指引，不启动任何学业工具）。

## Harness 配置

17 个聊天专项的职责、逐项路由结果、工程评分和自我进化能力分析见[教育 Agent V2 评分、职责与 Harness](docs/harness-assessment.md)。登录后可通过 `GET /api/v2/education-agent/agents` 查看当前身份启用的专项、职责、边界和绑定技能，`GET /api/v2/education-agent/skills` 汇总这些专项的可用技能。

Agent V2 支持可选的 JSON 配置，环境变量 `AGENT_V2_HARNESS_CONFIG_FILE` 指向配置文件，
示例见 [`harness.example.json`](harness.example.json)。

- 按文件 mtime 热更新，修改后下一次请求生效，无需重启。
- JSON 非法时保留上一份有效配置，并记录一次 warning。
- 配置只能收窄：工具类别和写工具都会与原始白名单取交集，不能借配置扩权。
- `general` 不允许被关闭，避免整轮没有兜底。
- `agents.<code>.enabled=false` 会将该专项从路由和工具执行中移除。
- `agents.<code>.skills_enabled` 只能在全局 `AGENT_V2_SKILLS_ENABLED=true` 时进一步关闭该专项技能。
- `skills.<id>.enabled` 控制技能启停，`skills.<id>.agents` 覆盖技能绑定的专项；技能只影响流程指引，不授予业务权限。
- `GET /health/detail` 的 `extensions.harnessConfig` 返回是否配置、Profile 数量和启用 Agent 数量。

```json
{
  "agents": {
    "score_entry": {
      "enabled": true,
      "tool_categories": ["exam", "score", "catalog", "people"],
      "write_tools": ["education_propose_score_batch_save"],
      "skills_enabled": true
    },
    "paper_generation": { "enabled": false }
  },
  "skills": {
    "learning-plan-design": { "agents": ["learning_plan", "operations"] }
  }
}
```

## Planner fallback

`AGENT_V2_ADAPTIVE_PLANNING_ENABLED=true` 时，复杂任务、多专项任务，以及无法被关键词路由识别的短业务问题，
会触发一次有界模型规划。规划只选择专项、技能和步骤，不扩大工具权限；失败或输出非法 JSON 时自动回退确定性路由，
并在执行计划中标记 `planningDegraded`。默认关闭。
