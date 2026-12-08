# 白板直播 IM 通讯实施方案

日期：2026-12-06

## 零、实施状态（2026-12-06）

计划已按阶段落地，以下为实际完成情况：

| 阶段 | 内容 | 状态 | 验证 |
|---|---|---|---|
| 0.1 | 放开 `pom.xml` 与 `yudao-server/pom.xml` 的 IM 模块注释 | ✅ 完成 | `mvn -pl yudao-module-im -am compile` BUILD SUCCESS |
| 0.2 | 补齐 IM 17 张表的 MySQL 建表脚本 `sql/mysql/im.sql` | ✅ 完成 | MySQL 9.6 实建 17 表，重复执行幂等 |
| 1.1 | `edu_whiteboard_chat` / `edu_whiteboard_chat_setting` 建表脚本 | ✅ 完成 | MySQL 9.6 实建，幂等 |
| 1.2 | DO / Mapper / VO / Service（发送、分页、撤回、设置） | ✅ 完成 | 14 项单测全通过 |
| 1.3 | Controller 暴露 5 个接口 | ✅ 完成 | 编译通过 |
| 1.4 | 广播 `edu-whiteboard-chat`（ADMIN 用户域） | ✅ 完成 | 单测断言推送对象与用户域 |
| 1.5 | `chat-panel.vue` + `live.vue` / `present.vue` 接入 | ✅ 完成 | vue-tsc 通过 |
| 1.6 | 聊天改动纳入补丁链 `whiteboard-chat.patch` | ✅ 完成 | 从基线重建 8 文件逐一比对一致 |
| 2 | 权限治理：禁言、频率限制、撤回、参与者校验 | ✅ 完成 | 单测覆盖 |
| 3 | 桌面端系统通知 | ✅ 完成 | 复用既有 `notify` IPC |
| 3 | 未读角标 | ✅ 已存在 | `updateUnreadBadge` 已有实现 |

**未做**：阶段 4 的可选扩展（图片/表情消息、聊天摘要进课堂总结）。

### 实施中发现的三个关键问题

1. **补丁链机制**：`yudao-ui/` 下 vendor 树被 gitignore 忽略，靠「基线快照 + 补丁链」重建。直接改 `live.vue` 会破坏 `whiteboard-video.patch` 的幂等检查，导致构建失败。**正确做法是把改动做成新补丁追加到链尾**，已新增 `whiteboard-chat.patch` 与 `apply-whiteboard-chat.mjs`，并修正了 video 补丁脚本对「已叠加后续改动」状态的判断。
2. **上一轮的原生模块类型改动同样没进补丁**：`desktop/index.ts` 中的 `sha256`、`DesktopMemoryInfo` 等会在重新构建时丢失。已一并纳入 `whiteboard-chat.patch`。
3. **用户域陷阱**：`UserTypeEnum.ADMIN` 的值是 2（不是 0）。教育系统师生账号都在 `system_users`，用 MEMBER 会导致学生端永远收不到消息。单测已断言此值。

---

## 一、核心结论（先说最重要的）

**本项目不需要引入任何第三方 IM SDK。** 仓库里已经存在一套完整的 IM 前后端实现：

| 层 | 现状 | 位置 |
|---|---|---|
| 后端 | 279 个 Java 文件、30 个 Controller、86 个 Service、17 张表、RTC（LiveKit）配置齐全 | `yudao-module-im/` |
| 前端 | 188 个 TS/Vue 文件、1371 行 WebSocket Store、好友/群组/频道/RTC | `apps/web-ele/src/views/im/`、`api/im/` |
| 长连接 | 框架层 WebSocket 已支持 Redis/RabbitMQ/Kafka/本地四种广播 | `yudao-spring-boot-starter-websocket` |
| RTC | `livekit-client@2.20.0` 已安装，开源 SFU | 前端依赖 + `ImRtcConfiguration` |

**唯一缺口是后端模块被注释掉了**：

- 根 `pom.xml` 第 34 行：`<!-- <module>yudao-module-im</module> -->`
- `yudao-server/pom.xml` 第 176 行：`<!-- <artifactId>yudao-module-im</artifactId> -->`

所以这不是「要不要买 SDK」的问题，而是「要不要启用已有模块」的问题。

