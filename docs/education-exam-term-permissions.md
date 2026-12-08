# 考试、成绩精确学期权限：源码与验证记录

- 工作批次：2026-10-27。
- 归档核对日期：2026-10-28，时区 Asia/Shanghai。
- 状态：**源码测试通过，未部署，未完成真实业务库及浏览器验收**。
- 机器可读记录：`outputs/education-exam-term-permissions-20261027/summary.json`。

本文归档 2026-10-27 最后通过的验证批次。2026-10-28 对现存 Surefire XML、构建产物和相关源码进行了只读核对；没有重新运行测试、访问业务数据库、重启服务或更新镜像。后续并行开发的新代码不能自动沿用本批次测试结论。

## 1. 本批次解决的问题

原有人员目录范围中的班级、学科集合不能直接拼成考试权限。例如，某教师教一班数学、二班英语，不代表其有权读取或录入二班数学成绩。本批次将考试和成绩授权从这些平面集合中分离。

| 范围 | 已落地的源码行为 | 主要位置 |
| --- | --- | --- |
| 任课授权 | 使用学校、租户、学期、校区、年级、班级、学科七元组；本人任课与显式管理范围分离 | `EduDataScope`、`EduTeachingGrantResolver` |
| 授权来源 | 校验本人教师、任课有效期以及学期、学年、校区、年级、班级、学科的归属、状态、删除标记和关联一致性 | `EduDataScopeService`、`EduTeachingGrantResolver` |
| 管理范围 | 保留学校、学科、校区、年级、班级的显式管理授权；引用到的其他教师不会成为当前用户的本人任课授权 | `EduDataScopeService`、`EduExamAccessPolicy` |
| 门户身份 | 学生、家长档案绑定优先于混合 STAFF/管理员角色；不因追加管理角色就取得后台教学数据权限 | `EduDataScopeService`、报表/工作台入口守卫 |
| 考试与成绩查询 | EXAM、考试关联 SCORE、EXAM_SUBJECT 使用自包含 SQL 条件；租户、学校、删除状态及关联身份显式匹配；分页和聚合使用同一行权限 | `EduExamPermissionSql` |
| 考试维护 | 使用真实学期，校验考试日期在学期范围内；更新时检查旧对象与新对象权限 | `EduManagementService` |
| 成绩录入 | Excel 学生名单、单条、批量、导入和共用的 Agent 草稿构建路径校验具体考试与学生，而非只校验学生目录范围 | `EduAssessmentService` |
| 报表 | 汇总经注册 Mapper 和源考试关联执行数据权限；功能权限按指标分组检查；未授权、无有效样本、尚未安全实现分别表示 | `EduReportSummaryMapper`、`EduReportSummaryService` |
| 实际报表入口 | 运营/心理报表检查可信登录身份、租户、学校、功能权限；学生/家长混合角色、跨租户访问跳过模式及关闭行权限模式被拒绝 | `EduReportService` |
| 错题内部维护 | 已授权评分事务中锁定并更新精确租户、学校、学生、题目、学科的累计记录；不把累计计数返回给部分任课教师 | `EduAssessmentService`、`EduWrongQuestionMapper` |

Java 源码根目录为 `yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/`；权限类位于 `framework/datapermission/`，服务位于 `service/`，Mapper 位于 `dal/mysql/`。

### 重要语义

- 缺少持久化 `semester_id` 的任课不能猜测绑定到当前学期，也不能因此获得考试授权。
- 任课是否有效由任课自身起止日期控制。合法的历史/未来学期不简单等同于“今天所在学期”；学期和学年日期仍须合法且相互包含。
- 年级统考的考试元信息可见，不代表该教师有权访问年级所有班级的成绩；成绩行仍落到具体任课班级和学科。
- 学生本人、已验证监护关系的孩子可按本人身份读取历史成绩，不能因为升学或调班就丢失历史成绩访问权；这不是后台考试目录管理权。
- 无学科的总分排名不能借任意单学科任课授权读取。
- 考试保存请求仍要求班级，不能把本批次描述为已经支持新建任意年级统考。
- 框架 `ADMIN` 用户类型表示后台账号类型，不等同于学校全量管理权；仍必须检查实际教育身份、范围与功能权限。

