# 教育菜单与真实工作空间基线（2026-10-26）

本次最初是发布计划阶段 0/2 的只读核对，不是功能完成或上线声明。初查时旧清单中的 **8 个启用菜单均缺少对应 Element Plus 组件**。同日后续已补 30001「工作台」的真实教师考试复核切片，当前余下 **7 个组件缺失**；工作台仍待真实账号/浏览器验收，详见 `education-teaching-workbench.md`，不能据文件补齐声称全功能完成。

本次仅新增本文档，未修改业务前端、后端、菜单、权限或数据库，未隐藏菜单，未调用模型，也未重新构建已交付 Docker 业务镜像。主控本批优先进行阶段 7 恢复演练；下面的实现建议留待后续独立切片实施与验收。

## 1. 核对范围与方法

- 完整读取 [发布计划](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/docs/education-release-plan.md:5)：保留 Java、Element Plus、Flutter；AI 仅 V2；家长端不增加错题本或学习计划；正式成绩由确定性计算和人工复核负责。
- 核对当前 `apps/web-ele` 源码，而不是其他 UI 实现或历史构建产物。路由使用 [views glob](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/router/access.ts:17) 解析服务器组件名，其他目录中名字相近的页面不能自动补齐缺失组件。
- 经主控明确授权，对本机源库仅执行下列 8 个 ID 的菜单 SELECT；没有查询业务记录或账号，没有执行写入。数据库凭据未输出，仅在查询子进程环境中使用。
- 对每行 `component` 拼接 `views/<component>.vue` 后检查文件是否存在；同时搜索现有教育 controller/service、前端 API 与测试。源码中未发现适用 `AGENTS.md`。

```sql
SELECT id, name, path, COALESCE(component, ''), status,
       visible + 0, deleted + 0
FROM system_menu
WHERE id IN (30001,30101,30102,30105,30202,30203,30204,30304)
ORDER BY id;
```

本次没有实际打开这 8 个页面、调用业务 API 或执行测试；文件/路由核对不能代替浏览器及真实权限验收。

## 2. 当前菜单到文件的准确映射

8 行当前均为 `status=0`、`visible=1`、`deleted=0`。下表组件名是当前 `system_menu.component` 原值；预期文件为以下真实视图根目录加组件名及 `.vue`：

`/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/views/`

| ID | 菜单 | path 原值 | component 原值 | 对应文件 |
| --- | --- | --- | --- | --- |
| 30001 | 工作台 | `dashboard` | `edu/dashboard/index` | 同日后续已补；真实账号/浏览器待验收 |
| 30101 | 教育局管理 | `bureau` | `edu/base/bureau/index` | 缺失 |
| 30102 | 学校管理 | `school` | `edu/base/school/index` | 缺失 |
| 30105 | 学期管理 | `semester` | `edu/base/semester/index` | 缺失 |
| 30202 | 调课管理 | `timetable-adjust` | `edu/academic/timetableAdjust/index` | 缺失 |
| 30203 | 作息管理 | `rest-schedule` | `edu/academic/restSchedule/index` | 缺失 |
| 30204 | 座位管理 | `seat-plan` | `edu/academic/seatPlan/index` | 缺失 |
| 30304 | 升学档案 | `enrollment-archive` | `edu/exam/enrollmentArchive/index` | 缺失 |

通用 [dashboard/workspace](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/views/dashboard/workspace/index.vue:28) 明确包含示例项目、待办及动态，既不是上述组件，也不能作为教育工作台已交付的证据。

## 3. 现有后端覆盖及不能混用的相似能力

