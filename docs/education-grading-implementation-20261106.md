# D00–D05＋D11 实施与验收记录

日期：2026-11-06。用户确认范围为 D00–D05＋D11，并要求上下文目标调整到 256K。子 Agent 指教育产品内部的专项协作，本轮没有使用开发子 Agent。

## 当前交付边界

已实现“私有原卷 → 数据库后台任务 → 识别 → 作答匹配 → 评分建议 → 结果核验 → 教师修改并确认 → 正式成绩事务”的代码链路。保留原有人工扫描审核入口。新任务不能自行写入成绩。

最初代码验证阶段未执行生产迁移或发布。随后按用户明确部署指令，**已部署前端、Java、Agent 和 Worker，并新增两张任务表**；线上健康接口已显示 256000。未写入真实学生成绩，真实学校场景完整验收仍待完成。部署证据与回滚见[部署记录](education-grading-deployment-20261106.md)。

| 范围 | 本轮实现 | 验收状态 |
| --- | --- | --- |
| D00 | 现有扫描、权限、模型和配置核查；确认默认模型 3 为 `deepseek-v4-pro`，输出配置 8192；恢复既有飞桨配置 | 配置与模型元数据已核查；未进行 256K 大请求压测或容量压测 |
| D01 | 新增批改任务与事件表；冻结原卷版本、授权学生、学号、试题快照、满分和教师细则；建议与最终审核回执分别保存 | H2/MySQL 模式真实 SQL 和事务测试通过；生产增量迁移已执行，两张表已核对 |
| D02 | 独立 Worker、租约、心跳、有限重试、人工重试、幂等请求、失效 Worker 拒绝、进度查询、游标事件 | 队列/恢复/并发领取等自动化测试通过；实际 MySQL 多进程重启与容量验收待执行 |
| D03 | 飞桨识别、题号/作答匹配、学号不一致停止评分；明确客观题规则、主观题细则与分数检查；无依据转人工 | 飞桨真实合成样本通过；模型评分质量的分层样本评测尚未完成 |
| D04 | 腾讯云 TC3 签名、提交/查询、限流、JobId 持久恢复、不确定提交保护、结果及坐标适配 | 首次返回 `FailedOperation.UnOpenError`；用户确认后已开通 OCR，后续按用户授权开启后付费。免费额度上次显示 0；开通后样本提交未获得明确回执，已保留不确定提交保护，真实批改验收待完成 |
| D05 | 独立前端批改面板：历史任务、阶段、逐题细则、原卷预览、评分修改、人工勾选、覆盖提示、回执恢复 | 类型检查、真实 Vue 组件及相关单元测试通过；已有登录态的工作台和白板加载已核对；新批改完整教师流程仍待验收 |
| D11 | Java/Python/前端回归、并发与事务测试、凭据隔离、真实 OCR 冒烟、构建 | 自动化部分已执行；完整真实依赖/发布验收仍未完成 |

## 256K 上下文改动