### 修复的实现缺陷

1. SQL 别名构造不再从合成 `Column` 的空 `getTable()` 取限定名，避免 JSqlParser 空指针；权限子查询使用防冲突别名。
2. 成绩写入统一检查具体考试与学生，阻止把不同任课关系交叉组合产生的越权。
3. 考试保存不再使用不适合学科管理员的平面位置校验代替对象授权，实际实体位置一致性校验仍保留。
4. 报表入口与指标权限同时检查，未授权或尚无安全口径的数据返回 `null` 和 availability 原因，不伪装为真实的零。
5. 错题累计更新只在已经鉴权的评分事务内部，局部忽略行权限且保留租户拦截和精确 SQL 键；拒绝无关键更新，并要求更新影响一行。
6. 重复保存同一次错题不重复累计、不刷新错误发生时间；单次改为正确不直接认定学生已掌握知识点。

## 2. 测试与构建证据

### 可从现存文件重新核实的 Java 测试

| 报告范围 | 测试类 | 发现用例 | 跳过 | 实际执行通过 | 失败/错误 |
| --- | ---: | ---: | ---: | ---: | ---: |
| education 模块 Surefire XML | 52 | 546 | 5 | 541 | 0 / 0 |
| AI 模块名称含 Education 的 Surefire XML | 25 | 177 | 0 | 177 | 0 / 0 |
| 合计 | 77 | 723 | 5 | **718** | 0 / 0 |

报告位置：

- `yudao-module-education/target/surefire-reports/TEST-*.xml`，修改时间范围 2026-10-27 23:22:55–23:23:02 +08:00。
- `yudao-module-ai/target/surefire-reports/TEST-*Education*.xml`，修改时间范围 2026-10-27 23:23:03–23:23:09 +08:00。

5 个跳过用例均属于显式启用的 `EduSnapshotMysqlTest`。因此不得写成“723 个测试通过”，也不得写成“真实 MySQL 已验收”。这不是整个仓库全部模块的测试结果。

关键覆盖包含精确任课解析、对象/SQL 权限一致性、真实 MyBatis 权限插件下的 H2 查询及聚合、学生/家长混合身份、报表守卫、成绩录入和错题内部维护。H2/单元测试不能证明 MySQL 执行计划、线上账户关系、HTTP 全链路或浏览器页面已经通过。

### 先前终端记录，归档时未重新执行

| 检查 | 上一轮结果 | 证据边界 |
| --- | --- | --- |
| Java 定向测试命令 | exit 0；对应上述 XML | 现存 XML 已独立核对 |
| Element Plus 定向 Vitest | 12 个文件、127 个用例通过，exit 0 | 先前终端执行记录；未归档独立测试报告，不包含后续缓存修复测试 |
| Element Plus typecheck | exit 0 | 先前终端执行记录，不是浏览器验收 |
| 服务端 package | exit 0 | 先前终端执行记录；归档时另核对了产物内模块哈希 |
| `git diff --check` | exit 0 | 先前终端执行记录，仅格式检查 |

复现命令（须在环境和迁移准备充分后使用；归档过程未执行）：

```bash
# 仓库根目录
mvn -pl yudao-module-ai -am '-Dtest=Edu*Test,Education*Test' -Dsurefire.failIfNoSpecifiedTests=false test -q
mvn -pl yudao-server -am -DskipTests package -q

# yudao-ui/yudao-ui-admin-vben-master
pnpm exec vitest run apps/web-ele/src/views/edu/dashboard apps/web-ele/src/views/education/exam apps/web-ele/src/views/education/agent/stream-state.test.ts apps/web-ele/src/store/education-agent.test.ts apps/web-ele/src/store/education-agent-session-service.test.ts
pnpm --filter @vben/web-ele typecheck
```