| 菜单 | 当前实际能力 | 尚缺的业务能力/边界 |
| --- | --- | --- |
| 工作台 | 已有考试任教范围、考试分页、单场考试工作空间、练习/再测服务，可组成真实工作入口。 | 未发现统一教育 dashboard 聚合 API；学校运行报表不等于教师待办。不能以示例数字填充统计卡。 |
| 教育局管理 | 监督业务存在 `bureau_id` 字段。 | 在教育 controller/service/mapper 范围未定位到教育局主档管理流程；字段存在不能算页面已有真实 CRUD。 |
| 学校管理 | 有 `EduSchoolDO`/Mapper；`school-supervision` 可按权限读取学校。 | 学校监管是只读查询，不是学校管理 CRUD，不能直接复用为“新增/编辑学校”。 |
| 学期管理 | 有 `EduSemesterDO`/Mapper；保存学年时自动同步学期。 | 没有独立维护 API；同步按学年起始后 5 个月拆分，后续保存学年会更新学期。应先明确独立维护与同步规则，不能直接挂通用 CRUD。 |
| 调课管理 | 普通排课保存、查询、删除及冲突校验已存在。 | 没有独立临时调课申请、审批、替代生效、历史恢复流程；覆盖原排课不等于调课业务。 |
| 作息管理 | 排课记录具有上下课时间。 | 未发现学校作息模板/节次方案管理 API；课时上的时间字段不是作息方案。 |
| 座位管理 | 有考试考场座位生成/查询。 | `academic/seatPlan` 不能用考试座位冒充；未发现班级座位方案管理流程。 |
| 升学档案 | 有成长档案，以及学生入学日期/学籍状态等资料。 | 未发现升学档案业务 API；成长档案或入学字段不能替代升学去向、证据与归档流程。 |

对应源码证据：

- [EduOrganizationController](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/controller/admin/EduOrganizationController.java:22) 实际仅提供校区、学年、年级、班级、学科接口。
- [EduExtendedModuleService](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/service/EduExtendedModuleService.java:26) 的资源白名单包含只读 `school-supervision`，不包含上述其余缺失管理流程；空 writable 集合被拒绝写入。
- [EduManagementService.saveAcademicYear](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/service/EduManagementService.java:72) 调用 [syncSemesters](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/service/EduManagementService.java:669)；这不是独立学期维护契约。
- [EduCourseScheduleController](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/controller/admin/EduCourseScheduleController.java:26) 使用 `edu:schedule:timetable:*`，对应 [普通排课保存与校验](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/service/EduManagementService.java:316)。
- [EduAssessmentController.seat](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/controller/admin/EduAssessmentController.java:208) 的 `examId`、`edu:exam:room:*` 明确属于考试考场。
- [EduStudentDevelopmentController](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/controller/admin/EduStudentDevelopmentController.java:19) 提供成长/荣誉等学生发展业务，不能据此声明升学档案已实现。

## 4. 推荐单一切片：30001 教师考试复核工作台

建议真实路径：任教/管理上下文 → 授权考试分页 → 选中一场考试 → 录入与异常复核 → 冻结逐题/知识点证据 → 教师本人练习与再测 → 复核后的反馈。先把一个可交互样板打通，不把剩余 7 项包装为已恢复。

| 步骤 | 复用的真实端点（均经现有 `/admin-api` 前缀访问） | 现有权限/约束 |
| --- | --- | --- |
| 范围与考试选择 | `GET /education/exam/teaching-scope`、`GET /education/exam/page` | `edu:exam:exam:query`；列表由服务端限制学校及任教/管理范围，不接受前端自报教师身份。 |
| 本场覆盖与复核 | `GET /education/assessment/workspace?examId=...` | `edu:exam:score:query`；只读重复读快照、授权学生集合、缺录/缺考/重复/无效分数/合计冲突等确定性判断。 |
| 逐题复核与证据 | 复用现有考试工作空间、成绩录入和冻结试卷接口 | 读写权限分开；无逐题/有效快照/人工复核依据时明确缺数据，不补造诊断或掌握结论。 |
| 练习及再测 | `/education/exam-practice/teacher/list`、`get`、`create`、`publish`、`review`、`close` | 查询需 `edu:exam:score:query`，写需 `edu:exam:score:update`；仍须真实教师档案、当前任教关系和本人创建的练习，管理员菜单权限不能变成全体教师练习权限。 |

后端证据：[ExamController](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/controller/admin/EduExamController.java:35)、[考试分页与范围](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/service/EduManagementService.java:452)、[工作空间快照](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/service/EduAssessmentService.java:340)、[练习 controller](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/controller/admin/EduExamPracticeController.java:18)、[教师/所有者/当前任教校验](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/service/EduExamPracticeService.java:67)。

前端已有 [考试列表进入工作空间](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/views/education/exam/index.vue:10)、[隐藏工作空间路由](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/router/routes/modules/education.ts:14)、[讲评与练习面板接线](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/views/education/exam/workspace.vue:325)、[练习 API](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/src/api/education/exam-practice.ts:70)。优先补真正的工作台上下文、筛选和下一步动作，复用这些流程，不另造简化写接口或重复业务状态机。