- `AGENT_V2_CONTEXT_MAX_TOKENS=256000`，`AGENT_V2_CONTEXT_RECENT_TURNS=500`，输出预留 8192。
- 放宽 Java 代理至 2048 条消息、单条最多 1048576 字符；Python 执行阶段不再偷偷限制为最近 41/27 条消息。
- 历史裁剪和整次请求均采用 UTF-8 字节保守上界，包含工具 Schema 和输出预留，不再按中文字符数除以 4 冒充精确 token。Java 同样检查整次请求。
- 修复摘要轮数计数：依据持久化历史而非裁剪窗口；合并先前摘要并按间隔更新。
- 健康信息明确显示计数方式及供应商窗口未由运行时自动验证，不能据应用配置宣称所有可选模型都具有 256K 能力。
- 已只读核对线上模型 3 的模型名。DeepSeek 官方当前列出的 V4-Pro 窗口为 1M，可容纳本项目的 256K 目标；这不代表已经验证满窗口时延、质量和费用。[官方模型说明](https://api-docs.deepseek.com/quick_start/pricing/)

## 产品内部子 Agent

后台协作使用明确且有界的流程：

1. 文件识别服务提取证据，保留原卷来源。
2. `AnswerMatchingAgent` 只提取学生作答、匹配已授权题目，检查明确识别到的学号；不把供应商答案当学生作答。
3. `ScoringAgent` 按冻结细则提出建议；单选/多选/判断仅在教师明确选择全对满分规则时使用规则判分。
4. `GradingReviewAgent` 通过代码核验分值、结构和转人工条件。
5. 教师对照原卷修改、逐题勾选并确认，Java 重新鉴权和事务提交。

同一任务中的独立题目按配置限制并行，默认 3。学号不一致时不继续调用评分模型，服务端也拒绝确认。当前每份扫描任务由教师先确认一名学生；支持该学生的多页原卷和整卷题目匹配，尚未实现混合多个学生的自动分卷。

普通学生/家长不能进入教师后台阅卷入口或取得试卷答案；原有学生与家长 Agent 权限路由保持原有规则。本批没有新增通用递归派生 Agent 或电脑自动操作能力。

## 可靠性与权限

- 入队冻结 `scanTaskId + sourceRevision` 及服务端试题快照，原卷或题目依据变化后旧结果不能提交。
- 队列直接在同一业务数据库事务中持久化，不存在“业务已保存但进程退出导致未投递”的内存队列窗口。首期不引入 RabbitMQ/Celery。
- Worker 使用独立服务密钥和单任务临时租约，不保存浏览器 Bearer Token；每次处理重新检查租户有效性、账号状态、权限和任教范围。
- 领取并发使用 `FOR UPDATE SKIP LOCKED`，目标 MySQL 需支持该语法。租约过期可重新领取，旧 Worker 无法完成新租约下的任务。
- 同一 `requestKey` 重试不会重复建任务，参数不同则冲突；教师确认重复请求仅返回回执。
- 评分结果只进入 `REVIEW_REQUIRED`。正式成绩、排名/错题同步和扫描任务关闭处于同一事务，失败全部回滚。
- 腾讯云提交前先持久化意图，成功后保存 JobId；请求结果不确定时停止自动重提。明确 API 拒绝与网络结果不确定分开处理，避免无界重复收费。
- 坐标只在可证明与原图一致时回显；旋转、裁剪或坐标缺失时提示人工对照，不生成虚构坐标。PDF 首期为浏览器原卷预览，未实现 PDF 页面上的完整坐标覆盖层。

## 自动化与真实依赖结果

本轮执行过 Java 教育/AI 领域回归，结果零失败；部分现有真实依赖测试按既有条件跳过。随后针对新增队列、租约、学号、权限与上下文再次运行专项。

最终记录：Python 全量 351 项通过，Ruff 检查通过；前端相关 39 项测试与类型检查通过；Java 批改任务专项 11 项通过，前述教育/AI 回归零失败。Java 服务打包与前端生产构建成功。两个仓库的版本控制可见源码均已检查，未发现本次使用的私有凭据值。

可复跑命令：

```bash
# 后端：仓库根目录，使用 JDK 25
mvn -o -pl yudao-module-ai -am \
  '-Dtest=Edu*Test,EducationGradingWorkerControllerTest,EducationAgentContextBudgetTest,EducationAgentV2ModelProxyServiceTest' \
  -Dsurefire.failIfNoSpecifiedTests=false test

# Python：agent-v2 目录；测试隔离本机私有令牌，绝不自动调用真实供应商
.venv/bin/python -m pytest -q

# 前端：/Users/mengxiangwei/Downloads/edu-frontend
pnpm --filter @vben/web-ele typecheck
pnpm exec vitest run apps/web-ele/src/views/education/scan-assistant
```

真实供应商冒烟只上传合成图片，不读取学校业务数据，也不写正式成绩：

```bash
# 显式运行会访问所选云服务
cd agent-v2
.venv/bin/python ../script/education_grading_provider_smoke.py --provider paddle
.venv/bin/python ../script/education_grading_provider_smoke.py --provider tencent
```

飞桨已返回 1 份识别结果、74 个字符，包含合成答案。该结果只证明接口和识别通道可用，不是手写体准确率或整卷质量指标。腾讯云首次返回 `FailedOperation.UnOpenError`。后续经用户明确确认，已于 2026-11-06 在控制台接受服务条款并开通文字识别服务；初次开通时后付费模式关闭；随后用户明确要求开启付费并完成身份验证，设置页已确认后付费开启。当前顺序为免费资源包、付费资源包、后付费，额外调用量按月结算；未购买资源包。试题批改接口当前显示免费余量 0，需等待发放。开通后一次合成样本提交出现传输异常，没有取得 JobId，已保留 `SUBMITTING` 状态且未重复提交；后续只读查询已收到供应商参数校验响应，证明当时鉴权和接口网络可达，不能据此宣称批改成功。

构建与报告位置：`outputs/education-grading-20261106/`，该目录被 Git 忽略；前端生产构建产物位于独立前端仓库 `apps/web-ele/dist` 与 `dist.zip`。详见该报告目录的 `acceptance-summary.json`。

## 本机启动和发布准备

1. 在目标业务库审核并执行增量迁移 [education_grading_job.sql](../sql/mysql/education_grading_job.sql)，新增两张表，不修改既有成绩。不要为了回退直接删除任务或审计数据。
2. Java 加载 `education.grading.worker-key`，或环境变量 `EDU_GRADING_WORKER_KEY`。本机已用 [configure-grading-worker.py](../script/configure-grading-worker.py) 配置一份稳定随机值；原有模型、数据库及 OCR 凭据未被该脚本替换。
3. Python `.env` 引用本机私有密钥文件；飞桨配置已从现有教育服务恢复，腾讯云配置使用用户提供的凭据。凭据均留在忽略目录，文件权限 0600，不进入源码或前端包。
4. 重新启动使用新代码的 Java 和 Agent V2；运行 `bash script/start-grading-worker.sh` 启动独立 Worker。
5. 前端改动在 `/Users/mengxiangwei/Downloads/edu-frontend`。部署时使用该仓库构建，不使用本后端仓库中被忽略的旧前端副本。
6. 容器可选叠加 [grading-worker.compose.yaml](../deploy/education/grading-worker.compose.yaml)，初期运行一个 Worker。密钥文件必须由运行 UID 拥有并为 0400/0600；Java configtree 的 `education.grading.worker-key` 与 Worker 文件值相同。
7. 腾讯云文字识别服务已按用户确认开通，后续亦按用户授权开启了后付费。继续真实验收前须核对首次不确定提交，并记录实际计费；不要直接删除 `tencent-smoke-state.json` 来重复提交。

## 仍需完成的发布验收

- 核对腾讯云不确定提交，再验证提交、轮询、复杂整卷、多页切题及坐标；核实免费额度、账号配额和后付费费用单位。
- 以真实授权的教师合成测试账号，完整跑上传、后台恢复、修改、确认、成绩/排名/错题联动及拒绝越权。
- 在目标 MySQL 上验证进程退出、租约恢复、并发确认和失败回滚；H2 测试不能替代该项。
- 补充分学科、题型、字迹和版式的脱敏样本评测，并确定学校可接受的质量与时延门槛。
- 线上健康信息现已核对为 256000；满窗口容量、费用与质量评测仍待执行。

## 兼容性修正

本轮期间其他工具新增了作业实体。经用户说明暂停其他工具后，仅修正其旧 TenantBaseDO 包名、javax→jakarta 引用、无效 Schema 参数和重复继承字段，以解除编译阻塞；没有扩展作业功能范围。另修正既有配置回归测试中的旧 `DINGTALK` 属性名，使其检查当前 `DINGTALK_V2` 的空凭据配置。