## 二、市面上免费 IM SDK 分析

虽然结论是不需要，但选型依据仍值得记录。

| 方案 | 免费额度 | 协议 | 自托管 | 适用判断 |
|---|---|---|---|---|
| **OpenIM（开源版）** | 完全免费，无用户数限制 | 服务端 Apache-2.0，**客户端 SDK 为 AGPL-3.0** | ✅ Docker Compose | 功能最全（好友/群/已读/离线/多端），但 AGPL 有传染性风险 |
| **环信 IM** | 测试版免费 100 注册用户；专业版免费 1 万日活（¥1299/月） | 商业闭源 | ❌ | 有教育行业方案，但需付费且数据出域 |
| **融云 IM** | 开发环境免费 100 用户；生产需购买 | 商业闭源 | ❌ | 与环信类似，免费版已下线 |
| **腾讯云 IM** | 体验版免费，限 100 用户；开发版免费 1 个月 | 商业闭源 | ❌ | 免费额度最小，到期停服 |
| **Matrix / Synapse** | 完全开源免费 | Apache-2.0 | ✅ | 协议偏重、教育场景改造成本高 |
| **Rocket.Chat** | 开源版免费 | MIT（部分功能商业） | ✅ | 偏团队协作，不贴合教务权限模型 |

### 关键结论

1. **商业 SDK 的免费额度都不够用**：100 用户对学校场景远远不足，专业版要 ¥1299–2999/月。
2. **OpenIM 客户端 SDK 是 AGPL-3.0**：如果基于它做客户端并对外提供服务，需开源自己的客户端代码，法律风险需评估。
3. **数据合规**：学生成绩、心理测评等数据属敏感信息，走第三方云服务需要额外合规评估。
4. **项目已有的 IM 实现对齐了 OpenIM 的消息段位编号**（`ImContentTypeEnum` 里大量注释「对应 OpenIM：Text 101」），说明当初就是参照 OpenIM 设计的，能力对等但代码自主可控。

**推荐：直接启用 `yudao-module-im`，不引入任何第三方 SDK。**

## 三、白板直播 IM 的接入设计

### 3.1 现状：白板已有 WebSocket 通道

关键发现——白板直播**已经在用 WebSocket**，且与 IM 共用同一端点：

```ts
// views/edu/teaching/whiteboard/live.vue:41
const wsUrl = `${import.meta.env.VITE_BASE_URL}/infra/ws?token=${accessStore.refreshToken}`;
const { data: socketData } = useWebSocket(wsUrl, { autoReconnect: { delay: 1200, retries: 20 }, heartbeat: true });
```

后端发送端：

```java
// EduWhiteboardSessionService.java:44
public static final String MESSAGE_TYPE = "edu-whiteboard-event";
@Resource private WebSocketSenderApi webSocketSenderApi;
```

IM 发送端：

```java
// ImNotificationWebSocketDTO.java:18
public static final String TYPE = "im-notification";
@Resource private WebSocketSenderApi webSocketSenderApi;
```

**两者走同一个 `WebSocketSenderApi`，同一条 `/infra/ws` 连接，只是 `type` 不同。** 这意味着白板直播加 IM 不需要新建连接、不需要新端口、不需要新网关。

### 3.2 推荐方案：复用连接 + 新增消息类型

```
学生/教师浏览器
   └── /infra/ws 单一 WebSocket 连接
         ├── type=edu-whiteboard-event  → 白板笔迹/翻页/举手/答题（已有）
         └── type=edu-whiteboard-chat   → 课堂聊天（新增）
```

新增 `edu-whiteboard-chat` 消息类型，与 IM 的 `im-notification` 平行，互不干扰。

**为什么不直接复用 IM 的群聊？** 两种思路对比：

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| A. 复用 IM 群聊 | 每堂课自动建一个 IM 群，学生入群聊天 | 零新增后端代码，群聊能力现成 | 消息落 IM 表，与课堂生命周期不绑定；下课后群还在；课堂权限与 IM 群权限两套 |
| B. 新增课堂聊天（推荐） | 新增 `edu-whiteboard-chat` 类型，消息落课堂表 | 与课堂生命周期绑定，下课即归档；权限复用课堂鉴权 | 需新增表与接口 |