`-DskipTests package` 本身不运行测试；不能把该命令的成功重复计算为测试通过。

## 3. 构建包、运行包和数据库的区别

归档时从两个 JAR 中各读取到一个 `BOOT-INF/lib/yudao-module-education-*.jar`，核对的是**内嵌 education 模块的 SHA-256，不是整个服务端 JAR 的哈希**：

| 产物 | 内嵌 education SHA-256 | 文件修改时间 |
| --- | --- | --- |
| `yudao-server/target/yudao-server.jar` | `f8361ae35ba34b1089a2c16481a0741cd9941945c5be91cb84122e403afb9f3c` | 2026-10-27 23:23:44 +08:00 |
| 先前运行服务对应 `/tmp/education-runtime.4vYI0z/yudao-server.jar` | `ace5ca0e9f3b42ef11cae17030d8e0a02b961fc92f8647fa3c460d89030050d5` | 2026-10-26 11:17:26 +08:00 |

两者不同。先前运行服务使用独立旧包；归档只复核该文件，未重新证明进程加载情况。**新源码测试通过不等于当前页面、Agent 或运行服务已使用新权限逻辑。**

上一轮只读业务元数据观察为：最新业务库 `ruoyi-vue-pro` 有 17 条有效任课，`edu_class_teacher_rel` 尚无 `semester_id` 列。本次归档没有重新连库；该观察不得扩展成逐条业务关系正确或数据库迁移成功的结论。

本批次没有写业务库、没有回填任课学期、没有重置或删除测试账号/成绩，也没有重启服务。已有迁移工具或人工合成 MySQL 测试环境的结果，不能替代真实业务库迁移验收。**不能在缺少相应迁移的业务库上直接启用这一新包。**

先前健康检查曾观察到 Java 48080、Agent V2 48090、PC 5777 和 reranker 48091 返回 HTTP 200；V2 同时报告 `productionReady=false`、`releaseAcceptance=NOT_VERIFIED`。这些只是旧运行版本当时可响应，不构成新源码、真实 DeepSeek 对话或业务权限的验收。

更早冻结的 Docker 镜像未由本批次重新构建或验证；本文也没有进行四服务器部署、负载测试或容量结论验证。

## 4. 本批次结束时仍开放的工作

1. **业务库任课学期迁移和协调切换**：确认每条历史任课真实所属学期，处理唯一索引及完整性，备份后按迁移流程执行，再切换对应包；不得盲目批量绑定当前学期。
2. **部分管理/教师错题只读投影**：原 `edu_wrong_question` 含跨考试累计次数，不能用一个 `source_id` 证明整个累计值都在当前教师权限内。当前原始累计行仅向本人、全校管理和完整学科管理范围放行；部分任课/地点管理范围需要从已授权逐题证据生成独立投影。本批次完成的是安全封闭和内部维护，不是该读投影已经可用。
3. **前端考试范围缓存**：仍需按账号、租户与范围隔离，并在身份变化和授权撤销时失效；本记录中的 127 个 PC 用例不证明后续缓存修复已通过。
4. **相关域边界继续审计**：门户历史数据关联信息、考试科目引用、其他业务域和下拉/导出保持一致权限；不能从考试测试推导整个智慧教育域已经没有越权。
5. **真实系统验收**：迁移后在真实 MySQL 上执行各身份 HTTP 与浏览器场景，覆盖跨租户、跨班级、跨学科、家长绑定解除、任课撤销/停用、混合身份、导出、Excel 和 Agent 写确认。
6. **上线验证**：更新镜像与部署清单后再进行回归、资源/并发测试、回滚演练及移动端对应流程验证；现有测试不证明三端或生产上线已完成。

后续对错题投影、缓存等进行开发时，应另追加新的测试与部署证据，不应覆盖本文件的历史批次边界。整个发布计划仍在推进中，本记录不是“所有阶段完成”的声明。
