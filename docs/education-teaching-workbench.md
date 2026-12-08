# 教师考试复核工作台（2026-10-26）

这是发布计划阶段 0/2 的一个真实交互切片，不是完整教师门户或上线声明。未改菜单、账号、成绩、练习或数据库；未调用模型。保留 Java、Element Plus、Flutter 与 Agent V2，未接第一版 Agent。

## 页面与流程

- 已补回启用菜单 30001 的实际组件 `apps/web-ele/src/views/edu/dashboard/index.vue`，入口 `/edu/dashboard`。
- 从当前账号范围读取考试，按真实生效的名称关键词、考试安排发布状态筛选，每页 8 场；只查询选中考试的工作空间，不为每张考试卡执行一次全名单查询。
- 所选考试展示授权名单数量、登记/缺考免考、逐题完整及需复核人数，预览最多 6 名需复核/缺录学生；不把这场考试称为全校待办。
- 进入原考试工作空间、成绩表或本人练习/再测，保留考试、筛选、第几页，成绩表可返回工作台；返回路径固定本地菜单，不接受任意 `returnTo`。学生定位参数仅用于已授权名单，不改变对象权限。
- 管理范围不能替代启用的本人教师档案；无教师档案不显示本人练习入口。只读账号从关注学生进入只读工作空间，不进入写入口。最终写入/练习归属继续由原后端复验。
- 试卷未配置、旧卷/快照异常、无人工复核样本、空名单与网络错误分别展示。空分不是 0，登记比例不是复核通过率，不推断掌握、难度等值或干预因果效果。

## 分层和接口

`TeachingWorkbenchView.vue` 仅接收 props/发出事件，无 API、路由、window 或权限调用。`use-teaching-workbench.ts` 观察真实 Pinia 身份；`workbench-model.ts` 管理上下文/列表/所选考试的独立请求代数；`api/education/teaching-workbench.ts` 是无跨用户缓存的客户端。

三个普通 PC 端点不借用 Agent read-tool，也不要求 `edu:agent:use`：

| GET 端点（前缀 `/admin-api`） | 内容 |
| --- | --- |
| `/education/teaching-workbench/context` | STAFF 准入、启用本人教师档案、显式管理范围、现有任教范围 |
| `/education/teaching-workbench/exams` | 复用受限考试分页，支持 keyword/status |
| `/education/teaching-workbench/exam?examId=...` | 同一只读 REPEATABLE_READ 事务的考试与授权 workspace |

三端点都要求 **考试查询 AND 成绩查询**。学生/家长精确绑定硬拒绝，包括禁用档案及混合管理角色；精确身份探测仅绕过行级规则，保留租户拦截。启用教师或明确管理范围方可准入，准入不替代原考试/学生对象检查。

客户端账号、登录/访问租户、登录失效和权限集合变更时同步清空；旧 context/list/detail 的成功、错误及 finally 均不能覆盖新范围。非空 token 刷新和权限顺序变更不触发重载。点击退出即清空，不等待退出 HTTP 完成；数据仅在页面内存中，不写 localStorage/持久化 store。KeepAlive 再进入重新核验服务端范围。前端 watcher 不能证明服务器后台撤权后离线缓存实时消失。

## 当前证据与未验收项

- Java 专项 **30/30**：Service 23、Controller 7，0 跳过/失败/错误；检查精确身份、AND 权限、旧接口复用和只读事务。
- 工作台前端 **77 项**：model 40、真实 Pinia 生命周期 11、限定导航 7、真实容器/内存路由 4、真实 Vue/Element Plus 纯视图 15。容器测试不把 mocked view 当作视图验收；视图另有独立真实渲染测试。
- 最终工作台、原考试及 Agent 会话回归合计 **121/121**（11 文件）通过，Element Plus 完整 `typecheck` exit0、`git diff --check` 通过。`ExamWorkspace` 的空分类型补为 nullable，未转换或修改业务成绩。
- 只读验收脚本 `script/education_teaching_workbench_live_test.py` 的离线安全测试 **15/15**，普通及 `python -O` 均通过。仅允许本机 literal loopback、固定合成账号登录和 3 个工作台 GET；禁代理、重定向、外站及任意写路由，不输出口令/token/学生原文。
- **29 项真实业务接口验收尚未执行**：当前进程没有 `EDU_TEST_PASSWORD`，未猜密码、重置账号或绕过登录。管理员无本人教师档案的真实场景也明确未验收。
- **浏览器视觉/真实点击尚未验收**：本轮 `cua.getState()` 再次返回 `Local browser use is disabled in Work settings`，未绕过。Vite 返回新 SFC HTTP200、SFC 编译、单元渲染和 typecheck 不能代替浏览器验收。
- 服务重新独立启动后 Java48080、V2 48090、真实CPU重排48091、Element Plus5777以及V2前端代理健康为 UP；V2 `checkpointPersistent/secretConfigured/runtimeConfigurationReady=true`，`productionReady=false`、`releaseAcceptance=NOT_VERIFIED`。不是本轮 DeepSeek 推理或上线证明。
- 已交付的 `education-20261026` Docker 制品是更早的冻结版本，**不包含本轮新前端页面**；未静默覆盖制品或声称已部署 Ubuntu。

## 必须继续修复的既有权限边界

本切片复用旧权限，并没有把以下既有缺口包装成已经解决：

1. `edu_class_teacher_rel` 没有持久化学期归属；保存任教时传入的学年/学期是 transient 字段，日期被设为整学年，读取时又用当前学年/学期 enrich。不能用“只开放当前学期考试”替代真实教师—班级—学科—学期关系。
2. `selectActiveListByTeacherId` 仅筛 status=0，尚未统一生效/失效日期。必须补增量关系迁移、精确绑定、撤权及真实日期测试，不猜填历史学期、不删除旧关系。
3. 考试列表与详情谓词不完全一致：详情比较年级，列表班级分支仅学科/班级。脏关系可能列得出但详情拒绝；更不能据此声称六维完全匹配。
4. 旧考试分页忽略学年、学期、校区过滤参数，本页因此不提供这些无效筛选。`allSchool` 也可能来自位置/学科管理范围，本页不按它推断全校管理员身份。

下一步应做上述服务端关系与失效边界、真实账号/浏览器闭环，再扩展课程/作业工作台。其余 7 个缺失菜单、资源治理、自主后台任务、三端、容量/告警/教师试点仍需按原计划完成。

## 复跑

```sh
# 仓库根目录
mvn -pl yudao-module-education -am \
  -Dtest=EduTeachingWorkbenchServiceTest,EduTeachingWorkbenchControllerTest \
  -Dsurefire.failIfNoSpecifiedTests=false test -q
python3 -m unittest discover -s script -p 'test_education_teaching_workbench_live.py'

# 自行在本机私密终端环境中设置已有测试口令，勿提交密码；仅登录/读取，保留全部记录
python3 script/education_teaching_workbench_live_test.py

# 在 yudao-ui/yudao-ui-admin-vben-master
pnpm exec vitest run apps/web-ele/src/views/edu/dashboard
pnpm --filter @vben/web-ele typecheck
```
