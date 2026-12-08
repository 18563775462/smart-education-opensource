# 智慧教育平台

> ## ⚠️ 仅供查看 · 禁止商用 · 禁止用于毕业设计
>
> 本仓库为**代码展示**，仅供阅读与技术参考。
>
> **您不得：**
> - 用于任何商业或盈利目的
> - **作为毕业设计、学位论文、课程作业或竞赛作品提交**
> - 再分发、镜像、转载或作为其他项目的基础代码
> - 修改后对外发布，或移除许可与版权声明
>
> 允许：在线浏览、克隆到本地阅读代码。
>
> 完整条款见 [LICENSE](LICENSE)（专有许可协议），第三方组件信息见 [THIRD_PARTY.md](THIRD_PARTY.md)。
>
> **浏览、克隆或下载即表示您同意上述条款。不同意请立即停止并删除全部副本。**

## 项目简介

面向 K12 学校的一体化智慧教育平台，围绕「教、学、考、评、管、育」全流程，为教师、学生、家长和学校管理者提供 PC 管理后台、桌面客户端与移动端的一致体验。

- **教学闭环**：备课 → 授课 → 作业 → 考试批改 → 学情诊断 → 分层练习 → 效果反馈
- **AI 原生**：教师、学生、家长三类教育 Agent，17 个专项角色，内置 Agentic RAG 知识问答与受控写操作
- **课堂实时互动**：白板授课同步板书，视频直播与多档回放，课堂互动统计与师生文字交流
- **多端协同**：PC 管理后台、Electron 桌面客户端、Flutter 移动端（Android / iOS / HarmonyOS）
- **安全可控**：多租户、角色与数据权限、写操作草案确认、服务端二次鉴权、调用审计

## 在线演示

本仓库不包含任何线上环境地址、账号或口令。部署完成后访问你自己的域名即可体验，初始管理员账号请通过部署脚本或环境变量创建。

> 演示环境仅供功能体验，请勿用于生产环境。仓库中的截图与种子数据均为合成测试数据，不包含真实学校、教师或学生信息。

## 界面预览

### 桌面端

PC 管理后台采用 Vue 3 + Vben + Element Plus，覆盖工作台、基础档案、教学教务、考试、学情、心理服务、学生发展、督导与报表；Electron 桌面客户端复用同一套教育能力，并增强扫描、打印、快捷键与自动更新等桌面体验。

![智慧教育桌面端](.image/education/desktop-admin.png)

### 移动端

Flutter 一套代码覆盖 Android、iOS、HarmonyOS，内置教师、学生、家长三种角色工作台，身份与数据范围由服务端按任教关系、监护关系解析。

<table>
  <tr>
    <td align="center"><img src=".image/education/mobile-teacher-home.jpg" width="220" alt="教师工作台" /><br />教师工作台</td>
    <td align="center"><img src=".image/education/mobile-parent-home.jpg" width="220" alt="家长工作台" /><br />家长工作台</td>
    <td align="center"><img src=".image/education/mobile-student-home.jpg" width="220" alt="学生首页" /><br />学生首页</td>
  </tr>
</table>

### AI 教育助手

教师、学生、家长分别对应教学助手、学习助手和家校助手，支持多会话、流式输出、文件与图片分析、知识库引用和待确认操作。

<table>
  <tr>
    <td align="center"><img src=".image/education/mobile-teacher-agent.jpg" width="220" alt="教学助手" /><br />教学助手</td>
    <td align="center"><img src=".image/education/mobile-student-agent.jpg" width="220" alt="学习助手" /><br />学习助手</td>
    <td align="center"><img src=".image/education/mobile-parent-agent.jpg" width="220" alt="家校助手" /><br />家校助手</td>
  </tr>
</table>

## 核心功能

### 教学工作台

- 按授权范围汇总考试、复核任务、覆盖度与待办事项，一键进入考试工作空间
- 教师可快速查看任课班级、任教科目、学生名单与当前教学进度

### 基础档案

- 教育局、学校、校区、学年、学期、年级、班级、学科
- 教师档案、学生档案、家长档案、监护关系、班级任课
- 组织、角色与数据范围统一由服务端校验，支持多租户与跨校隔离

