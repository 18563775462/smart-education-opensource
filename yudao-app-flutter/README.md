# 智慧教育移动端（Flutter）

本目录是智慧教育学生、家长、教师移动端。目标平台为 Android、iOS 与
HarmonyOS NEXT，共用现有芋道智慧教育后端和 Agent V2。

## 二次开发基线

- 业务 UI 基线：AshaDeep School Management System，MIT License，固定上游提交
  `c3661c7`。
- 三端工具链：CPF-Flutter `3.41.10-ohos-1.0.1`，BSD-3-Clause。
- 只复用上游 Flutter 前端，不引入上游 Spring Boot、PostgreSQL、Firebase 或支付后端。
- 上游许可和原始说明保存在 `LICENSE-UPSTREAM`、`README-UPSTREAM.md`。

详细选型与迁移边界见 [docs/open-source-evaluation.md](docs/open-source-evaluation.md)。

## 目标模块

- 学生端：首页、作业、成绩、学情、匿名树洞、心理评测、Agent V2。
- 家长端：绑定孩子、成绩趋势、作业进度、通知、家长 Agent V2。
- 教师端：任教课表、作业发布与批改、任教班级成绩分析、教师 Agent V2。

## 当前状态

- 学生、家长、教师三种身份由服务端档案和监护/任教关系解析，客户端不能自选或伪造身份。
- 已接入 `/education/mobile/**` 真实门户接口：课表、考试/座位、成绩学情、错题、学习计划、成长档案、作业闭环、班级通知、消息与个人中心。
- 家长仅能切换已绑定孩子；教师仅能访问有效任教班级/学科；学生学习计划进度和私有作业附件均进行服务端归属校验。
- 心理评测和匿名树洞仅学生可用，树洞图片/视频使用受保护下载链路。
- Agent 仅调用 V2/Agentic RAG：支持 SSE、应用级多会话后台生成、打字机显示、文件/图片/拍照、RAG 引用、反馈和待确认操作。
- Agent 回复使用三端纯 Flutter Markdown 渲染，支持标题、粗体、列表、代码块和表格；教师询问“我的班级成绩”时，唯一有效任教范围会由服务端自动选取，多范围时再要求选择。
- 站内消息使用 WebSocket `education-mobile-message` 实时事件，断线自动重连。
- 客户端基础层已统一为 Dio（鉴权、租户头、刷新令牌、上传下载和错误翻译）、
  go_router（登录与角色路由守卫）和 Riverpod（会话、家长当前孩子及 Agent 流状态）。
- 图片选择、拍照、文件选择、视频播放和安全存储通过平台适配层调用；业务页面不直接依赖平台实现。
- 旧移动管理员、缴费、考勤、英文成绩录入和 Mock service 已从工程删除。
- Android Debug APK 已在 API 35 模拟器构建、安装和冷启动验证。CocoaPods 已安装；iOS 仍需完整 Xcode，HarmonyOS 仍需 DevEco Studio/SDK。

## 本地工具链

标准 Android/iOS Flutter：`/opt/homebrew/share/flutter/bin/flutter` (`3.41.9`)。

HarmonyOS Flutter：

```text
/Users/mengxiangwei/.cache/codex-toolchains/flutter-ohos-3.41.10/bin/flutter
Flutter 3.41.10-ohos-1.0.1 / Dart 3.11.5
```

接口地址通过构建参数传入，代码和安装包中不保存环境密钥：

```bash
flutter run \
  --dart-define=API_BASE_URL=http://127.0.0.1:48080/admin-api \
  --dart-define=AGENT_V2_BASE_URL=http://127.0.0.1:48090
```

Android 模拟器需要把宿主机地址改为 `10.0.2.2`：

```bash
flutter run -d emulator-5554 \
  --dart-define=API_BASE_URL=http://10.0.2.2:48080/admin-api \
  --dart-define=AGENT_V2_BASE_URL=http://10.0.2.2:48090
```

iOS Simulator 使用完整 Xcode，并保持 `127.0.0.1`；发布包必须改用学校可访问的
HTTPS 域名。HarmonyOS 构建使用工程固定的 CPF-Flutter，并显式配置 SDK：

```bash
export HOS_SDK_HOME=/absolute/path/to/harmonyos-sdk
/Users/mengxiangwei/.cache/codex-toolchains/flutter-ohos-3.41.10/bin/flutter build hap \
  --dart-define=API_BASE_URL=https://school.example.com/admin-api \
  --dart-define=AGENT_V2_BASE_URL=https://school.example.com/agent-v2-api
```

三端构建都只接收环境地址，不得把 API Key 或模型密钥编译进移动安装包。

## 移动端发版验证

现有环境先执行 `sql/mysql/education_agent_mobile.sql`，再部署 Java 服务与
`agent-v2`，最后发放移动端安装包。旧的 Agent 会话保留，未记录孩子编号的旧会话
不会归入任何孩子的历史。课堂聊天和视频回放使用现有的白板聊天、视频数据表与视频存储。

- Android 和 iOS 的 CI 验证 Debug APK 与模拟器构建。鸿蒙用上面的固定 SDK 构建 HAP，
  发版时另外验证正式签名包。三个平台均测试学生、家长、教师登录和跨账号隔离。
- 对话断线验证包括响应头超时、心跳中断、后台进程被回收、回前台续接、停止生成，
  以及切换孩子后打开历史。恢复过程只查询并续接原请求。
- 在三端真机用同样的长对话、首页和附件样本记录首屏、首字、掉帧和峰值内存。
  Flutter 时间线事件 `education.startup` 和 `education.agent.firstAnswer` 记录客户端耗时。
- 学生从首页进入课堂，验证浏览器直播、应用内聊天、已授权的 360p 回放，以及其他班级
  无权打开回放。系统通知、相机恢复、鸿蒙附件打开和低内存恢复均需真机验证。

## Android 正式签名

Debug 构建继续使用开发签名。Release APK/AAB 必须由维护者配置已有的正式密钥，
不会回退到 debug 签名，也不会自动创建或替换密钥。缺少配置、密钥文件不存在或
使用默认 `androiddebugkey` 时，Release 构建明确失败；Debug 构建不受影响。

本机可创建已被忽略的 `android/key.properties`（不要提交真实密码或密钥）：

```properties
storeFile=/absolute/path/to/your-release-keystore.jks
storePassword=<keystore-password>
keyAlias=<release-key-alias>
keyPassword=<key-password>
```

`storeFile` 的相对路径以 `android/` 为基准。CI 可通过机密变量注入
`EDUCATION_ANDROID_KEYSTORE_FILE`、`EDUCATION_ANDROID_KEYSTORE_PASSWORD`、
`EDUCATION_ANDROID_KEY_ALIAS`、`EDUCATION_ANDROID_KEY_PASSWORD`；每一项非空环境变量
优先于本机属性文件，避免把密码作为命令行参数。先用
`cd android && ./gradlew :app:validateReleaseSigningConfiguration` 检查配置完整性，
再传入正式 HTTPS 地址执行 Flutter release 构建。配置检查不代替密钥有效性、
签名安装、升级兼容与 Android/iOS/HarmonyOS 真机验收。