首片建议仅展示“所选考试、当前授权学生”的权威状态；不要批量 N+1 拉取全部考试来模拟全校待办，也不要把当前分页样本冒充全部任务总数。此切片无需模型调用；若之后增加 AI 辅助，只能接 Agent V2，仍须人工确认，不能自动改正式成绩。家长端不新增练习、错题本或学习计划入口。

## 5. 必须保留的语义与权限陷阱

1. **`allSchool` 不等于全校权限，也不证明教师身份。** [响应字段](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/controller/admin/vo/EduExamTeachingScopeRespVO.java:11) 名为 `allSchool`；但 [getCurrentExamAssignments](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/service/EduManagementService.java:487) 在全校、广域教学内容或有管理学科时均返回 `null`，[getExamTeachingScope](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/service/EduManagementService.java:466) 再将 `assignments == null` 编码为 `allSchool=true`。工作台不得据此显示“全校数据”、解除筛选或授予教师写能力；应显示“当前授权范围”，每次请求仍由服务端鉴权。
2. **旧批改进度不能替代权威复核状态。** [buildGradingProgress](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/service/EduAssessmentService.java:379) 主要按记录数计算完成率，不能代表重复、无效分数、缺考冲突及总分差异均已复核。新工作台应使用所选考试 `/workspace` 的状态，不能把旧进度标为“可发布/无异常”。
3. **管理范围不等于练习所有权。** 练习接口按租户、学校、owner_user_id 查询，并重验当前学生班级和学科任教；工作台不得以管理员 `allSchool` 分支跳过这些校验。再测复用已有冻结证据、父练习复核版本和不同题 ID 约束。
4. **V2 只读工具不等于通用 PC 工作台契约。** 当前 [getMyTeachingContext](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/main/java/cn/iocoder/yudao/module/education/service/EduMobilePortalService.java:138) 已由 [EducationAgentV2ReadToolController.my-teaching](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-ai/src/main/java/cn/iocoder/yudao/module/ai/controller/admin/education/v2/EducationAgentV2ReadToolController.java:133) 接线为 `GET /admin-api/ai/education-agent-v2/read-tool/my-teaching`；该接口额外要求 `edu:agent:use`、STAFF 身份及服务端教师档案。它是可调用的 V2 只读工具，而不是全角色 dashboard 或独立 PC 聚合 API；后续若复用，必须明确保留这些权限和身份前提，不为工作台静默扩大 Agent 权限。
5. 空范围、没有教师档案、无权限、网络失败、旧卷缺快照应分别显示；不得用零统计或空列表掩盖错误。快速切换考试、切换账号/租户后的旧响应不能覆盖当前工作台。

## 6. 后续切片验收门槛（本次未执行）

- 菜单指向真实 Element Plus 组件；授权考试分页、范围提示、空态/失败重试、快速切换与返回上下文有前端测试及完整 typecheck。
- 真实教师按授权进入考试，定位复核学生，进入逐题录入并返回同一考试，再查看冻结依据及练习/再测；没有依据时不会生成结论。涉及保存、发布和消息的实测需独立明确授权，保留记录，不删除旧测试数据。
- 跨租户/班级/学科、撤销任教、学生/家长越权、管理员不具有本人教师练习身份等边界分别回归。家长既定 UI 范围不扩大。
- 复用现有 [EduExamWorkspaceTest](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/test/java/cn/iocoder/yudao/module/education/service/EduExamWorkspaceTest.java:13)、[EduAssessmentServiceScopeTest](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/test/java/cn/iocoder/yudao/module/education/service/EduAssessmentServiceScopeTest.java:124)、[EduExamPracticeServiceTest](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/yudao-module-education/src/test/java/cn/iocoder/yudao/module/education/service/EduExamPracticeServiceTest.java:89)；另以 [工作空间实测脚本](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/script/education_exam_workspace_live_test.py)、[练习实测脚本](/Users/mengxiangwei/Downloads/ruoyi-vue-pro-master/script/education_exam_practice_live_test.py) 与浏览器逐项记录新版本证据。历史测试通过不能代替本切片验收。
- 其余 7 个缺失菜单仍待逐项明确首发范围和真实业务实现。本文不执行隐藏、删除或增量迁移，不据 30001 一项补齐声明阶段 0～7 完成。