### 教务管理

- 周课表：按学年、学期、教师查看与编排课程
- 调课管理：调课申请、审批、撤销与记录留痕
- 作息方案：作息时间与节次配置
- 座位表：按班级编排座位并维护学生座位关系
- 考场安排：按排名或规则生成考场与座位

### 教学白板

- 多页画布、组件素材、版本历史与恢复
- 发布、归档、共享与复制，支持公共模板库
- 编辑、演示、授课记录、课堂回放
- 实时课堂：教师同步事件，学生书写、举手、答题，课后生成互动统计与课堂复盘
- **课堂互动**：教师发起选择题与文本题，学生举手与作答，实时统计参与率、正确率与选项分布，生成 Agent 课堂总结
- **课堂交流**：师生文字聊天，支持消息撤回、教师禁言与「学生可发言」开关；课堂结束后自动关闭发言
- **视频直播**：编辑白板时一键开播，桌面端采集当前窗口画面并按分片上传；学生端免插件观看，无需转码
- **直播回放**：直播结束后自动转码为多档清晰度 MP4；网页端提供 360p 流畅画质，桌面端凭签名票据观看高清档；回放页以缩略图墙横向浏览全部场次，点击切换
- AI 白板：选区知识联动、自动出题、手写与公式识别

<table>
  <tr>
    <td align="center"><img src=".image/education/whiteboard-math.png" width="320" alt="白板手写公式" /><br />手写公式识别</td>
    <td align="center"><img src=".image/education/whiteboard-ocr.png" width="360" alt="白板识别与复核" /><br />识别结果与人工复核</td>
  </tr>
</table>

### 作业管理

- 作业草稿、立即发布、定时发布、关闭与删除
- 附件与题目组合作业，按班级、学科定向发布
- 提交名单包含未提交学生，支持批改、进度统计与完成情况追踪

### 考试与评价

- 考试管理、知识点管理、题库管理
- 蓝图组卷、教学计划组卷、试卷打印
- 成绩录入：逐题录分与表格录入，支持分页、重复校验与并发控制
- 扫描判卷：PaddleOCR + 大模型判卷 + 教师人工复核，保留原卷与复核回执
- 成绩管理、排名快照、升学档案、考场安排

### 学情分析与个性化学习

- 成绩学情分析：个人、班级、年级、学校多维度指标与趋势
- 知识点诊断、错题分析、偏科分析
- 学习计划、分层练习、学习干预
- 成绩分析报表、运行报表、心理风险报表；成绩分析报表支持 CSV 导出与打印

### 心理服务

- 心理量表、心理测评、心理预警
- 心理引导内容审核与发布
- 心灵树洞：学生匿名发布，内容审核与风险处置
- AI 心理咨询：咨询记录、风险评估与人工跟进

### 学生发展

- 成长档案、荣誉记录、实践活动
- 违纪档案、整改记录
- 综合素质评价：多维度评分、审核与等级汇总
- **学生请假**：移动端学生或家长提交请假申请，班主任或任课教师审批，支持撤回、详情查看与审批记录留痕

### 督导与教师发展

- 学校监管、政策通知、数据上报
- 督查任务、督查记录、合规审计
- 课堂监控、居家监控
- 教师发展档案、教师培训

## AI 教育 Agent

### 角色助手

| 角色 | 助手 | 典型能力 |
| --- | --- | --- |
| 教师 | 教学助手 | 班级学情、备课建议、作业讲评、学生画像 |
| 学生 | 学习助手 | 知识点讲解、错题分析、学习计划、拍照答疑 |
| 家长 | 家校助手 | 孩子学情、学习建议、家校沟通、成绩趋势 |

### 专项角色

请求按意图路由到 17 个职责明确的专项角色，角色只约束表达与流程，不授予任何权限；业务权限仍由 Java 工具校验。

| 分类 | 专项角色 |
| --- | --- |
| 通用 | 通用问答、文件与图片识别、学校知识检索 |
| 学情 | 学情分析、错题诊断、学习计划 |
| 教务 | 成绩录入、题库录入、智能组卷、AI 批改、考场安排、课表查询、教务操作 |
| 心理 | 心理支持（非诊断性情绪支持与受控测评） |
| 身份 | 学生自助、家长查询、权限边界核对 |