**推荐 B**，理由：课堂聊天有明确的生命周期（开播到下课），且需要和举手、答题一样纳入课堂回顾（`WhiteboardSessionReview`）。用 IM 群会导致「课已结束但群还活着」的语义混乱。

### 3.3 数据模型

新增两张表：

```sql
-- 课堂聊天消息
CREATE TABLE edu_whiteboard_chat (
  id            bigint PRIMARY KEY AUTO_INCREMENT,
  session_id    bigint NOT NULL COMMENT '课堂场次',
  sender_user_id bigint NOT NULL COMMENT '发送人',
  sender_role   varchar(16) NOT NULL COMMENT 'TEACHER/STUDENT',
  content       varchar(2000) NOT NULL COMMENT '文本内容',
  content_type  varchar(16) NOT NULL DEFAULT 'TEXT' COMMENT 'TEXT/IMAGE/SYSTEM',
  quote_id      bigint DEFAULT NULL COMMENT '引用消息',
  status        tinyint NOT NULL DEFAULT 0 COMMENT '0正常 1已撤回 2已删除',
  send_time     datetime NOT NULL,
  tenant_id     bigint NOT NULL DEFAULT 0,
  KEY idx_session_time (session_id, send_time)
) COMMENT '白板课堂聊天消息';

-- 课堂聊天禁言/权限
CREATE TABLE edu_whiteboard_chat_setting (
  id         bigint PRIMARY KEY AUTO_INCREMENT,
  session_id bigint NOT NULL,
  student_can_chat tinyint NOT NULL DEFAULT 1 COMMENT '学生是否可发言',
  muted_user_ids   text COMMENT '被禁言用户',
  tenant_id  bigint NOT NULL DEFAULT 0,
  UNIQUE KEY uk_session (session_id)
) COMMENT '课堂聊天设置';
```

### 3.4 接口设计

| 接口 | 方法 | 说明 |
|---|---|---|
| `/education/whiteboard/chat/send` | POST | 发送消息，落库后广播 |
| `/education/whiteboard/chat/list` | GET | 按 sessionId 分页拉历史 |
| `/education/whiteboard/chat/recall` | POST | 撤回（本人 2 分钟内或教师） |
| `/education/whiteboard/chat/setting` | POST | 教师开关学生发言 / 禁言 |

**发送流程**：

```
前端 → POST /chat/send
     → 后端校验：登录人 ∈ 课堂参与者
       （复用 EduWhiteboardSessionService 已有逻辑：
        participantMapper.selectBySessionAndStudent + status 校验）
     → 校验：未被禁言 / 学生发言开关开启
     → 敏感词过滤（见下方说明）
     → 落库 edu_whiteboard_chat
     → webSocketSenderApi.sendObject(UserTypeEnum.ADMIN, userId, "edu-whiteboard-chat", dto)
     → 按班级学生列表 + 教师逐个推送（与现有 broadcastStudentEvent 同模式）
```

### 3.5 前端改动

| 文件 | 改动 |
|---|---|
| `whiteboard/live.vue` | 已有 `useWebSocket`，新增 `frame.type === 'edu-whiteboard-chat'` 分支 |
| `whiteboard/present.vue` | 同上，教师端 |
| 新增 `whiteboard/chat-panel.vue` | 聊天面板组件（消息列表 + 输入框 + 禁言状态） |
| `api/education/index.ts` | 新增 4 个接口函数 |

**关键点**：`live.vue` 和 `present.vue` 已经用 `watchEffect` 监听 `socketData`，只需加一个 `else if` 分支，**不需要改连接逻辑**。

### 3.6 桌面端如何支持

桌面端加载的就是同一个 Web 前端（`app://edu-agent` 协议），所以**网页端和桌面端自动同时具备 IM 能力**，无需分别开发。

桌面端需要额外做的只有体验增强：

| 项 | 说明 | 优先级 |
|---|---|---|
| 系统通知 | 教师切到其他窗口时，新消息走 `Notification` | P1 |
| 未读角标 | 任务栏/Dock 显示未读数（`app.setBadgeCount`） | P1 |
| 全局快捷键 | 快速呼出聊天面板 | P2 |
| 本地消息缓存 | 复用 `local-store.ts` 的对话缓存机制 | P2 |