写操作类角色（成绩录入、题库录入、智能组卷、AI 批改、教务操作）只生成待确认草案，不直接修改业务数据。

### 核心机制

- **工具调用**：覆盖成绩、学情、错题、课表、任课、考试、题库、知识库等教育工具，按登录身份动态开放
- **受控写操作**：所有写操作先生成草案，经人工确认后由 Java 服务端重新鉴权执行，避免模型直接修改业务数据
- **Agentic RAG**：MySQL 权限白名单 → Qdrant 向量召回 + BM25 关键词召回 → RRF 融合 → Reranker 重排；证据不足时明确提示，不编造学校事实
- **流式体验**：SSE 流式输出，支持多会话、应用级后台生成、断线恢复与重试幂等
- **对话澄清**：关键信息缺失时先提出一个最关键的问题；有多个候选时给出可点击选项，不擅自猜测用户意图
- **危机护栏**：心理类话题进入路由前先做风险识别，命中后按受控流程处理，不做诊断性结论
- **数学与图表渲染**：公式与图表在对话中直接渲染，OCR 结果做格式归一化
- **模型治理**：多供应商路由、超时重试、并发与配额限制、熔断与费用统计
- **安全审计**：每次工具调用返回 traceId，审计记录工具名、耗时、结果数量与数据范围快照，不保存令牌与提示词正文

## 多端支持

| 端 | 技术栈 | 说明 |
| --- | --- | --- |
| PC 管理后台 | Vue 3 + Vben Admin + Element Plus + VXE Table + Univer | 全量教学管理、考试、学情、心理、督导与报表 |
| 桌面客户端 | Electron + TypeScript | Windows / macOS，支持快捷唤起、本地附件、扫描仪、打印机与自动更新 |
| 移动端 | Flutter + Riverpod + go_router + Dio | Android / iOS / HarmonyOS，教师、学生、家长三种角色 |
| 服务端 | Java 25 + Spring Boot 4.1 + MyBatis-Plus + MySQL + Redis | 多租户、数据权限、SSO、WebSocket、定时任务 |
| AI Agent | Python 3.13 + FastAPI + LangGraph + LangChain + PostgreSQL + Qdrant | 流式对话、Agentic RAG、检查点、审批与审计 |

### 移动端功能模块

覆盖 16 个业务模块：首页、教师工作台、学生、家长、班级、作业、考试、学习、消息、请假、心理、树洞、Agent 对话、门户、个人中心与法务合规。

### 桌面端硬件接入

| 能力 | 说明 |
| --- | --- |
| 扫描仪 | 试卷与文档扫描，对接扫描判卷流程 |
| 打印机 | 本地打印，支持试卷与报表输出 |
| 串口设备 | 外接硬件设备通信 |
| 窗口采集 | 白板视频直播的画面来源 |
| 自动更新 | 客户端版本检测与增量更新 |
| 深度链接 | 从外部应用直接唤起指定页面 |

## 技术架构

| 层次 | 组成 |
| --- | --- |
| 接入层 | PC 管理后台、Electron 桌面端、Flutter 移动端 |
| 业务层 | Java 服务端：系统管理、智慧教育、AI 大模型 |
| AI 层 | Agent V2：LangGraph 状态图、专项 Agent、教育工具、Agentic RAG |
| 数据层 | MySQL（业务数据）、Redis（缓存与令牌）、PostgreSQL（Agent 检查点）、Qdrant（向量检索） |
| 部署层 | Docker Compose + Nginx，支持独立数据库、对象存储与反向代理 |

```
PC / 桌面端 / 移动端
        │ HTTPS / SSE
        ▼
Java 服务端（Spring Boot 4）
        │                    ┌──────────────┐
        ├── MySQL / Redis ───│  业务数据     │
        │                    └──────────────┘
        ▼
Agent V2（Python / LangGraph）
        │
        ├── PostgreSQL（会话检查点）
        └── Qdrant（知识库向量检索）
```

## 工程结构

```text
yudao-server/                                        服务端启动模块
yudao-module-education/                              智慧教育业务模块
yudao-module-ai/                                     AI 大模型、知识库与模型配置
yudao-framework/                                     框架与基础组件
yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/    PC 管理后台
desktop/                                             Electron 桌面客户端
yudao-app-flutter/                                   Flutter 移动端
agent-v2/                                            Agent V2 运行时
deploy/education/                                    Docker 容器化部署
sql/                                                 MySQL 等数据库脚本
docs/                                                设计、部署与验收文档
```

## 快速开始

### 环境要求

- JDK 25、Maven 3.9+
- Node.js 20+、pnpm 11+
- Flutter 3.41+、Dart 3.10+
- Python 3.13
- MySQL 8+/9、Redis 7；Agent V2 需要 PostgreSQL 16 与 Qdrant

### 初始化数据库

按 `sql/` 目录选择对应数据库的初始化脚本，并执行 `sql/mysql` 下的智慧教育增量脚本。

### 启动服务端

修改 `yudao-server/src/main/resources/application-local.yaml` 中的数据源与 Redis 配置后启动：

```bash
mvn -pl yudao-server -am clean package -DskipTests
java -jar yudao-server/target/yudao-server.jar
```

默认端口为 `48080`。

### 启动 PC 管理后台

```bash
cd yudao-ui/yudao-ui-admin-vben-master
pnpm install
pnpm dev:ele
```

### 启动移动端

```bash
cd yudao-app-flutter
flutter pub get
flutter run \
  --dart-define=API_BASE_URL=http://127.0.0.1:48080/admin-api \
  --dart-define=AGENT_V2_BASE_URL=http://127.0.0.1:48090
```

### 启动 Agent V2

> 以下步骤用于本地开发与首次搭建。生产或联调环境请通过环境变量配置后端地址与密钥，不要把真实地址、账号或密钥写入仓库。

```bash
cd agent-v2
cp .env.example .env
python3.13 -m venv .venv
.venv/bin/pip install -e '.[dev]'
.venv/bin/uvicorn education_agent_v2.main:app --host 127.0.0.1 --port 48090
```

模型密钥由 Java 服务端统一管理，Agent V2 不保存、不转发密钥。

## 容器化部署

`deploy/education/` 提供 PC 管理后台、Java 服务端、Agent V2、MySQL、Redis、PostgreSQL、Qdrant 与 Reranker 的 Docker Compose 部署方案。

```bash
cd deploy/education
cp .env.example .env
# 编辑 .env，配置域名、数据库密码与模型编号
docker compose up -d
```

详细步骤、数据迁移、备份恢复与安全配置见 [deploy/education/README.md](deploy/education/README.md)。

## 文档

- [移动端说明](yudao-app-flutter/README.md)
- [Agent V2 说明](agent-v2/README.md)
- [Docker 部署](deploy/education/README.md)
- [安全与数据说明](SECURITY.md)：仓库不包含真实数据与密钥，以及漏洞报告方式

## 许可协议

本仓库适用 [LICENSE](LICENSE) 中的**专有许可协议**：

| 用途 | 是否允许 |
|---|---|
| 在线浏览代码 | ✅ 允许 |
| 克隆到本地阅读学习 | ✅ 允许 |
| 引用不超过 20 行片段并注明出处 | ✅ 允许 |
| 商业使用 / 盈利目的 | ❌ 禁止 |
| **毕业设计、学位论文、课程作业** | ❌ 禁止 |
| 竞赛、评奖、申报材料 | ❌ 禁止 |
| 再分发、镜像、转载 | ❌ 禁止 |
| 修改后对外发布 / 衍生作品 | ❌ 禁止 |
| 移除许可与版权声明 | ❌ 禁止 |

如需超出上述范围的使用，请通过 Issue 联系作者获取**书面授权**。
口头约定或第三方转述均不构成有效授权。

第三方组件与许可信息见 [THIRD_PARTY.md](THIRD_PARTY.md)。

项目仍在持续迭代，功能范围与实际行为以部署环境、角色权限和对应文档为准。