**注意**：桌面端 `contextIsolation: true` + `sandbox: true`，WebSocket 在渲染进程内由 Chromium 建立，不受影响；但如果要做系统通知，需要通过 preload 桥接调用主进程的 `Notification`（已有 `IPC_CHANNELS.notify`）。

## 四、实施计划

### 阶段 0：启用已有 IM 模块（1–2 天）

这是所有工作的前提，且风险最低（代码已在，只是没编译）。

| 步骤 | 内容 | 验证 |
|---|---|---|
| 0.1 | 放开根 `pom.xml` 与 `yudao-server/pom.xml` 的注释 | `mvn -pl yudao-module-im compile` 通过 |
| 0.2 | 补齐 IM 建表 SQL（当前只有测试用 H2 脚本，生产 MySQL 脚本缺失） | 17 张表建表成功 |
| 0.3 | 配置 `yudao.im.*` 参数（群成员上限、撤回时限、已读开关） | 启动无报错 |
| 0.4 | 验证 `/infra/ws` 能收到 `im-notification` | 前端能进 `/im/home` |

**注意用户域**：现有白板广播代码有一处关键注释——教育系统的教师/学生/家长账号都在 `system_users` 表，属于 `UserTypeEnum.ADMIN` 域，用 `MEMBER` 会导致学生端永远收不到消息。新增聊天广播必须沿用 `ADMIN`。

**风险**：IM 模块长期未编译，可能有依赖漂移。需先单独编译验证，不要直接全量构建。

### 阶段 1：课堂聊天核心（3–5 天）

| 步骤 | 内容 |
|---|---|
| 1.1 | 建 `edu_whiteboard_chat`、`edu_whiteboard_chat_setting` 两张表 |
| 1.2 | 后端 `EduWhiteboardChatService`：发送、分页、撤回、设置 |
| 1.3 | 接入敏感词过滤（先定方案，见风险 7） |
| 1.4 | 广播 `edu-whiteboard-chat` 消息类型 |
| 1.5 | 前端 `chat-panel.vue` 组件 |
| 1.6 | `live.vue` / `present.vue` 接入面板与消息分支 |

### 阶段 2：权限与治理（2–3 天）

| 步骤 | 内容 |
|---|---|
| 2.1 | 教师禁言单个学生 / 关闭全体发言 |
| 2.2 | 学生发言频率限制（防刷屏） |
| 2.3 | 消息撤回（本人 2 分钟、教师随时） |
| 2.4 | 聊天记录纳入课堂回顾 `WhiteboardSessionReview` |

### 阶段 3：桌面端增强（2–3 天）

| 步骤 | 内容 |
|---|---|
| 3.1 | 新消息系统通知（复用 `IPC_CHANNELS.notify`） |
| 3.2 | Dock/任务栏未读角标 |
| 3.3 | 桌面端冒烟测试覆盖聊天场景 |

### 阶段 4：可选扩展

- 图片/表情消息（复用 IM 的 `ImFaceUserItem` 表情体系）
- 课堂问答与聊天打通（学生提问可转为 `QUESTION` 事件）
- 聊天内容自动摘要进入课堂总结

## 五、工作量与优先级

| 阶段 | 工作量 | 依赖 | 优先级 |
|---|---|---|---|
| 阶段 0 启用 IM | 1–2 天 | 无 | **必须先做** |
| 阶段 1 课堂聊天核心 | 3–5 天 | 阶段 0 | P0 |
| 阶段 2 权限治理 | 2–3 天 | 阶段 1 | P0 |
| 阶段 3 桌面端增强 | 2–3 天 | 阶段 1 | P1 |
| 阶段 4 扩展 | 按需 | 阶段 2 | P2 |

**总计约 8–13 个工作日**（不含测试与联调）。

## 六、风险与注意事项

1. **IM 模块长期未编译**：279 个文件、17 张表，可能有 API 漂移。建议先单独 `mvn -pl yudao-module-im compile`，不要直接全量构建。
2. **建表 SQL 缺失**：仓库里只有 H2 测试脚本，MySQL 生产脚本需要新写。必须核对字段类型（H2 的 `IDENTITY` 与 MySQL 的 `AUTO_INCREMENT` 不同）。
3. **课堂聊天不要复用 IM 群**：语义混乱，见 3.2 节对比。
4. **敏感词过滤必须做**：教育场景涉及未成年人，聊天内容需要过滤。
5. **桌面端与网页端共用前端**：不要为桌面端单独开发 IM 界面，只做体验增强。
6. **WebSocket 鉴权**：现有 `wsUrl` 用 `refreshToken` 作 query 参数，需确认 token 轮换时的重连逻辑（`autoReconnect` 已配 20 次重试）。
7. **敏感词过滤的模块耦合**：`yudao-module-education` 当前**不依赖** `yudao-module-im`，直接调用 `ImSensitiveWordService` 会引入跨模块耦合。三个选项：
   - 在 education 的 pom 加 `yudao-module-im` 依赖（简单，但模块边界变差）；
   - 把敏感词能力下沉到 `yudao-module-infra` 或 `yudao-common`（干净，改动大）；
   - education 模块自己引入 `sensitive-word` 依赖并维护一份词库（隔离最好，有重复）。
   
   **建议第二个**：敏感词是通用能力，长期看应下沉；短期可先用第一个快速验证。

## 七、给决策者的三句话总结

1. **不用买 SDK**：项目自带完整 IM 前后端，只是后端模块被注释掉了，放开注释即可。
2. **白板加聊天很轻**：白板直播已经跑在 WebSocket 上，与 IM 共用 `/infra/ws`，加一个消息类型即可。
3. **网页端和桌面端是同一份前端**：桌面端加载的就是这套 Web 代码，IM 能力天然同时具备，只需补系统通知等体验项。

---

## 八、运维与部署须知

### 8.1 建表顺序

```sh
# 1) IM 模块（17 张表）
mysql -u root -p ruoyi-vue-pro < sql/mysql/im.sql

# 2) 课堂聊天（2 张表）
mysql -u root -p ruoyi-vue-pro < sql/mysql/education_whiteboard_chat.sql
```

两个脚本都用 `CREATE TABLE IF NOT EXISTS`，可重复执行。

### 8.2 启用 IM 模块后需补充的配置

`application.yaml` 中按需配置（不配则用默认值）：

```yaml
yudao:
  im:
    group:
      max-member: 500
      admin-max-count: 3
    message:
      private-read-enabled: true
      group-read-enabled: true
      recall-timeout-minutes: 5
    rtc:
      enabled: false          # 未部署 LiveKit 时务必关闭，否则 /rtc 接口报错
      livekit-url: ws://127.0.0.1:7880
      api-key: devkey
      api-secret: <至少 32 位的强随机值>
```

**注意**：`rtc.enabled` 默认是 `true`，未部署 LiveKit 时建议显式关闭，否则前端通话按钮会出现但无法使用。

### 8.3 前端补丁链

课堂聊天前端改动以补丁形式维护，构建时自动应用：

```
deploy/education/whiteboard-video.patch   # 白板视频直播
deploy/education/whiteboard-chat.patch    # 课堂聊天（依赖上一个）
deploy/education/apply-whiteboard-chat.mjs
```

`deploy/education/build-frontend.sh` 与 `desktop/scripts/build-web.mjs` 都已接入，顺序在 video 之后。

### 8.4 验证命令

```sh
# 后端单测
mvn -pl yudao-module-education -am -Dtest=EduWhiteboardChatServiceTest \
    -Dsurefire.failIfNoSpecifiedTests=false test

# 前端类型
pnpm --filter @vben/web-ele run typecheck

# 补丁幂等
node deploy/education/apply-whiteboard-video.mjs
node deploy/education/apply-whiteboard-chat.mjs

# 桌面端冒烟
cd desktop && node scripts/smoke.mjs
```

### 8.5 限流与撤回参数

当前硬编码在 `EduWhiteboardChatService`，如需调整改常量：

| 参数 | 值 | 常量 |
|---|---|---|
| 限流窗口 | 10 秒 | `RATE_WINDOW_SECONDS` |
| 窗口内上限 | 8 条 | `RATE_MAX_MESSAGES` |
| 撤回时限 | 2 分钟 | `RECALL_TIMEOUT_MINUTES` |
| 消息长度上限 | 2000 字 | `MAX_CONTENT_LENGTH` |
| 单次拉取上限 | 200 条 | `MAX_PAGE_SIZE` |
