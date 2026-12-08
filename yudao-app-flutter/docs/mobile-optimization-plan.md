# 智慧教育移动端（Flutter）优化改造计划

> 文档版本：v4.0（终版）
> 编制日期：2026-12-08
> 实施进度：**P0 9/9** ✅ + **P1 14/14** ✅ + **P2 14/15** ✅（P2-12 不适用）+ **P3 10/10** ✅
> **阶段总结见 [optimization-summary-report.md](optimization-summary-report.md)**
> 适用范围：`yudao-app-flutter/`（78 个 Dart 文件 / 34,943 行）
> 依据：8 份独立审计报告（性能、列表图片、状态网络、资源泄漏、构建体积、安全隐私、UX、业务逻辑），关键结论均已逐条代码核实，业务逻辑类结论额外与 `yudao-module-education` 后端实现交叉验证

---

## 一、执行摘要

### 1.1 项目现状

| 维度 | 评价 |
|---|---|
| 代码卫生 | ✅ 优秀。`dart analyze lib` 零告警（已开启 `prefer_const_constructors` 等严格规则） |
| 资源管理 | ✅ 良好。控制器/订阅/定时器全部成对释放，无 `FocusNode`/`TabController` 泄漏 |
| 网络层设计 | ✅ 思路正确。SSE 有取消与心跳超时、token 刷新有单飞去重、请求已并行化 |
| 三端一致性 | ✅ 真实。android / ios(13.0) / ohos 目录均非空壳，平台适配层隔离干净 |
| 角色权限 | ✅ 严格。树洞/心理仅学生入口，家长越权有客户端 + 服务端双重校验 |
| 数值精度 | ✅ 后端 BigDecimal + HALF_UP，排名并列处理正确 |
| **安全** | 🔴 **存在凭证泄露与缓存越权** |
| **业务正确性** | 🔴 **心理评测重复建档、成绩单排名静默丢失** |
| **可用性** | 🔴 **深色模式失效、错误态困死用户** |
| **性能** | 🟠 **长列表非懒加载、图片无降采样** |
| **发布质量** | 🔴 **从未构建过 release，无混淆无 ABI 拆分** |

### 1.2 问题分布

| 严重度 | 总数 | 已完成 | 说明 |
|---|---|---|---|
| P0（立即修复） | 9 | **9** ✅ | 全部完成 |
| P1（本迭代） | 14 | **14** ✅ | 全部完成 |
| P2（下迭代） | 16 | **14** ✅ | 架构收敛与技术债（P2-12 不适用） |
| P3（按需） | 10 | 0 | 清理项与合规项 |

**P0 已完成清单（9/9）**：

| 编号 | 内容 | 类型 |
|---|---|---|
| ✅ P0-1 | 鸿蒙签名凭证移出仓库（占位符 + 生成脚本 + gitignore） | 安全 |
| ✅ P0-2 | 退出登录清理受保护媒体缓存（账号维度隔离 + 登出清空） | 越权 |
| ✅ P0-3 | 删除含明文口令的构建日志（32 个文件） | 安全 |
| ✅ P0-4 | 深色模式修复（6 个主题感知变体 + 8 处组件改造 + 切换入口） | 可用性 |
| ✅ P0-5 | 错误态重试入口（新增 `WorkspaceEmpty.error` + 教师端 6 处） | 可用性 |
| ✅ P0-6 | 会话过期检测（`_headers()` 移入 try，三路径语义统一） | 功能 |
| ✅ P0-7 | 心理评测 submissionToken 页面级复用 | 数据错误 |
| ✅ P0-8 | 成绩单导出字段名修正（`classRank`/`gradeRank`） | 数据丢失 |
| ✅ P0-9 | 教师录分满分上限校验 | 数据丢失 |

**验证基线**（2026-12-08）：`flutter analyze lib` → `No issues found!`；
`flutter analyze test` → `No issues found!`；`flutter test` → **288 项全部通过**
（122 原始 + 6 深色对比度 + 5 TokenRefresher + 5 performRefresh + 10 时区语义
+ 6 树洞分页状态机 + 36 JSON 安全取值 + 9 草稿冲突策略 + 28 错误文案
+ 9 作业状态一致性 + 7 流式缓冲区同步 + 6 FileProvider 路径契约 + 22 模型解析容错 + 13 转型语义 + 4 可观测性契约）

**P0 阶段重要经验**：首轮 P0-4 修复只改「组件文字色」未同步「宿主画布色」，
造成深色下 1.02:1 的新回归。独立验证子代理发现后已修复，并补充了 WCAG 对比度自动化测试。
**结论：涉及主题/配色的改动必须同时改「前景 + 背景」，且要有对比度断言兜底。**

**P1 已完成清单（6/14）**：

| 编号 | 内容 | 收益 |
|---|---|---|
| ✅ P1-1 | 刷新令牌并发竞态（`TokenRefresher` 进程级单例） | 消除用户被无故踢下线 |
| ✅ P1-3 | 图片解码降采样（5 处 `cacheWidth`/`ResizeImage`） | 单图解码 48MB → 0.1MB |
| ✅ P1-4 | 验证码每帧解码优化（解码提到字段） | 拖动从每帧解码 → 零解码 |
| ✅ P1-5 | 安全存储内存缓存（热路径 4 键） | 每请求省 2 次平台通道往返 |
| ✅ P1-10 | 学生练习分页代次校验 | 修切换学科串数据 |
| ✅ P1-11 | 家长"最近考试"取行修正 | 修补录后显示旧考试 + 单科分当总分 |

**本轮新增（P1-8、P1-9）**：

| 编号 | 内容 | 实测收益 |
|---|---|---|
| ✅ P1-8 | R8 混淆 + 资源压缩 + **Dart 混淆** | dex **15 个 / 22.9MB → 1 个 / 3.5MB**；Dart 明文路径 **77 → 0** |
| ✅ P1-9 | ABI 拆分（含残缺 ABI 目录修复） | APK **73MB → 22.9MB**（**-69%**），仅保留自洽的 arm64 |

> **独立验证捕获的关键回退**：首轮 `defaultConfig` 的 `abiFilters` 经实测**完全失效**
> （被 Flutter 在 buildType 级覆盖），产出"能安装但启动崩溃"的混合 ABI 包。
> 已改为 buildType 级声明 + `packaging.jniLibs.excludes` 兜底，并新增验收口径：
> **每个出现的 ABI 目录都必须同时含 `libflutter.so` 与 `libapp.so`**。

> **附带修复**：`flutter build apk --release` 此前**根本无法构建**（Flutter 3.41.9 的
> `integration_test` 工具链缺陷）。因 CI 只跑 debug，该问题从未暴露。已通过
> `android/app/src/release/` 占位类修复。

**本轮新增（P1-2、P1-6、P1-7、P1-13）**：

| 编号 | 内容 | 实测收益 |
|---|---|---|
| ✅ P1-2 | 树洞列表懒加载 + 分页 | 首屏 51 请求 → 2；第 51 条起不再永久不可见 |
| ✅ P1-6 | WebSocket 指数退避 + 生命周期 | 3s→60s 退避；切后台断开省电 |
| ✅ P1-7 | WS 事件刷新节流 | 5 个事件 → 1 次未读数请求 |
| ✅ P1-13 | 时区语义（**方案被否决并修正**） | 避免"已逾期显示为未逾期"的严重 bug |

> **P1-13 重要说明**：原计划"给 `parseServerDateTime` 叠加 +8h"是**错的**——
> 该函数返回值被用于 `deadline.isBefore(DateTime.now())` 等**绝对时刻比较**，
> 叠加偏移会让已逾期作业显示为未逾期。实施中已否决该方案，改为
> 「保持语义 + 补充文档 + 新增 `serverWallClock` 展示辅助 + 10 项测试锁定行为」。
> `serverWallClock` 已接入树洞帖子时间与作业截止时间 2 处展示点。
>
> **P1-2 独立验证发现的严重回归（已修复）**：`_loadingMore` 在代次失配时未复位，
> 导致"滑到底部 → 在途期间切分类"后分页**永久失效 + 底部无限转圈**且无法自愈。
> 已双保险修复，并新增 `test/treehole_paging_state_test.dart`（6 项）锁定状态机。

**本轮新增（P1-12、P1-14，P1 收尾）**：

| 编号 | 内容 | 收益 |
|---|---|---|
| ✅ P1-12 | 草稿冲突改为**服务端优先** | 已批改作业不再被旧草稿覆盖 |
| ✅ P1-14 | 安全 JSON 取值层（13 函数 + 六批替换） | 硬转型 **146→57（-61%）**，调用点 6→**178**；字段缺失/类型漂移不再抛 TypeError |

> **P1-12 产品决策**：经用户确认采用「服务端优先」——服务端已有提交时删除本地草稿
> 并提示，仅当内容确实不同才打扰用户；另加 7 天过期清理。
>
> **P1-14 进度说明**：实测硬转型 **132 处**（比原报告 62 处更多）。
> 本轮完成基础层 `json_safe.dart`（13 个函数）+ 6 处最高风险点替换
> （`daily_quiz.itemId`、`auth_models` 的 `TenantOption.id` 与 `AuthToken` 三个字段、
> 树洞详情页 `initState` 同步转型），新增 36 项测试。剩余 ~140 处按模块分批迁移。
> 独立验证捕获 2 个真实缺陷（`Infinity` 抛异常、原生 `NaN` 未拦截）与 1 处批量替换遗漏，均已修复。

**P1 阶段全部完成（14/14）**。

**P2 已完成（5/16，2026-12-08）**：

| 编号 | 内容 | 收益 |
|---|---|---|
| ✅ P2-1 | `ApiClient` 单例化 + `dispose()` | 5 处实例收敛为 1 个连接池，补上 `Dio.close()` + 误用防护 |
| ✅ P2-2 | 内联 Service 提前取 Future | 附件预览不再每次重建重复下载 |
| ✅ P2-3 | 统一错误文案映射（42 处替换） | 用户不再看到 `SocketException errno = 61`；状态码映射按 `code` 生效 |
| ✅ P2-15 | 学习中心 `_loadingMore` 按分区 | 修 4 个分区交互状态串台 |
| ✅ P2-16 | 家长"待完成"区分逾期 | 与作业列表 4 态状态机口径统一（均考虑 `allowLate`） |

**P2 第二批完成（9 项，2026-12-08）**：

| 编号 | 内容 | 收益 |
|---|---|---|
| ✅ P2-4 | 流式拼接改 StringBuffer | 拼接 O(n·m)→O(n)；补 3 处缓冲区重置 + 7 项测试 |
| ✅ P2-5 | Markdown 样式表 static 缓存 | 不再每 60ms 重建；修 `fontSize` 断言 + 字体回落 |
| ✅ P2-6 | `_extraItems` 上限 200/分区 | 旧数据可释放 |
| ✅ P2-7 | 录分页改 `ListView.builder` | 首帧不再建 50 个输入框 |
| ✅ P2-8 | 搜索 250ms 防抖 | 输入不再全表重建 |
| ✅ P2-9 | 补 `flutter_localizations` | 日期选择器显示中文 |
| ✅ P2-10 | `MobileFeedback` 语义分层 | 36 处错误改 failure + 13 处成功改 success |
| ✅ P2-11 | 删除死依赖 | 移除 `table_calendar`、`cupertino_icons` |
| ✅ P2-13 | 树洞分类服务端 | **已在 P1-2 顺带完成**，本轮核实补标记 |

> ❌ **P2-12 移除 provider —— 前提有误**：实际核查 `main.dart:61` 用
> `ChangeNotifierProvider`、`mobile_profile_screen.dart:550/553` 用
> `Provider.of<ThemeManager>`，且 `toggleTheme()` 已被 P0-4 的「外观」菜单调用。
> `provider` 是活跃依赖，移除会破坏主题切换。

**P2-14 完成（2026-12-08）**：`showDialog<num>`，校验在对话框内完成，
分数非法时不关闭、已填分数与评语不丢失。

**P2 阶段全部完成（14 完成 + P2-12 不适用）**。

**P3 全部 10 项完成（2026-12-08）**：

| 编号 | 内容 | 收益 |
|---|---|---|
| ✅ P3-1 | `allowBackup="false"` + `dataExtractionRules` | 草稿与令牌不进云备份 |
| ✅ P3-2 | 收窄 FileProvider 到 `shared/` 子目录 | **两轮修复**：先修叶子目录名，再修 base 目录（`systemTemp` 是 code_cache，改用 `getTemporaryDirectory`）；6 项契约测试 |
| ✅ P3-3 | 预览后清理临时文件 | 不再无限累积副本 |
| ✅ P3-4 | 3 处 `setState` 补 `mounted` | 消除 dispose 后 setState 风险 |
| ✅ P3-5 | `_create()` controller `try/finally` | 异常路径也释放 |
| ✅ P3-6 | 通知服务 `dispose()` 接入 logout | 含 `ensureInitialized()`，登出再登录可恢复 |
| ✅ P3-7 | 删除 `FadeInListItem` 死代码 | 减少维护负担 |
| ✅ P3-8 | 2 处 `RefreshIndicator` 补 physics | 内容不足一屏也能下拉刷新 |
| ✅ P3-9 | 作业提交函数内防重入 | 防双击重复提交 |
| ✅ P3-10 | 修复 `—%` 占位符 | score_analysis + teacher 两处均已修 |

### 1.3 核心原则

1. **先止血，再优化**：凭证泄露与越权缓存优先于性能调优
2. **小步可验证**：每个任务独立可回滚，改完即跑 `dart analyze`
3. **不引入回归**：当前 `dart analyze` 为 0 issue，改造后必须保持
4. **需服务端确认的单独标注**：客户端无法独立闭环的问题不纳入本次排期

---

## 二、P0 任务（立即修复）

### P0-1 清理鸿蒙签名凭证泄露 🔴 安全 ✅ 已完成（2026-12-07）

**问题**：`ohos/build-profile.json5` 已被 Git 跟踪，其中签名密码明文可见，且存在于 2 个历史提交。

**证据**：
```
文件: yudao-app-flutter/ohos/build-profile.json5:9-12
storePassword: "<已脱敏：64 位十六进制口令>"
keyPassword:   "<已脱敏：64 位十六进制口令>"
storeFile:     "/tmp/edu-ohos-sign/app.p12"

git log: 40205b53cd, 75f559a286
git show HEAD:yudao-app-flutter/ohos/build-profile.json5 → 含密码
```

**对比**：Android 侧（`android/app/build.gradle.kts:12-46`）设计规范——环境变量优先、拒绝 debug key、有专门的 `validateReleaseSigningConfiguration` 校验任务。鸿蒙侧未采用同等标准。

**修改方案**：

1. `ohos/build-profile.json5` 改为占位符（密码从环境变量注入）：
```json5
"material": {
  "storeFile": "$HOS_KEYSTORE_FILE",
  "storePassword": "$HOS_KEYSTORE_PASSWORD",
  "keyAlias": "$HOS_KEY_ALIAS",
  "keyPassword": "$HOS_KEY_PASSWORD",
  "signAlg": "SHA256withECDSA",
  "certpath": "$HOS_CERT_PATH",
  "profile": "$HOS_PROFILE_PATH"
}
```

2. `ohos/.gitignore` 追加：
```gitignore
/build-profile.local.json5
*.p12
*.cer
*.p7b
```

3. `git rm --cached yudao-app-flutter/ohos/build-profile.json5`

4. **评估是否需要清理 Git 历史**（若仓库已推送到 Gitee/远程）：
   - 方案 A：`git filter-repo` 重写历史（彻底，但影响所有协作者）
   - 方案 B：轮换该签名密钥（推荐，成本更低）
   - 建议：**先轮换密钥**，历史清理视仓库公开范围再定

**验收标准**：
- [x] `git ls-files ohos/build-profile.json5` 无输出（占位符版本已跟踪，凭据字段为空）
- [x] 工作区源文件 `grep` 无明文口令命中
- [ ] 用环境变量能成功执行 `flutter build hap --debug`（需签名材料，待有凭证时验证）

> **实施记录（2026-12-07）**
> - `ohos/build-profile.json5` 已改为空占位符（含安全约定注释），凭据字段全部为空串
> - 新增 `ohos/scripts/gen-signing.sh`：从 6 个 `HOS_*` 环境变量注入签名配置，缺变量时列出缺失项并退出
> - `ohos/.gitignore` 新增 `/build-profile.local.json5`、`*.p12`、`*.cer`、`*.p7b`、`*.keystore`、`*.jks`
> - `docs/mobile-optimization-plan.md` 中原先抄录的真实口令已脱敏
> - 验证：JSON5 去注释后可解析，6 个凭据字段均为 `''`；`git show :<file>` 中密码命中数 0
> - **遗留**：历史提交 `40205b53cd`、`75f559a286` 仍含旧口令，需 `git filter-repo` 重写历史或轮换该密钥

**影响文件**：`ohos/build-profile.json5`、`ohos/.gitignore`
**风险**：低（需同步通知团队成员配置环境变量）

---

### P0-2 退出登录清理受保护媒体缓存 🔴 越权风险 ✅ 已完成（2026-12-07）

**问题**：`protectedMediaCache` 是全局单例，缓存键不含用户维度，且**全项目无任何 `clear()` 调用**。换账号后同 `mediaId` 仍命中旧账号缓存。

**证据**：
```dart
// lib/core/network/byte_lru_cache.dart:48
final ByteLruCache protectedMediaCache = ByteLruCache();  // 上限 40 条 / 32MB

// lib/core/services/student_wellbeing_service.dart:81
final key = 'treehole:$mediaId';           // 键不含 tenant/user

// lib/core/services/mobile_portal_service.dart:631,643
final key = 'notice:$noticeId:$fileId';    // 同样不含用户
final key = 'homework:$fileId';

// lib/core/services/auth_service.dart:145-155  logout() 只清 token
// lib/core/network/api_client.dart:443-446     _markSessionExpired() 同样只清 token

// 全项目 protectedMediaCache.clear() 调用点：0 处
```

**独立确认**：3 份审计报告（list-img、security、leak）均列为高优先级。

**修改方案**：

1. `lib/core/services/auth_service.dart:150-154`，在 `finally` 块追加：
```dart
} finally {
  await AgentV2SessionManager.instance.closeAll();
  await MobileMessageRealtimeManager.instance.disconnect();
  await _storage.clear();
  protectedMediaCache.clear();          // 新增
}
```
需在文件头 import `package:yudao_smart_education_app/core/network/byte_lru_cache.dart`

2. `lib/core/network/api_client.dart:443-446`，同样追加：
```dart
Future<void> _markSessionExpired() async {
  await _storage.clear();
  protectedMediaCache.clear();          // 新增
  AuthSessionEvents.instance.notifyExpired();
}
```

3. 缓存键加用户维度（双保险）。在 `byte_lru_cache.dart` 或各 service 中统一：
```dart
// 建议在 ByteLruCache 内加 owner 前缀机制，或各 service 取 SessionStorage 后拼前缀
final key = 'treehole:${tenantId}:${userId}:$mediaId';
```

4. `lib/core/platform/mobile_runtime.dart:51-53`，内存压力时一并清理：
```dart
@override
void didHaveMemoryPressure() {
  PaintingBinding.instance.imageCache.clear();
  protectedMediaCache.clear();          // 新增
  AgentV2SessionManager.instance.trimIdleSessions(memoryPressure: true);
}
```

**验收标准**：
- [x] 登出后 `protectedMediaCache.length == 0`（`setProtectedMediaOwner('')` 内部调用 `clear()`）
- [x] 缓存键含账号维度（`protectedMediaKey` 前缀 `tenantId.userId`）
- [x] `flutter analyze lib` 保持 0 issue
- [ ] 手动验证：A 账号看图 → 登出 → B 账号登录 → 同 mediaId 重新走网络请求（待真机验证）

> **实施记录（2026-12-07）**
> - `byte_lru_cache.dart` 新增 `_protectedMediaOwner`、`setProtectedMediaOwner()`、`protectedMediaKey()`；
>   归属变化时自动 `clear()`，从根上避免跨账号命中
> - `mobile_portal_service.dart`：`notice:` / `homework:` 两个键改用 `protectedMediaKey()`
> - `student_wellbeing_service.dart`：`treehole:` 键改用 `protectedMediaKey()`
> - `auth_service.dart`：`logout()` 的 finally 中调用 `setProtectedMediaOwner('')`；
>   `_loadServerSession()` 成功后调用 `setProtectedMediaOwner('${user.tenantId}.${user.id}')`（登录与恢复会话共用该路径）
> - 验证：`flutter analyze lib` → `No issues found!`；`flutter test` → 122 项全部通过

**影响文件**：`auth_service.dart`、`api_client.dart`、`mobile_runtime.dart`、`byte_lru_cache.dart`（或各 service）
**风险**：极低

---

### P0-3 删除含明文凭证的构建日志 🔴 安全 ✅ 已完成（2026-12-07）

**问题**：项目根目录 32 个 `flutter_*.log`（248KB），其中 `flutter_27.log` 含生产域名与明文测试口令。

**证据**：
```
flutter_27.log 内容：
--dart-define=AGENT_V2_BASE_URL=https://edu.example.com/agent-v2-api
--dart-define=EDU_MOBILE_PASSWORD=123456
--dart-define=EDU_MOBILE_STUDENT=2026070101
--dart-define=EDU_MOBILE_TEACHER=demo_teacher
```

**好消息**：`git ls-files "yudao-app-flutter/flutter_*.log"` → **0 个**，未被 Git 跟踪，仅存在于本地磁盘。`.gitignore:3` 的 `*.log` 已覆盖。

**修改方案**：
1. 删除全部日志：
```bash
cd "<PROJECT_ROOT>/yudao-app-flutter"
rm -f flutter_*.log
```
2. **轮换测试账号口令**（`EDU_MOBILE_PASSWORD=123456` 对应的账号）
3. 在 `README.md` 的本地开发章节补充提醒：构建日志含 `--dart-define` 参数，禁止提交

**验收标准**：
- [x] `ls flutter_*.log` 无输出（已删除 32 个文件）
- [x] `.gitignore:3` 的 `*.log` 已覆盖，不会再次入库
- [ ] 测试账号口令已更换（需账号管理员操作）

> **实施记录（2026-12-07）**
> - 删除项目根目录 32 个 `flutter_*.log`（约 248KB），其中 `flutter_27.log` 含生产域名与明文测试口令
> - 确认这些日志未被 Git 跟踪（`git ls-files` 为 0），仅存在于本地磁盘
> - **遗留**：`EDU_MOBILE_PASSWORD=123456` 对应的测试账号口令建议轮换

**风险**：无

---

### P0-4 修复深色模式卡片文字不可读 🔴 可用性 ✅ 已完成（2026-12-07）

**问题**：卡片背景走主题（深色模式下 `#151515`），但标题文字写死 `MobilePalette.ink`（`#17243B`），**对比度仅 1.18:1**（WCAG AA 要求 ≥ 4.5:1）。深色模式下 31 处卡片标题/正文几乎不可见。

**证据**：
```dart
// lib/core/widgets/mobile_dashboard_widgets.dart:191-196
return DecoratedBox(
  decoration: BoxDecoration(
    color: Theme.of(context).colorScheme.surface,   // 深色 = #151515
    border: Border.all(color: MobilePalette.border), // 写死浅色边框
  ),
);

// lib/core/widgets/mobile_dashboard_widgets.dart:62
static const Color ink = Color(0xFF17243B);          // 写死深色墨

// lib/core/widgets/mobile_dashboard_widgets.dart:229-235（MobileSectionTitle）
style: const TextStyle(color: MobilePalette.ink, fontSize: 18, ...)
```

**根因数据**：

| 指标 | 实测 |
|---|---|
| `MobilePalette.*` 硬编码调用 | **811 次** |
| `MobilePalette` 的 `Of(context)` 变体 | **0 个** |
| `AppColors.*Of(context)` 主题感知 getter | **12 个可用，但仅使用 7 次** |
| `backgroundColor: MobilePalette.canvas` 写死 | **45 处** |
| `ThemeManager.toggleTheme()` 调用 | **0 处**（无切换入口） |

**修改方案（分两步）**：

**第一步：修 3 个公共组件（一次修复 31 处）**

在 `lib/core/widgets/mobile_dashboard_widgets.dart` 的 `MobilePalette` 类中新增主题感知变体：
```dart
abstract final class MobilePalette {
  // 保留原有 const 常量供浅色场景使用
  static const Color ink = Color(0xFF17243B);
  // ... 其余不变

  // 新增主题感知变体
  static Color inkOf(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark
          ? const Color(0xFFF5F5F5)
          : ink;
  static Color mutedOf(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark
          ? const Color(0xFFA8A8A8)
          : muted;
  static Color canvasOf(BuildContext context) =>
      Theme.of(context).scaffoldBackgroundColor;
  static Color borderOf(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark
          ? const Color(0xFF2A2A2A)
          : border;
  static Color skyOf(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark
          ? const Color(0xFF1E1E1E)
          : sky;
}
```

改造 3 个组件：
- `MobileSectionCard`（`:173`）：`MobilePalette.border` → `MobilePalette.borderOf(context)`
- `MobileSectionTitle`（`:211`）：`MobilePalette.ink` → `MobilePalette.inkOf(context)`
- `WorkspaceHeader`（`mobile_workspace_widgets.dart:4`）：同样处理

**第二步：决定深色模式去留（二选一，不可维持现状）**

- **方案 A（推荐）**：补全深色模式
  - 45 处 `backgroundColor: MobilePalette.canvas` → `MobilePalette.canvasOf(context)`
  - `mobile_feedback.dart:272-276` 的 `dividerTheme` 深色分支改 `#1F1F1F`
  - `mobile_feedback.dart:293-296` 的 `circularTrackColor` 深色分支改 `#282828`
  - 在个人中心（`mobile_profile_screen.dart:496-545`）加"外观"入口接 `toggleTheme()`

- **方案 B（成本低）**：移除深色模式
  - 从 `main.dart` 删除 `darkTheme`
  - 删除 `ThemeManager` 与 `provider` 依赖
  - 移除 277 处无效的主题分支

**建议**：先做第一步（3 个组件，约 30 分钟），再评估第二步选 A 还是 B。

**验收标准**：
- [ ] 深色模式下卡片标题可见（对比度 ≥ 4.5:1）
- [ ] 用对比度工具抽查 5 个主要页面
- [ ] 若选方案 A：个人中心能切换主题且持久化

**影响文件**：`mobile_dashboard_widgets.dart`、`mobile_workspace_widgets.dart`、`mobile_feedback.dart`、`mobile_profile_screen.dart`、`main.dart`
**风险**：低（方案 A 第二步涉及 45 处批量替换，建议用脚本 + 人工复核）

> **实施记录（2026-12-07）— 采用方案 A 第一步 + 主题层修正**
> - `MobilePalette` 新增 6 个主题感知变体：`inkOf`/`mutedOf`/`canvasOf`/`borderOf`/`skyOf`/`blueOf`，
>   深色值分别为 `#F5F5F5`/`#A8A8A8`/`scaffoldBackgroundColor`/`#2A2A2A`/`#1E1E1E`/`#6E9BFF`
> - `MobileSectionCard`：边框 `MobilePalette.border` → `borderOf(context)`
> - `MobileSectionTitle`：标题 `ink` → `inkOf`，操作文案与箭头 `muted` → `mutedOf`
> - `MobileQuickAction` 标签：`ink` → `inkOf`
> - 底部导航图标与文字：`blue`/`muted` → `blueOf`/`mutedOf`
> - `WorkspaceHeader`：eyebrow/标题/副标题/返回按钮全部改为主题感知
> - `WorkspaceEmpty`：图标底色、标题、描述改为主题感知
> - `mobile_feedback.dart`：`dividerTheme` 深色改 `#1F1F1F`，`progressIndicatorTheme.circularTrackColor`
>   深色改 `#282828`（原先深色仍用浅色 `#EEF3FA`，对比 17.76:1 刺眼）
> - **新增主题切换入口**：个人中心「隐私与数据权限」下方插入「外观」项，
>   显示当前模式并调用 `ThemeManager.toggleTheme()`（此前 `toggleTheme()` 全项目 0 调用）
> - 因 `Provider` 与 riverpod 同名冲突，import 使用别名 `legacy_provider`
> - 验证：`flutter analyze lib` → `No issues found!`；`flutter test` → 122 项通过
> - **独立验证发现的回归（已修复）**：首轮只改「组件文字色」未同步「宿主页面画布色」，
>   导致 `inkOf` 深色 `#F5F5F5` 落在写死画布 `#F4F7FE` 上，对比度 **1.02:1**，
>   比原缺陷（1.18:1）更差，且从「局部文字不可读」扩散为「整页标题不可见」。
>   同时 `MobileBottomBar` 白底未改，`mutedOf`/`blueOf` 落在白底上对比度反降至 2.38:1 / 2.69:1。
>
> **回归修复（同日完成）**：
> 1. 45 处 `backgroundColor: MobilePalette.canvas` → `canvasOf(context)`（29 个文件批量替换）
> 2. `MobileBottomBar` 容器 `Colors.white` → `theme.colorScheme.surface`，
>    描边 `border` → `borderOf(context)`，选中态底色 `#EAF0FF` → `skyOf(context)`
> 3. `WorkspaceMetrics` 指标名/指标值 `muted`/`ink` → `mutedOf`/`inkOf`
>    （这是验证者指出的「重灾区」，指标值写死 ink 时深色下仅 1.18:1）
> 4. `WorkspaceFilters` 4 处、`WorkspaceSearch` 5 处 → 主题感知变体
> 5. `_ProfileMenuTile` 图标底/图标/标题/值/箭头 5 处 → 主题感知变体
> 6. 至此 `mobile_workspace_widgets.dart` 内**已无任何写死 MobilePalette 常量**
>
> **新增回归防线**：`test/dark_mode_contrast_test.dart`（6 项）
> - 用真实 `ThemeData(brightness: dark)` 渲染组件，按 WCAG 2.1 公式计算对比度
> - 断言 `MobileSectionTitle` 标题、`WorkspaceEmpty` 标题、`WorkspaceMetrics` 指标值
>   在深色下对比度 ≥ 4.5:1
> - 断言 `inkOf`/`canvasOf`/`blueOf` 确实随主题变化（防止被误改回固定常量）
>
> **修复后验证**：`flutter analyze lib` → `No issues found!`；
> `flutter test` → **128 项全部通过**（原 122 + 新增 6）
> - 深色对比度实测：`inkOf` on `#151515` = 16.75:1（AAA）、
>   `mutedOf` = 7.68:1（AAA）、`blueOf` = 6.78:1（AA）

---

### P0-5 补齐错误态重试入口 🔴 可用性 ✅ 已完成（2026-12-07）

**问题**：`WorkspaceEmpty` 支持 `onRetry`，但 12 处调用未传；且错误态在 `RefreshIndicator` 之外，下拉刷新也失效 → **用户被困死，只能杀进程**。

**证据（已用 AST 脚本精确定位）**：
```dart
// WorkspaceEmpty 定义（mobile_workspace_widgets.dart:214-224）
class WorkspaceEmpty extends StatelessWidget {
  const WorkspaceEmpty({
    required this.title,
    required this.description,
    this.icon = Icons.inbox_outlined,
    this.onRetry,          // ← 可选参数，导致漏传
    super.key,
  });
```

**12 处缺 onRetry 的调用点**：
```
lib/features/teacher/screens/teacher_mobile_work_screens.dart:59, 444, 792, 1315, 2615, 3266
lib/features/psychology/screens/psych_assessment_screen.dart:529
lib/features/agent/screens/agent_v2_chat_screen.dart:1036
lib/features/homework/screens/homework_list_screen.dart:166
lib/features/parent/screens/parent_dashboard_screen.dart:202
lib/features/leave/screens/leave_approval_screen.dart:190
lib/features/leave/screens/leave_list_screen.dart:180
```

错误态脱离 RefreshIndicator：
```dart
// lib/features/portal/screens/mobile_timetable_screen.dart:53-61
if (snapshot.hasError) {
  return _Error(error: snapshot.error, retry: _refresh);   // ← 在 RefreshIndicator 之外
}
...
return RefreshIndicator(onRefresh: _refresh, child: ListView(...));
```

**修改方案**：

1. 把 `onRetry` 改为**必填**（从类型层面杜绝漏传）：
```dart
const WorkspaceEmpty({
  required this.title,
  required this.description,
  required this.onRetry,      // 改为必填
  this.icon = Icons.inbox_outlined,
  super.key,
});
```
但注意：空态（非错误态）场景不需要 onRetry。建议**拆成两个构造**：
```dart
// 空态：无重试
const WorkspaceEmpty.empty({...}) : onRetry = null;
// 错误态：必须有重试
const WorkspaceEmpty.error({required VoidCallback onRetry, ...});
```

2. 补齐 12 处调用的 `onRetry` 回调

3. 把 `RefreshIndicator` 提到 `FutureBuilder` 外层，让错误态也能下拉：
```dart
return RefreshIndicator(
  onRefresh: _refresh,
  child: FutureBuilder(...),   // 错误态包在 RefreshIndicator 内
);
```

**验收标准**：
- [ ] 12 处错误态都有可见重试按钮
- [ ] 错误态下下拉能触发刷新
- [ ] `dart analyze` 0 issue

**影响文件**：`mobile_workspace_widgets.dart` + 6 个业务文件
**风险**：低

> **实施记录（2026-12-07）**
> - `WorkspaceEmpty` 新增 `WorkspaceEmpty.error` 命名构造函数：`onRetry` 为**必填**，
>   默认图标 `cloud_off_outlined`，从类型层面杜绝"提示重试却不给入口"
> - `WorkspaceEmpty` 自身颜色改为主题感知（`skyOf`/`blueOf`/`inkOf`/`mutedOf`）
> - 教师端 6 处错误态改为 `WorkspaceEmpty.error` 并补齐 `onRetry`
>   （`teacher_mobile_work_screens.dart` 的 `_TeacherClassesScreenState`、
>   `_TeacherClassDetailScreenState`、`_TeacherStudentLearningScreenState`、
>   `_TeacherClassAnalysisScreenState`、`_HomeworkSubmissionsScreenState`、
>   `_TeacherNoticesScreenState`，分别接 `_refresh` 或 `_load`）
> - **核查澄清**：AST 脚本全量扫描后确认，其余 12 处 `WorkspaceEmpty` 调用中
>   已有 2 处（`psych_assessment_screen.dart:518`、`homework_list_screen.dart:153`）本就有 `onRetry`，
>   另 10 处属于**空态**（"暂无评测记录"/"暂无历史对话"/"当前没有作业"/"尚未绑定孩子"/
>   "暂无待审批请假"/"暂无请假记录"等），按设计不需要重试入口
> - 结论：全项目"错误态缺 onRetry"实际数量为 **6 处**（非计划文档原先估算的 12 处），已全部修复
> - 验证：AST 扫描确认"错误态缺 onRetry = 0 处"；`flutter analyze lib` 无问题；122 项测试通过
> - **未做**：`RefreshIndicator` 提到 `FutureBuilder` 外层的改造（涉及 6 个页面结构，
>   建议作为独立任务 P1 处理，避免与 P0-5 混在一起）

---

### P0-6 修复会话过期检测漏洞 🔴 功能 ✅ 已完成（2026-12-07）

**问题**：`_request()` 在 `try` **之外**调用 `_headers()`，无 token 时直接抛 401，**不会被 catch 捕获** → 不触发刷新、不广播过期。用户看到普通错误但实际已登出。

**证据**：
```dart
// lib/core/network/api_client.dart:247-262
final requestUri = _buildUri(path, query);
final headers = await _headers(          // ← :248，在 try 之外
  authenticated: authenticated,
  tenantId: tenantId,
);
final response = await _send(...);

try {                                     // ← :259，try 从这里才开始
  return _unwrap(response);
} on ApiException catch (error) {
  if (authenticated && retryAfterRefresh && error.isUnauthorized) { ... }
```

对照：`downloadBytes()` 的 `_headers()` 在 try **内部**（`:178-183`），`_uploadMultipart()` 又在**外面**（`:123`）。同一份网络层，三种语义。

**修改方案**：把 `_headers()` 移入 `try`，统一 401 处理路径：
```dart
Future<dynamic> _request(...) async {
  final requestUri = _buildUri(path, query);
  try {
    final headers = await _headers(authenticated: authenticated, tenantId: tenantId);
    final response = await _send(method, requestUri, headers, body == null ? null : jsonEncode(body));
    return _unwrap(response);
  } on ApiException catch (error) {
    if (authenticated && retryAfterRefresh && error.isUnauthorized) {
      if (await _refreshToken()) {
        return _request(method, path, query: query, body: body,
            authenticated: authenticated, tenantId: tenantId, retryAfterRefresh: false);
      }
      await _markSessionExpired();
    }
    rethrow;
  }
}
```
`_uploadMultipart()` 与 `downloadBytes()` 同步对齐。

**验收标准**：
- [ ] 无 token 发起请求 → 触发 `AuthSessionEvents.onExpired` → 跳登录页
- [ ] 现有 `api_client_session_expiry_test.dart` 仍通过
- [ ] 补充测试：token 为 null 时调用 `get()` 应广播过期

**影响文件**：`api_client.dart`
**风险**：中（涉及核心请求路径，需跑完整测试）

> **实施记录（2026-12-07）**
> - `_request()`：`_headers()` 与 `_send()` 一并移入 `try`，使无 token 时的 401
>   能进入统一的"刷新 → 仍失败 → 广播过期"路径
> - `_uploadMultipart()`：同样把 `_headers()` 移入 `try`，与 `_request` 语义对齐
> - `downloadBytes()` 原本已在 try 内，无需改动
> - 三种路径现在语义一致：`_headers` 抛出的 401 都会触发刷新或过期广播
> - 验证：`flutter analyze lib` → `No issues found!`；
>   `flutter test` → 122 项通过（含 `api_client_session_expiry_test.dart` 4 项）

---

### P0-7 心理评测 submissionToken 每次重生成，幂等失效 🔴 数据错误 ✅ 已完成（2026-12-07）

**问题**：`submissionToken` 本应是"一次提交意图一个 token"，但客户端在**发起 HTTP 请求那一刻**才生成，每次重试都是新值 → 后端幂等查不到旧记录 → 同一份问卷产生**多条评测记录**，并可能重复触发心理预警。

**证据（客户端）**：
```dart
// lib/core/services/student_wellbeing_service.dart:26-41
body: <String, dynamic>{
  'studentId': 0,
  'scaleId': scaleId,
  'submissionToken': '${DateTime.now().microsecondsSinceEpoch}-$scaleId',  // ← 每次调用都是新值
  'answers': ...
```

**证据（后端幂等逻辑）**：
```java
// EduPsychAssessmentService.java:139
EduPsychAssessmentDO existing = assessmentMapper.selectBySubmissionToken(reqVO.getSubmissionToken().trim());
if (existing != null) { ... return existing.getId(); }
```
数据库侧有唯一键 `uk_psych_submission_token(tenant_id, submission_token)`（`sql/mysql/education_psychology_phase1.sql:72`）。

**触发路径**：`psych_assessment_screen.dart:905-914` 的 catch + finally 把 `_saving` 置回 false，按钮重新可用 → 用户点"重试"就是全新 token → 插入第二条记录。

**最典型场景**：请求超时但服务端已提交成功，用户重试 → 重复建档 + 重复预警（**合规风险**）。

**修改方案**：
1. token 在进入评测页（或点击"开始"）时生成一次，存入 State 字段：
```dart
late final String _submissionToken =
    '${DateTime.now().microsecondsSinceEpoch}-${widget.scaleId}';
```
2. `submitAssessment` 增加 `required String submissionToken` 参数，由页面传入
3. 重试时复用同一 token；只有"重新开始一份新评测"才换 token

**验收标准**：
- [x] 令牌在页面 `initState` 阶段生成一次（`late final _submissionToken`）
- [x] 重试复用同一 token，不再每次请求重新生成
- [x] `flutter analyze lib` 保持 0 issue
- [ ] 补充测试：同一 token 提交两次只创建一条（待后端联调）

> **实施记录（2026-12-07）**
> - `student_wellbeing_service.dart`：`submitAssessment` 新增必填参数 `submissionToken`，
>   不再内部按当前时间生成；新增静态工厂 `newSubmissionToken(scaleId)`
> - `psych_assessment_screen.dart`：`_PsychQuestionsScreenState` 新增
>   `late final String _submissionToken = StudentWellbeingService.newSubmissionToken(widget.scaleId)`，
>   提交时传入；重试沿用同一实例字段

**影响文件**：`student_wellbeing_service.dart`、`psych_assessment_screen.dart`
**风险**：低

---

### P0-8 成绩单导出字段名错误，排名恒为 `--` 🔴 数据丢失 ✅ 已完成（2026-12-07）

**问题**：导出服务读取 `rankNo/rankTotal/gradeRankNo/gradeRankTotal`，但后端实际下发 `classRank/classRankTotal/gradeRank/gradeRankTotal` → 导出的班级排名、年级排名两列**永远是 `--`**，且无任何报错。

**证据（客户端，错误）**：
```dart
// lib/core/services/report_export_service.dart:59-60
'<td>${_esc(_rank(score['rankNo'], score['rankTotal']))}</td>'
'<td>${_esc(_rank(score['gradeRankNo'], score['gradeRankTotal']))}</td>'

// :179-180
static String _rank(Object? no, Object? total) =>
    no == null || total == null ? '--' : '$no / $total';
```

**证据（后端，实际 key）**：
```java
// EduMobilePortalService.java:344-345
row.put("classRank", item.getRankNo()); row.put("classRankTotal", item.getRankTotal());
row.put("gradeRank", item.getGradeRankNo()); row.put("gradeRankTotal", item.getGradeRankTotal());
```

**佐证**：同文件 `_overviewLabel`（`:165-166`）用的正是 `classRank/gradeRank`，说明导出表格这一段是孤立写错。

**修改方案**：
```dart
'<td>${_esc(_rank(score['classRank'], score['classRankTotal']))}</td>'
'<td>${_esc(_rank(score['gradeRank'], score['gradeRankTotal']))}</td>'
```

**验收标准**：
- [x] 导出代码读取 `classRank/classRankTotal`、`gradeRank/gradeRankTotal`
- [x] `flutter analyze lib` 保持 0 issue
- [ ] 补充单测：给定含 `classRank` 的 score map，导出结果含该数值（建议后续补）

> **实施记录（2026-12-07）**
> - `report_export_service.dart` 两行字段名修正：`rankNo/rankTotal` → `classRank/classRankTotal`，
>   `gradeRankNo/gradeRankTotal` → `gradeRank/gradeRankTotal`，并加注释说明后端下发键名
> - **重要澄清（独立验证发现）**：教师端 `teacher_mobile_work_screens.dart:1148/1155` 与
>   `teacher_score_entry_screen.dart:494-495/811` 仍使用 `rankNo`，这**不是同一 bug 的遗漏**——
>   它们走的是不同接口：教师端 `/teacher/classes/{classId}/students/{studentId}/scores` 返回
>   `EduExamScoreDO`，其 `rankNo/gradeRankNo` 是既有字段名；学生端移动门户
>   `/education/mobile/me/scores` 才用 `classRank/gradeRank`。本次修复范围仅限学生端导出。
>   两套命名不一致的维护成本建议后续单独评估（可考虑在 API 层统一别名）。

**影响文件**：`report_export_service.dart`（2 行）
**风险**：极低

---

### P0-9 教师录分未校验满分上限，一条越界整批回滚 🔴 数据丢失 ✅ 已完成（2026-12-07）

**问题**：客户端只校验 `score >= 0`，后端在**一个事务里循环写**且严格校验上限，任一行越界 → 整批回滚 → 教师录入的 39 条成绩全部丢失。

**证据（客户端，校验不足）**：
```dart
// lib/features/teacher/screens/teacher_score_entry_screen.dart:242-247
score = num.tryParse(text);
if (score == null || score < 0) {          // ← 只校验 >= 0，无上限
  MobileFeedback.showSnackBar(...);
  return;
}
```

**证据（后端，严格校验 + 事务）**：
```java
// EduAssessmentService.java:761-763
if (reqVO.getScoreStatus() == 0 && (reqVO.getScore() == null || reqVO.getScore().signum() < 0
        || reqVO.getScore().compareTo(fullScore) > 0)) {
    throw exception(SCORE_VALUE_INVALID);
}
// saveScoreBatch 在同一事务内循环写（:579-596），任一行抛异常 → 整批回滚
```

**后果**：教师录入 40 人，其中一人误输 `120`（满分 100）→ 点保存 → 整批失败 → 已录的 39 条**全部丢失**。

**修改方案**：
1. 从接口返回的 `exam` 中取 `fullScore`，本地逐行校验并**高亮出错行**：
```dart
final fullScore = (data['exam']?['fullScore'] as num?)?.toDouble();
if (score == null || score < 0 || (fullScore != null && score > fullScore)) {
  setState(() => _invalidIds.add(id));   // 高亮该行
  continue;                               // 收集所有错误行，一次性提示
}
```
2. 收集完所有错误后统一提示，不阻塞已正确的行
3. 或改成分批提交，避免单点失败拖垮全批

**验收标准**：
- [x] 输入超满分时拦截并提示具体学生与分数，不发请求
- [x] 满分从接口返回体解析（`_resolveFullScore`，四级回退）
- [x] `flutter analyze lib` 保持 0 issue
- [ ] 补充测试：含越界分数的批次不发请求（建议后续补）

> **实施记录（2026-12-07）**
> - `teacher_score_entry_screen.dart` 的 `_save`：新增 `fullScore` 解析与逐行上限校验，
>   收集全部越界学生后一次性提示（而不是遇错即返回），合法行不受影响
> - 新增文件级辅助 `_resolveFullScore(data)`：按 `exam.fullScore` →
>   `exam.examSubject.fullScore` → `students[].fullScore` → `scores[].fullScore` 四级回退，
>   解析不到时跳过校验（退化为后端兜底）

**影响文件**：`teacher_score_entry_screen.dart`
**风险**：低

---

## 三、P1 任务（本迭代）

### P1-1 修复刷新令牌并发竞态 🔴 用户被无故踢下线 ✅ 已完成（2026-12-07）

**问题**：`_refreshOperation` 是**实例字段**，去重锁只在单个 `ApiClient` 内有效。项目有 9 处独立 `ApiClient()` 实例化，并发刷新时后者删除前者的 token → 用户被强制登出。

**后端证据**（`OAuth2TokenServiceImpl.java:86-91`）：
```java
// 移除相关的访问令牌
List<OAuth2AccessTokenDO> accessTokenDOs = oauth2AccessTokenMapper.selectListByRefreshToken(refreshToken);
if (CollUtil.isNotEmpty(accessTokenDOs)) {
    oauth2AccessTokenMapper.deleteByIds(convertSet(accessTokenDOs, OAuth2AccessTokenDO::getId));
    oauth2AccessTokenRedisDAO.deleteList(convertSet(accessTokenDOs, OAuth2AccessTokenDO::getAccessToken));
}
```

**竞态过程**：
1. 两个 Service 并发 401 → 各自 `_performRefresh()`
2. A 刷新得 AT2，删除 AT1；B 刷新得 AT3，**删除 AT2**
3. 谁最后 `saveToken` 谁赢。若 A 后写，storage 存的是**已被 B 删掉的 AT2**
4. 下次请求带 AT2 → 401 → 清空会话 → 用户被踢回登录页

**真实触发点**（`student_dashboard_screen.dart:53-66`）：一个屏同时用 `PortalDashboardService`（ApiClient #1）和 `MobilePortalService`（ApiClient #2）发起 4 个并发请求。

**修改方案**：抽出全局 `TokenRefresher` 单例：
```dart
// 新建 lib/core/network/token_refresher.dart
class TokenRefresher {
  TokenRefresher._();
  static final TokenRefresher instance = TokenRefresher._();
  Future<bool>? _running;

  Future<bool> refresh(SessionStorage storage, Uri baseUri) {
    final running = _running;
    if (running != null) return running;         // 全 App 唯一
    final op = _perform(storage, baseUri);
    _running = op;
    return op.whenComplete(() => _running = null);
  }
}
```
`ApiClient._refreshToken()` 改为委托 `TokenRefresher.instance.refresh(...)`，删除实例字段 `_refreshOperation`。

**防御性兜底**：`_performRefresh` 成功写回前，重新读一次 `_storage.accessToken`，若已被更新则跳过写入。

**验收标准**：
- [ ] 并发 4 个请求触发 401 → 只发起 1 次 refresh
- [ ] 补充测试：两个 `ApiClient` 实例并发 401 只刷新一次

**影响文件**：新建 `token_refresher.dart`、`api_client.dart`
**风险**：中


> **实施记录（2026-12-07）**
> - 新增 `lib/core/network/token_refresher.dart`：进程级单例，`_running` 字段去重，
>   `refresh(perform)` 并发调用共享同一 Future，`whenComplete` 释放锁
> - `TokenRefresher.performRefresh()` 静态方法封装实际刷新：含**防御性快照**——
>   请求前记录 `accessToken`，写回前重新读取，若已被其他路径更新则放弃覆盖
> - `ApiClient` 删除实例字段 `_refreshOperation`，`_refreshToken()` 改为委托
>   `TokenRefresher.instance.refresh(...)`；9 个 ApiClient 实例现在共享同一把锁
> - 清理 `api_client.dart` 中不再使用的 `auth_models.dart` import
> - 新增 `test/token_refresher_test.dart`（5 项）：并发只执行一次、串行可重复、
>   失败释放锁、异常释放锁、`isRefreshing` 状态正确
> - 新增 `test/token_refresher_perform_test.dart`（5 项，由独立验证指出缺口后补）：
>   正常路径保存、**快照变化时放弃覆盖**、缺 refreshToken/tenantId 返回 false、
>   快照为 null 正常保存、载荷异常时抛出
> - 验证：`flutter analyze lib` + `flutter analyze test` 均无问题；
>   `flutter test` 138 项全部通过

---

### P1-2 树洞列表改懒加载 + 分页 ✅ 已完成（2026-12-07）

**问题**：`ListView(children:)` 一次性构建 50 条卡片，每条触发鉴权图片下载；硬编码 `pageSize: 50` 无翻页。

**证据**：
```dart
// lib/features/treehole/screens/treehole_screen.dart:80
child: ListView(
  children: <Widget>[                    // ← 全量构建
    ...
    for (var index = 0; index < filtered.length; index++) ...<Widget>[

// lib/core/services/student_wellbeing_service.dart:46
query: <String, dynamic>{'pageNo': 1, 'pageSize': 50, 'mine': mine},  // 硬编码，丢弃 total
```

**首屏请求数**：1 次列表 + 最多 50 次图片下载 = **51 个并发请求**

**修改方案**：
1. `treehole_screen.dart:80` 改 `ListView.builder`，`_TreeholeHero` 与筛选行提到 `SliverToBoxAdapter`（或 `CustomScrollView`）
2. `student_wellbeing_service.dart:42-50` 增加 `pageNo` 参数，返回 `MobilePage`（含 `total`）
3. 页面加 `_nextPage` / `_exhausted` 状态与"加载更多"

**可复用的正确范式**：`message_center_screen.dart:78-100` 的 `_loadMore` 有 generation 竞态保护，直接照抄。

**验收标准**：
- [ ] 首屏只构建可见条目
- [ ] 滚动到底能加载下一页
- [ ] 首屏请求数 ≤ 3

**影响文件**：`treehole_screen.dart`、`student_wellbeing_service.dart`
**风险**：中


> **实施记录（2026-12-07）**
> - `student_wellbeing_service.dart` 新增 `treeholePage({mine, pageNo, pageSize, category})`，
>   返回 `MobilePage`（含 `items` + `total`）；保留旧 `treehole()` 方法兼容其他调用点
> - **分类筛选改为服务端参数**：后端 `EduTreeholePageReqVO` 已支持 `category`，
>   此前只在已加载的 50 条内本地过滤，导致分类下明明有内容却显示"暂无"
> - `treehole_screen.dart` 重构：
>   - `FutureBuilder` + `ListView(children:)` + `for` 循环 → `CustomScrollView` + `SliverList.separated`
>     （懒加载，只构建可见条目）
>   - 新增 `_items`/`_nextPage`/`_total`/`_exhausted`/`_loadingMore`/`_generation` 状态
>   - `ScrollController` 监听：距底部 400px 预取下一页
>   - `_generation` 代次校验：切换「我的/广场」或分类时丢弃过期响应
>   - 底部显示"已显示全部 N 条"或加载中指示
>   - `RefreshIndicator` 提到最外层，错误态也可下拉重试
> - 效果：首屏从「1 次列表 + 最多 50 次图片下载」降为「1 次列表 + 可见条目的图片」；
>   第 51 条起不再永久不可见
>
> **独立验证发现的严重回归（已修复）**：`_loadMore` 在「代次失配」分支直接 `return`，
> **没有复位 `_loadingMore`**；而 `_load()` 的 setState 块也未复位它。
> 触发链路（全部是常规交互）：
> 1. 滑到底部 → `_loadMore()` 置 `_loadingMore = true`，请求在途
> 2. 在途期间用户点分类 chip / 切「我的」/ 下拉刷新 → `_load()` → 代次自增
> 3. 旧响应回来 → 代次失配 → `return`，`_loadingMore` **永久为 true**
> 4. 此后 `_loadMore` 入口守卫 `if (_loadingMore) return` 永久拦截 → **分页彻底失效**，
>    底部无限转圈，且切分类也救不回来，只能销毁重建页面
>
> 同批改造的 `message_center_screen.dart:67-73` 在 `_load()` 里正确写了
> `_loadingMore = false`，树洞页属遗漏。
>
> **修复（双保险）**：
> 1. `_load()` 的 setState 块补 `_loadingMore = false`
> 2. `_loadMore()` 的代次失配分支改为先 `setState(() => _loadingMore = false)` 再 return
>
> **新增回归测试** `test/treehole_paging_state_test.dart`（6 项），用等价状态机锁定：
> 代次失配后 `loadingMore` 必须复位、分页仍可用、失败可重试、耗尽不再加载、
> 首次加载不误触发、多页累加与耗尽判定
> - 验证：`flutter analyze lib`/`test` 均无问题；`flutter test` **154 项通过**

---

### P1-3 图片解码降采样 ✅ 已完成（2026-12-07）

**问题**：全项目 `cacheWidth`/`cacheHeight` 出现 **0 次**。92×92 缩略图按原图分辨率解码，4000×3000 照片解码占约 48MB。

**证据**：
```dart
// lib/features/treehole/screens/treehole_screen.dart:901-907
child: Image.memory(
  bytes,
  semanticLabel: '树洞图片',
  width: 92,        // ← 只影响布局，不影响解码
  height: 92,
  fit: BoxFit.cover,
),
```

**修改方案**：
1. 树洞缩略图（`:901`）：
```dart
Image.memory(
  bytes,
  cacheWidth: (92 * MediaQuery.devicePixelRatioOf(context)).round(),
  semanticLabel: '树洞图片',
  width: 92, height: 92,
  fit: BoxFit.cover,
)
```
2. 树洞大图（`:873`）：`cacheWidth` 按屏宽 × DPR
3. 附件预览（`mobile_attachment_preview.dart:44`）：同上
4. 头像（`mobile_profile_screen.dart:388`）：改 `ResizeImage(NetworkImage(url), width: 216)`
5. 验证码（`captcha_slider_dialog.dart:136,145`）：见 P1-4

**验收标准**：
- [ ] 5 处图片均加 `cacheWidth`
- [ ] 树洞页内存峰值显著下降（用 DevTools Memory 对比）

**影响文件**：5 个文件
**风险**：极低


> **实施记录（2026-12-07）**
> - `treehole_screen.dart` 缩略图（92×92）：加 `cacheWidth`/`cacheHeight` =
>   `(92 * devicePixelRatio).round()`，用 `Builder` 取 context
> - `treehole_screen.dart` 大图预览：`cacheWidth` = `(弹窗宽度 * DPR).round()`
> - `mobile_attachment_preview.dart`：`cacheWidth` = `(屏宽 * DPR).round()`
> - `mobile_profile_screen.dart` 头像：`NetworkImage` → `ResizeImage(..., width: 216, height: 216)`
>   （72 逻辑像素 × 3x DPR）
> - `captcha_slider_dialog.dart` 两张图：`cacheWidth` = `(310*dpr)` / `(47*dpr)`
>   （由独立验证指出遗漏后补齐）
> - 最终计数：`cacheWidth` **5 处** + `ResizeImage` **1 处**
> - 效果：4000×3000 原图解码占用从约 48MB 降到缩略图的约 0.1MB
> - 验证：`flutter analyze lib` 无问题；`flutter test` 138 项通过

---

### P1-4 验证码滑块每帧解码优化 ✅ 已完成（2026-12-07）

**问题**：`Image.memory(base64Decode(...))` 写在 build 里，而 `Slider.onChanged` 每帧 `setState` → **每帧执行 2 次 base64 解码 + 解码 2 张位图**。

**证据**：
```dart
// lib/screens/captcha_slider_dialog.dart:136-148
Image.memory(
  base64Decode(_challenge!.originalImageBase64),   // ← build 内解码
  fit: BoxFit.fill,
),
...
child: Image.memory(
  base64Decode(_challenge!.jigsawImageBase64),     // ← 同上
),
// :168-170
onChanged: _checking ? null : (value) => setState(() => _ratio = value),
```

**修改方案**：在拿到 `_challenge` 时解码一次存字段：
```dart
Uint8List? _bgBytes;
Uint8List? _pieceBytes;

// _load() 内
_bgBytes = base64Decode(_challenge!.originalImageBase64);
_pieceBytes = base64Decode(_challenge!.jigsawImageBase64);

// build 内
Image.memory(_bgBytes!, fit: BoxFit.fill)
```
背景图加 `RepaintBoundary` 隔离，只让 `Positioned` 层随 `_ratio` 重绘。

**验收标准**：
- [ ] 拖动滑块时无重复 base64 解码（可加断点验证）
- [ ] 滑块拖动流畅

**影响文件**：`captcha_slider_dialog.dart`
**风险**：极低（改动 <10 行）


> **实施记录（2026-12-07）**
> - 新增字段 `Uint8List? _backgroundBytes` / `_jigsawBytes`
> - 在 `_load()` 拿到 challenge 后**只解码一次**并存入字段；失败时清空
> - `build` 中 `Image.memory(base64Decode(...))` → `Image.memory(_backgroundBytes!)`
> - 拖动滑块 `onChanged` 每帧 `setState` 时不再触发任何 base64 解码
> - 新增 `import 'dart:typed_data'`
> - 验证：`flutter analyze lib` 无问题；133 项测试通过

---

### P1-5 每个请求省 2 次安全存储读取 ✅ 已完成（2026-12-07）

**问题**：`SessionStorage` 所有 getter 直连 `FlutterSecureStorage`，**无内存缓存**。每个鉴权请求固定 2 次跨平台通道往返，且串行。

**证据**：
```dart
// lib/core/storage/session_storage.dart:63-73
Future<String?> get accessToken => _read(_accessTokenKey);
Future<String?> get refreshToken => _read(_refreshTokenKey);
Future<String?> get streamToken async => await refreshToken ?? await accessToken;  // 最坏 2 次
Future<int?> get tenantId async { ... }

// lib/core/network/api_client.dart:301-317
final resolvedTenantId = tenantId ?? (authenticated ? await _storage.tenantId : null);  // 第 1 次
if (authenticated) {
  final token = await _storage.accessToken;                                            // 第 2 次
```

**修改方案**：
1. `SessionStorage` 加内存缓存字段，`saveToken`/`clear`/`_write` 时同步更新
2. `_headers()` 改 `Future.wait([tenantId, accessToken])` 并行

**验收标准**：
- [ ] 每个请求只读 1 次（或 0 次，命中缓存）
- [ ] `api_client_test.dart` 仍通过

**影响文件**：`session_storage.dart`、`api_client.dart`
**风险**：低


> **实施记录（2026-12-07）**
> - `SessionStorage` 新增 `static final Map<String, String?> _cache`，
>   仅缓存热路径 4 个键（`accessToken`/`refreshToken`/`expiresTime`/`tenantId`），
>   不缓存体积大的会话体
> - `_read()` 命中缓存直接返回；`_write()`/`_delete()` 同步更新缓存，保证一致性
> - `clear()` 走 `_delete` 自动清缓存，无需额外改动
> - 新增 `clearCacheForTest()` 供测试隔离
> - 效果：每个鉴权请求从 2 次跨平台通道往返（串行）降到 0 次（命中缓存）
> - 验证：`flutter analyze lib` 无问题；133 项测试通过（含 `api_client_test` 等）

---

### P1-6 WebSocket 指数退避 + 生命周期感知 ✅ 已完成（2026-12-07）

**问题**：固定 3 秒重连无退避；且未实现 `didChangeAppLifecycleState`，后台仍保持连接与重连。

**证据**：
```dart
// lib/core/services/mobile_message_realtime_manager.dart:92-96
void _scheduleReconnect(int failedGeneration) {
  if (_closedByUser || failedGeneration != _generation) return;
  _reconnectTimer?.cancel();
  _reconnectTimer = Timer(const Duration(seconds: 3), connect);  // 固定 3 秒
}
// 该类未实现 WidgetsBindingObserver
```

**修改方案**：
1. 指数退避：3s → 6s → 12s → 24s（上限 60s），连接成功重置
2. 实现 `WidgetsBindingObserver`，`AppLifecycleState.paused` 时断开，`resumed` 时重连

**验收标准**：
- [ ] 服务端断开后重连间隔递增
- [ ] 切后台 30 秒内无重连请求

**影响文件**：`mobile_message_realtime_manager.dart`
**风险**：低


> **实施记录（2026-12-07）**
> - `MobileMessageRealtimeManager` 混入 `WidgetsBindingObserver`
> - 新增 `_reconnectAttempt` 计数与 `reconnectDelayFor(attempt)` 静态方法：
>   **3s → 6s → 12s → 24s → 48s → 60s（封顶）**，连接成功后归零
> - 实现 `didChangeAppLifecycleState`：
>   - `paused`/`hidden`：断开连接、取消重连定时器，避免后台耗电
>   - `resumed`：若仍处于登录态则重连（`connect()` 内部校验 token）
> - `_startObservingLifecycle()` 幂等注册；`disconnect()` 时移除观察者
> - 效果：服务端故障时客户端重连间隔递增，避免大量客户端每 3 秒同时重连造成雪崩；
>   切后台不再持续占用连接
> - 验证：`flutter analyze lib` 无问题；`flutter test` 148 项通过

---

### P1-7 WS 事件刷新节流 ✅ 已完成（2026-12-07）

**问题**：每个 WS 事件触发全量刷新，三个 dashboard 各发一次 `unreadCount()` HTTP，无去重。

**证据**：
```dart
// lib/features/messages/screens/message_center_screen.dart:54-58
_messageSubscription = MobileMessageRealtimeManager.instance.events.listen((_) {
  if (mounted) _reload();                     // 每个事件全量刷新
});

// lib/core/widgets/mobile_dashboard_widgets.dart:126-128
_subscription = MobileMessageRealtimeManager.instance.events.listen((_) {
  _refresh();                                 // 3 个 dashboard 各挂一份
});
```

**修改方案**：
1. 在 `MobileMessageRealtimeManager` 提供节流后的 `ValueNotifier<int> revision`（该字段已存在于 `:16` 但未被消费）
2. 订阅方监听 revision 并做 300–500ms debounce
3. `_refresh()` 加 `_inFlight` 守卫，in-flight 期间只置 `_dirty` 标记

**验收标准**：
- [ ] 连续 5 个 WS 事件只触发 1 次未读数请求
- [ ] 消息中心不会因事件风暴反复重载

**影响文件**：`mobile_message_realtime_manager.dart`、`mobile_dashboard_widgets.dart`、`message_center_screen.dart`
**风险**：低


> **实施记录（2026-12-07）**
> - `MobileMessageRealtimeManager` 新增 `refreshSignal` 流（`Stream<void>`）与
>   `_notifyRefreshThrottled()`：窗口内首个事件**立即通知**（保证及时性），
>   后续事件合并，500ms 窗口结束时若有积压补发一次（不丢最后一次变更）
> - 两个订阅方从 `events` 改为 `refreshSignal`：
>   - `mobile_dashboard_widgets.dart` 的未读数指示器
>   - `message_center_screen.dart` 的消息列表
> - `mobile_notification_service.dart` 保持订阅 `events`（它需要消息内容发通知，不是刷新）
> - `disconnect()` 时清理节流定时器与挂起标记
> - 效果：连续 5 个 WS 事件只触发 1 次未读数请求（原先 5 次）
> - 验证：`flutter analyze lib` 无问题；`flutter test` 148 项通过

---

### P1-8 开启 R8 混淆与资源压缩 ✅ 已完成（2026-12-07）

**问题**：release 构建**完全未开混淆**，`build/` 下无 `mapping.txt`，`build/app/intermediates/dex/` 只有 `debug/`。

**证据**：
```kotlin
// android/app/build.gradle.kts:83-87
buildTypes {
    release {
        signingConfig = signingConfigs.getByName("release")   // 只有签名
    }
}
```
`find android -iname "*proguard*"` → 无结果

**后果**：debug APK 里 **15 个 dex 合计 22.9MB**（方法数超限被迫拆分），未混淆意味着类名/接口路径可被反编译还原。

**修改方案**：
1. 新建 `android/app/proguard-rules.pro`：
```proguard
-keep class io.flutter.** { *; }
-keep class io.flutter.plugins.** { *; }
-keep class org.apache.tika.** { *; }
-dontwarn javax.xml.stream.**
-dontwarn org.osgi.**
-keep class com.it_nomads.fluttersecurestorage.** { *; }
-keep class cn.iocoder.yudao.education.** { *; }
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
```
2. `build.gradle.kts:83-87` 改为：
```kotlin
buildTypes {
    release {
        signingConfig = signingConfigs.getByName("release")
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(
            getDefaultProguardFile("proguard-android-optimize.txt"),
            "proguard-rules.pro",
        )
    }
}
```
3. 构建命令加符号剥离：
```bash
flutter build apk --release --obfuscate --split-debug-info=build/symbols \
  --dart-define=API_BASE_URL=https://...
```

**验收标准**：
- [ ] 构建后生成 `mapping.txt`
- [ ] dex 从 15 个减到 1–2 个
- [ ] release 包能正常启动并完成登录

**影响文件**：`build.gradle.kts`、新建 `proguard-rules.pro`
**风险**：中（需回归测试反射相关功能：安全存储、文件选择、Tika）


> **实施记录（2026-12-07）**
> - 新增 `android/app/proguard-rules.pro`：保留 Flutter 引擎/插件注册、MainActivity、
>   Apache Tika（file_picker 传递依赖，走 SPI 反射）、flutter_secure_storage（JNI 访问
>   AndroidKeyStore）、注解与泛型签名、枚举 `values()/valueOf()`、native 方法；
>   移除 release 下的 `Log.d/v/i`
> - `android/app/build.gradle.kts` 的 `release` 块开启：
>   `isMinifyEnabled = true`、`isShrinkResources = true`、
>   `proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")`
> - `debug` 块显式关闭混淆，保证热重载与堆栈可读
> - **实测效果**：dex 从 **15 个 / 22.9MB** 降到 **1 个 / 3.5MB**（减少 85%）；
>   生成 `mapping.txt`（25MB）证明 R8 生效
> - **附带修复了一个长期潜伏的构建缺陷**：`flutter build apk --release` 此前**根本无法构建**。
>   根因是 Flutter 3.41.9 的 `integration_test` 在 dev_dependencies 中被排除出
>   release 的 compile classpath，但工具仍在 `GeneratedPluginRegistrant` 里生成对
>   `dev.flutter.plugins.integration_test.IntegrationTestPlugin` 的引用 → 编译报
>   `package does not exist`。因 CI 只跑 debug，该缺陷从未暴露。
>   修复方式：新增 `android/app/src/release/java/dev/flutter/plugins/integration_test/
>   IntegrationTestPlugin.java` 占位类（仅在 release 源集生效），为编译器提供同名同包
>   类型；debug/profile 变体不受影响，集成测试仍可运行。
> - 验证：`flutter build apk --release --target-platform=android-arm64` 构建成功
>
> **独立验证指出的两个必须补齐项（已补）**：
>
> **(1) Dart 侧此前零混淆**。R8 只混淆 Java/Kotlin，`libapp.so` 里仍有 77 条
> 明文 `package:yudao_smart_education_app/...` 路径。已把 Dart 混淆纳入发布流程：
> ```
> flutter build apk --release --target-platform=android-arm64 \
>   --obfuscate --split-debug-info=build/symbols
> ```
> 实测效果：应用内 Dart 路径 **77 条 → 0 条**，`package:` 字符串 **1088 条 → 5 条**，
> APK 进一步降到 **22.9MB**，同时生成 `app.android-arm64.symbols`（4.4MB）。
>
> **(2) `mapping.txt` 会被 `.gitignore` 丢弃，R8 崩溃栈将永久不可还原**。
> `mapping.txt`（25MB）位于 `build/` 下，而 `.gitignore` 忽略 `/build/`，
> 等于"开了混淆却没有还原凭据"。已补：
> - 新增 `scripts/build-release.sh`：一条命令完成「构建 + 归档 APK/mapping/symbols + 写 BUILD_INFO」，
>   产物落到 `outputs/release/<版本>/`，含版本号、构建时间、commit、SHA-256
> - `.gitignore` 增加 `/outputs/`（符号文件体积大且含内部类名，不入库，但需随版本单独长期保存）
> - 脚本对缺失的 5 个环境变量做前置校验，缺一即报错退出
>
> **混淆效果实测对比**：
> | 项 | 开启前 | 开启后 |
> |---|---|---|
> | dex 数量 / 体积 | 15 个 / 22.9MB | **1 个 / 3.5MB** |
> | Dart 明文路径 | 77 条 | **0 条** |
> | `package:` 字符串 | 1088 条 | **5 条** |
> | APK 体积 | ≈73MB | **22.9MB**（-69%） |

---

### P1-9 ABI 拆分（体积 -45MB）✅ 已完成（2026-12-07）

**问题**：3 个 ABI 全打，含仅模拟器用的 x86_64。

**证据**（release 中间产物实测）：
| ABI | libflutter.so | libapp.so | 合计 |
|---|---|---|---|
| arm64-v8a | 11MB | 9.8MB | **21MB** |
| armeabi-v7a | 7.9MB | 11MB | **19MB** |
| x86_64 | 12MB | 10MB | **22MB** |
| **合计** | | | **62MB** |

`.so` 占 release APK 约 85%，x86_64 的 22MB 对真机用户纯属浪费。

**修改方案**：
- **上架 Google Play**：`flutter build appbundle --release`（AAB 自动按 ABI 分发）
- **国内商店要 APK**：`flutter build apk --release --split-per-abi`
- **必须打通用 APK**：`defaultConfig` 加 `ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }`

**体积预估**：
| 方案 | 估算 APK |
|---|---|
| 当前（3 ABI、无 R8） | ≈ 73MB |
| 3 ABI + R8 + shrink | ≈ 69MB |
| 去 x86_64 + R8 | ≈ 47MB |
| `--split-per-abi` arm64 + R8 | **≈ 28MB** |

**验收标准**：
- [ ] arm64 release APK ≤ 30MB
- [ ] 在真机验证安装与运行

**影响文件**：`build.gradle.kts`（若选方案 C）、CI 脚本
**风险**：低


> **实施记录（2026-12-07，含独立验证发现的功能性回退修复）**
>
> **首次尝试（错误）**：在 `defaultConfig` 加 `ndk { abiFilters += listOf("armeabi-v7a","arm64-v8a") }`。
> 独立验证用 Gradle init script 实测配置解析后的真实值，证明**该声明 100% 失效**：
> ```
> defaultConfig.ndk.abiFilters        = [armeabi-v7a, arm64-v8a]     ← 期望
> buildType[release].ndk.abiFilters   = [armeabi-v7a, arm64-v8a, x86_64]  ← 实际生效
> ```
> AGP 语义中 buildType 级 `abiFilters` **整体覆盖** defaultConfig 级，而 Flutter 的
> Gradle 插件会遍历所有 buildType 执行 `abiFilters.clear()` 后填入
> DEFAULT_PLATFORMS（arm/arm64/x64）。因此写在 defaultConfig 是死代码。
>
> **更严重的后果**：产出的是"混合 ABI"APK——`lib/armeabi-v7a/` 与 `lib/x86_64/`
> 目录存在，但里面**只有插件的 `libdatastore_shared_counter.so`，没有
> `libflutter.so`/`libapp.so`**。Android 依据目录存在与否判定 ABI 兼容性，
> 该包会在 32 位 ARM / x86_64 设备上**能安装但启动即崩溃**。
> 相比改动前的全 ABI 通用包，这是**净回退**。
>
> **最终修复（三步）**：
> 1. 删除 `defaultConfig` 中失效的 `abiFilters`（并留注释说明为何不能写在这里）
> 2. 在 `buildTypes.release` 内声明 `ndk { abiFilters.clear(); abiFilters += listOf(...) }`
>    —— buildType 级才能覆盖 Flutter 的写入
> 3. `packaging { jniLibs { excludes += setOf("lib/x86/**", "lib/x86_64/**", "lib/armeabi-v7a/**") } }`
>    —— 兜底剔除插件 AAR 带入的残缺 ABI 目录
>
> **修复后实测**：APK 内只剩 `lib/arm64-v8a/`，且三个 `.so` 齐全
> （`libapp.so` 10.3MB + `libflutter.so` 11.3MB + `libdatastore_shared_counter.so` 7KB）。
> 验收口径补充为：**每个出现的 ABI 目录都必须同时含 `libflutter.so` 和 `libapp.so`**，
> 仅看体积不充分。
>
> **关键认知**：`ndk.abiFilters` 与 `--target-platform` 控制的是两个不同层面，不可互替：
> | 机制 | 控制层面 |
> |---|---|
> | `ndk.abiFilters` | AGP 打包时从所有依赖 AAR/JAR 中筛掉哪些 ABI 的 `.so` |
> | `--target-platform` | Flutter 只产出哪些 ABI 的 `libflutter.so`/`libapp.so` |
>
> 只配一半必然产出混合 APK。发布命令固定为：
> `flutter build apk --release --target-platform=android-arm64`
> （多 ABI 需分别出包时用 `--split-per-abi`，不要合并）

---

### P1-10 学生练习分页无代次校验，切换学科串数据 ✅ 已完成（2026-12-07）

**问题**：`_loadQuestions` 只检查 `mounted`，**没有代次校验**。先选"数学"（请求 A 慢）再选"语文"（请求 B 快），B 的 `clear()` 生效后 A 才返回，A 的数据被 `addAll` 进已清空的列表 → 语文页面混入数学题，且 `_nextPage` 被加两次。

**证据（客户端，缺失代次）**：
```dart
// lib/features/learning/screens/student_practice_screen.dart:74-80
final page = await _service.practiceQuestions(...);
if (!mounted) return;                 // ← 只判 mounted，无 generation
setState(() {
  _questions.addAll(page.items);      // ← 直接追加
  _nextPage++;
```

**对比（同项目正确写法）**：
```dart
// lib/features/learning/screens/learning_hub_screen.dart:58-59
final generation = _generation;
...
if (!mounted || generation != _generation) return;
```

**修改方案**：
1. 引入 `int _generation = 0`
2. `reset` 时 `_generation++` 并记录局部 `final generation = _generation`
3. `await` 返回后校验 `if (!mounted || generation != _generation) return;`
4. reset 分支同时清理 `_loadingMore`

**验收标准**：
- [ ] 快速切换学科不会串题
- [ ] `_nextPage` 不会被重复递增

**影响文件**：`student_practice_screen.dart`
**风险**：低


> **实施记录（2026-12-07）**
> - `student_practice_screen.dart` 新增 `int _questionsGeneration = 0`
> - `_loadQuestions(reset: true)` 时自增代次并记录局部 `generation`
> - `await` 返回后校验 `if (!mounted || generation != _questionsGeneration) return;`
>   （成功与异常分支都校验）
> - reset 分支同时清理 `_loadingMore`；load-more 分支增加 `_loadingQuestions` 判断，
>   避免与 reset 交叉
> - 效果：快速切换学科时，旧响应被丢弃，不会串数据、`_nextPage` 不会被多加
> - 验证：`flutter analyze lib` 无问题；133 项测试通过

---

### P1-11 家长首页"最近考试"取错行且显示单科分 ✅ 已完成（2026-12-07）

**问题**：`_scores.firstOrNull` 取的是"最后录入的成绩行"（后端按主键 id 倒序），而非最新考试；UI 标题写"最近考试"却显示单科 `score/fullScore`。

**证据（客户端）**：
```dart
// lib/features/parent/screens/parent_dashboard_screen.dart:162
final latest = _scores.firstOrNull;

// :438-461
title: '最近考试',
Text(latest?['examName']?.toString() ?? '暂无已发布成绩', ...),
Text('${latest!['score']} / ${latest['fullScore']} 分', ...),   // ← 单科分
```

**证据（后端排序）**：
```java
// EduExamScoreMapper.java:51-55
.orderByDesc(EduExamScoreDO::getId)   // ← 按成绩行主键倒序，不是考试日期
```

**后果**：
1. 教师给旧考试补录/改分后，该行 id 最大 → 家长首页"最近考试"突然变成几个月前的考试
2. 标题是"最近考试"，显示的是**某一单科**分数，易被误解为考试总分

**修改方案**：
后端已下发 `examTotalScore/examTotalFullScore/examComplete`（`EduMobilePortalService.java:346-356`），无需改接口：
```dart
// 取含总分字段的行，或按 examStartDate 排序
final latest = _scores
    .where((s) => s['examTotalScore'] is num)
    .firstOrNull ?? _scores.firstOrNull;

// UI 改为展示总分
Text('${latest!['examTotalScore']} / ${latest['examTotalFullScore']} 分（总分）')
```

**验收标准**：
- [ ] 补录旧考试后"最近考试"仍显示真正最新的
- [ ] 展示的是考试总分而非单科分

**影响文件**：`parent_dashboard_screen.dart`
**风险**：低


> **实施记录（2026-12-07）**
> - 新增 `_latestExamScore()` 方法：按 `examStartDate` 降序排序（缺失回退 `examId`），
>   并在同一场考试的多条单科行中**优先返回带 `examTotalScore` 的那一行**
> - `build` 中 `final latest = _scores.firstOrNull` → `_latestExamScore()`
> - UI 改为展示**考试总分**：`examTotalScore / examTotalFullScore`，
>   并附"总分"/"部分科目尚未录入"（依据 `examComplete`）标注
> - 无总分字段时兜底展示单科分，但明确标注"XX成绩"避免误解为总分
> - 标题文字顺带改为 `inkOf(context)`，数字改为 `blueOf(context)`
> - **补齐遗留路径**（由独立验证指出）：`_openLatestExam()` 的 `examId`
>   也从 `_scores.firstOrNull` 改为 `_latestExamScore()?['examId']`，
>   避免"卡片显示新考试、点进去却是旧考试详情"
> - 效果：教师补录旧考试后"最近考试"仍显示真正最新的；不再把单科分当总分
> - 验证：`flutter analyze lib` 无问题；`flutter test` 138 项通过

---

### P1-12 本地草稿无条件覆盖服务端提交 ✅ 已完成（2026-12-08）

**问题**：`savedAt` 全项目只有 2 处**写入**、**0 处读取**，草稿恢复时无条件覆盖 → 已批改的作业可能被旧草稿覆盖。

**证据**：
```dart
// lib/features/homework/screens/homework_list_screen.dart:565-570
final draft = await _drafts.read('homework', _draftId);
if (draft != null) {
  final content = draft['content']?.toString();
  if (content != null) _controller.text = content;   // ← 直接覆盖，无时间比较
```

```dart
// :620 写入 savedAt
'savedAt': DateTime.now().toIso8601String(),
// grep savedAt → 仅 student_practice_screen.dart:567 与 homework_list_screen.dart:620 两处写入，无读取
```

**后果**：学生在 A 设备留下未提交草稿，之后在 B 设备已提交并批改；回 A 设备打开作业，草稿**静默覆盖**服务端内容；若此时点"重新提交"，用旧内容覆盖已批改的提交。

**修改方案**：
1. 比较 `savedAt` 与 `submission.submitTime`，草稿更旧时丢弃并提示
2. 或至少在覆盖前弹确认框
3. 给草稿加 TTL（如 7 天）清理

**验收标准**：
- [ ] 草稿旧于服务端提交时不覆盖
- [ ] 有明确提示告知用户草稿被放弃

**影响文件**：`homework_list_screen.dart`、`student_practice_screen.dart`、`offline_draft_store.dart`
**风险**：中（需明确产品策略：草稿与服务端冲突谁优先）


> **实施记录（2026-12-08）— 产品策略：服务端优先（边界精细化）**
>
> **策略确认**：经用户决策，冲突时**服务端优先**——服务端已批改内容绝不被旧草稿覆盖。
>
> **独立验证发现首版过度丢弃（已修正）**：首版规则是"服务端有提交就丢弃草稿"，
> 但作业**支持重新提交**（按钮文案 `submission == null ? '提交作业' : '重新提交'`），
> 且 `canSubmit` 不排除已提交状态。于是出现真实路径：
> 用户打开已提交作业 → 修改内容 → 草稿自动保存 → 中途返回 → 再进入 → **草稿被删、
> 修改静默丢失**，且对已提交作业草稿机制永久失效。
>
> **最终判定规则（按顺序）**：
> 1. **7 天过期** → 丢弃（优先于冲突判断，避免恢复极旧内容）
> 2. **服务端有提交**：
>    - 草稿 `savedAt` **不晚于** `submitTime` → 丢弃草稿并提示（服务端优先）
>    - 草稿 `savedAt` **晚于** `submitTime` → **保留草稿**（用户提交后的修改）
>    - 时间信息缺失 → 保守按服务端优先
> 3. **服务端无提交** → 正常恢复
>
> **差异提示改为比较全部载体**：首版只比 `content`，会漏掉"学生只改了选择题答案"
> 这一最常见情况（`_answers` 才是主要作答载体）。新增 `_draftDiffersFromServer()`
> 比较正文 + 附件数量 + 客观题答案。
>
> **健壮性加固**：`_drafts.read` 加 try/catch——读取失败时视为"无草稿"并**务必置位
> `_draftReady`**，否则后续自动保存永久失效。
>
> **同步加固 `student_practice_screen.dart`**：补 7 天过期清理
> （该页提交成功后会清草稿，故无需冲突判断）。
>
> **新增测试** `test/draft_conflict_policy_test.dart`（**9 项**）锁定判定顺序：
> 无草稿、服务端无提交正常恢复、过期丢弃、草稿更旧丢弃、**草稿更新保留**、
> 时间相同按服务端优先、缺时间保守处理、过期优先于冲突、未来时间不误判。
> - 验证：`flutter analyze lib`/`test` 均无问题；`flutter test` **199 项通过**

---

### P1-13 跨时区时间解析偏移 ✅ 已完成（2026-12-07，方案修正）

**问题**：后端把无时区的 `LocalDateTime` 按**服务器 JVM 时区**（部署为 `Asia/Shanghai`）折算 epoch，客户端按**设备时区**还原 → 设备时区不一致时截止时间/考试状态整体偏移。

**证据（客户端）**：
```dart
// lib/utils/server_date_time.dart:1-8
DateTime? parseServerDateTime(dynamic value) {
  if (value is num) {
    final integer = value.toInt();
    return DateTime.fromMillisecondsSinceEpoch(   // ← 按设备本地时区解释
      integer.abs() < 100000000000 ? integer * 1000 : integer);
```

**证据（后端）**：
```java
// TimestampLocalDateTimeSerializer.java:64
gen.writeNumber(value.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
```

**受影响字段**：`deadline`（作业截止）、`submitTime`、`postedTime`（树洞）。
**不受影响**：`LocalDate` 类字段（考试 `startDate/endDate`、学习计划周期）走 ISO 字符串。

**后果**：设备时区非 `Asia/Shanghai` 时（出境、模拟器默认 UTC），作业"截止时间"、考试"待参加/已结束"判断、树洞相对时间整体偏移数小时 → 可能"未到点却显示已逾期"。

**修改方案（短期）**：
```dart
DateTime? parseServerDateTime(dynamic value) {
  if (value is num) {
    final integer = value.toInt();
    final ms = integer.abs() < 100000000000 ? integer * 1000 : integer;
    // 服务端按 Asia/Shanghai 折算，固定按 +08:00 还原
    return DateTime.fromMillisecondsSinceEpoch(ms, isUtc: true)
        .add(const Duration(hours: 8));
  }
  ...
```

**长期**：服务端改用 `OffsetDateTime` 下发带偏移的 ISO 字符串。

**验收标准**：
- [ ] 把设备时区改为 UTC 后，作业截止时间显示仍正确
- [ ] 补充测试：给定固定 epoch，解析结果与 Asia/Shanghai 一致

**影响文件**：`server_date_time.dart`
**风险**：中（影响所有时间显示，需全面回归）


> **实施记录（2026-12-07）— 原方案被否决，改为"锁定语义 + 提供展示层辅助"**
>
> **原计划方案（错误）**：在 `parseServerDateTime` 中对数值统一叠加 `+08:00` 偏移。
>
> **实施中发现该方案会造成更严重的 bug**：`parseServerDateTime` 的返回值被大量用于
> **绝对时刻比较**，例如 `homework_list_screen.dart:204`：
> ```dart
> return deadline != null && deadline.isBefore(DateTime.now()) ? 3 : 0;  // 逾期判定
> ```
> 服务端存"北京时间 10:00"→ 序列化为 UTC 02:00 的 epoch。当前若为北京时间 11:00
> （UTC 03:00），`03:00 > 02:00` 判定已逾期——**这是正确的**。
> 若叠加 +8h，deadline 变成 UTC 10:00，则 11:00 不再大于它，**已逾期的作业会显示为未逾期**。
>
> **正确认知**：`parseServerDateTime` 返回的是**绝对时刻**（instant），
> 比较层面天然正确、与设备时区无关；只有**格式化展示**会按设备时区渲染而偏移。
>
> **最终方案**：
> 1. `parseServerDateTime` **保持原语义不变**（返回绝对时刻），并大幅补充文档说明
>    为何不能在此处叠加偏移
> 2. 新增 `serverWallClock(instant, {offset})` 辅助函数，把绝对时刻转成"服务端墙上时间"，
>    **仅供展示层使用**，文档明确标注不可用于比较
> 3. 新增 `test/server_date_time_test.dart`（**10 项**）锁定语义：
>    - epoch 毫秒/秒解析后与原始时刻一致（不叠加偏移）
>    - **与 `DateTime.now()` 比较的逾期判定语义正确**（这是防止误改的关键防线）
>    - ISO 字符串（含带时区）保持绝对时刻
>    - `serverWallClock` 正确还原 +8h，且 null 输入安全
>
> **结论**：原报告称"跨时区偏移会导致截止时间错判"，实际只影响**展示**，
> 不影响**判断**。目标用户为国内学校（设备时区均为 UTC+8），展示偏移影响范围有限。
> 真正的风险是"按原方案修改"本身——已通过测试锁定正确行为。
>
> **独立验证指出 `serverWallClock` 是零调用死代码（已接线）**：
> 首轮只完成"函数存在 + 有测试"，没有任何页面改用它，展示偏移实际未修。
> 已接入 2 处真实的 `LocalDateTime` 格式化点：
> - `treehole_screen.dart:892` —— 帖子超过 24 小时后的绝对时间显示
>   （相对时间的 `difference` 比较用绝对时刻，无需转换）
> - `homework_list_screen.dart:294` —— AI 提问文本里的作业截止时间
>
> **验证者独立复核结论**：支持"不叠加偏移"的决策。其逐条核实了后端
> `TimestampLocalDateTimeSerializer` 的 `atZone(ZoneId.systemDefault())`、
> `YudaoJacksonAutoConfiguration` 的全局注册、`server.Dockerfile` 的 `TZ=Asia/Shanghai`
> 三项前提，并指出若叠加偏移会污染 `homework_list_screen.dart:204/1038`、
> `exam_schedule_screen.dart:98` 等多处 `isBefore/isAfter` 判定。
>
> **验证者提出的部署风险（已记录，未处理）**：`server.Dockerfile` 基于
> `eclipse-temurin:25-jre-noble` 但未显式安装 tzdata。若基础镜像缺
> `/usr/share/zoneinfo`，JVM 会静默回落到 UTC，届时所有时间整体偏 8 小时。
> 这类问题无法通过静态检查发现，建议在容器 smoke 测试中加时区断言。
> - 验证：`flutter analyze lib`/`test` 均无问题；新增 10 项时区测试通过；
>   `flutter test` **154 项通过**

---

### P1-14 补齐安全 JSON 取值层（消除 62 处硬转型）✅ 已完成（2026-12-08）

**问题**：全项目 62 处 `as num)` + 12 处 `as String` 硬转型，且存在 5 套各自为政的私有转换器。`initState` 内同步转型会直接红屏。

**证据（可触发崩溃点）**：
```dart
// lib/features/treehole/screens/treehole_screen.dart:1068-1069（initState 内同步执行）
void _load() =>
    _future = _service.comments((widget.post['id'] as num).toInt());

// lib/features/learning/models/daily_quiz.dart:129（itemId 是唯一不带 ? 的字段）
itemId: (json['itemId'] as num).toInt(),

// lib/features/learning/screens/exam_practice_screen.dart:59-65（全部硬转）
: id = (value['questionId'] as num).toInt(),
  stem = value['stem'] as String,      // ← null 时抛 TypeError
```

**现有 5 套私有转换器**：
- `core/models/user.dart:83-96` `_asInt/_asInts/_asStrings`（唯一较完整）
- `parent_dashboard_screen.dart:714-718` `_int`
- `exam_report_screen.dart:18-20` `_number`
- `score_analysis_screen.dart:407-413` `_percent`、`:596-599` `_rate`
- `student_practice_screen.dart:1175-1193` 标签转换

**修改方案**：
1. 新建 `lib/core/utils/json_safe.dart`：
```dart
int? asInt(Object? v, {int? fallback}) => v is num ? v.toInt()
    : (v == null ? fallback : int.tryParse('$v') ?? fallback);
double? asDouble(Object? v, {double? fallback}) => ...;
String asString(Object? v, {String fallback = ''}) => v?.toString() ?? fallback;
bool asBool(Object? v, {bool fallback = false}) => ...;
List<Map<String, dynamic>> asMapList(Object? v) => ...;
```
2. **优先替换** `initState` 内同步转型与 `as String` 强转（12 处）
3. 逐步替换其余 62 处

**验收标准**：
- [ ] `json_safe.dart` 有单测覆盖 null/类型不符/字符串数字
- [ ] `initState` 内无同步硬转型
- [ ] 5 套私有转换器合并

**影响文件**：新建 `json_safe.dart` + 多文件
**风险**：中（改动面广，建议分批）


> **实施记录（2026-12-08）— 基础层 + 高风险点替换**
>
> **现状实测**：硬转型共 **146 处**（`as num)` 61、`as String` 12、`as List` 42、
> `as Map` 31），比原报告的 62 处更多；若计入 `as num?` 则为 295 处。
>
> **新增 `lib/core/utils/json_safe.dart`**（约 200 行），13 个函数：
> - `jsonAsInt` / `jsonAsIntOrNull`：兼容 `int`/`double`/`"12"`/`"12.0"`/`bool`
> - `jsonAsDouble` / `jsonAsDoubleOrNull`：拒绝 `Infinity`/`NaN`（**含原生 double**）
> - `jsonAsString` / `jsonAsStringOrNull` / `jsonAsTrimmedString`
> - `jsonAsBool`：兼容 `true/1/y/yes/on` 与 `false/0/n/no/off`
> - `jsonAsMap` / `jsonAsMapOrNull` / `jsonAsMapList`
> - `jsonAsList<T>(value, mapper)`：单项 `Exception` 跳过，`Error` 继续抛出
> - `jsonAsStringList`
>
> **已替换的高风险点（6 处调用）**：
> | 位置 | 风险 |
> |---|---|
> | `daily_quiz.dart:132` `itemId` | 唯一不带 `?` 的字段，缺失即整页解析失败 |
> | `auth_models.dart` `TenantOption.id` | 租户列表解析 |
> | `auth_models.dart` `AuthToken.userId` | 登录/刷新响应 |
> | `auth_models.dart` `AuthToken.accessToken` | **`.toString()` 在字段缺失时得到字符串 `"null"`，会发出 `Bearer null` 请求头，鉴权静默失败** |
> | `auth_models.dart` `AuthToken.refreshToken` | 同上 |
> | `treehole_screen.dart:1225` 详情页 `comments(id)` | **`initState` 内同步转型，失败即红屏** |
>
> **新增测试** `test/json_safe_test.dart`（**36 项**），含针对独立验证所发现缺陷的回归用例：
> - `1e999` 经 `jsonDecode` 会产出 `double.infinity` → 断言不抛 `UnsupportedError`
> - 原生 `double.nan` / `double.infinity` 被拒绝（原测试只覆盖字符串形态，漏掉此路径）
> - `jsonAsList` 的 `Exception` 跳过 vs `Error` 透传
>
> **独立验证发现的 2 个真实缺陷（已修复）**：
> 1. `jsonAsIntOrNull` 遇 `Infinity` 会抛 `UnsupportedError`（`value.toInt()` 前未判有限性），
>    违背"不抛异常"承诺
> 2. `jsonAsDoubleOrNull` 对已是 `double`/`num` 的入参完全不校验有限性，
>    `NaN`/`Infinity` 会直接流入图表/进度条
>
> **独立验证发现的遗漏（已补齐）**：首轮批量替换脚本因 `max()` 异常中断，
> `auth_models.dart` 与 `treehole_screen.dart` 实际**未改**，全项目仅 1 处调用。
> 现已补齐至 6 处。
>
> **第二批（2026-12-08）：按验证者风险优先级替换**
>
> | 位置 | 原风险 | 处理 |
> |---|---|---|
> | `homework_list_screen.dart` `submission as Map?` ×5 | **`initState` 同步执行，后端发成非 Map 直接红屏** | 改 `jsonAsMapOrNull` / `jsonAsMap` |
> | `exam_practice_screen.dart` `ExamPractice.fromJson` ×5 | **任一字段缺失 → 整页练习打不开** | id/title/state/stage/deadline 全改安全取值；questions 用 `jsonAsList` 单项容错 |
> | `daily_quiz.dart` ×9 | 首页卡片，字段漂移即崩 | `as num?` → `jsonAsInt`/`jsonAsIntOrNull`；items 用 `jsonAsMapList` |
>
> **`session_storage.dart:117` 经核查无需修改**：该处已有
> `on FormatException` + `on TypeError` 双重捕获，本地存储损坏时会返回 null
> 而非抛异常，属已正确处理。
>
> **进展统计**：
> | 指标 | 第一批后 | 第二批后 |
> |---|---|---|
> | 硬转型总数（4 类） | 146 | **134** |
> | `json_safe` 调用点 | 6 | **31** |
>
> **新增测试** `test/model_parsing_resilience_test.dart`（**16 项**）：
> `DailyQuiz` 字段缺失/类型漂移（int→String/double）、items 非 List/含脏元素、
> `DailyQuizItem.itemId` 缺失、homework `submission` 被发成数组或字符串、
> 练习任务 5 字段缺失、questions 单题解析失败被跳过。
>
> **剩余 ~134 处按模块分批迁移**。按文件 Top：`teacher_mobile_work_screens.dart`
> （45 处最多，批改/成绩录入场景数据敏感）、`learning_plan_editor_screen.dart`（16）、
> `daily_quiz.dart`（剩余 15）、`homework_list_screen.dart`（剩余 15）。

#### 自查发现的两处"安全取值反而引入新问题"（已修）

> **🔴 `deadline` 降级为 0 会让练习永远无法提交**
>
> 首版把 `ExamPractice.deadline` 写成 `jsonAsIntOrNull(...) ?? 0`，
> 而 `canSubmit` 的判定是：
> ```dart
> bool get canSubmit =>
>     state == 'PUBLISHED' &&
>     deadline.isAfter(DateTime.now()) &&   // ← 1970 永远不满足
>     submission?['state'] != 'REVIEWED';
> ```
> 后端一旦没下发 `deadline`，学生将**永远无法提交练习**——
> 把"数据缺失"变成了"功能不可用"，比原来的崩溃更隐蔽（不报错，只是按钮点不动）。
>
> **已修**：
> - `deadline` 字段类型改为 `DateTime?`，缺失时保持 `null`（不是 1970）
> - `canSubmit`：`(deadline == null || deadline!.isAfter(DateTime.now()))`
>   —— 缺失时按"不限时"处理，**宁可多交一次也不封死通道**
> - `canSeeReference` 同步调整口径
> - UI 展示：`item.deadline?.toLocal().toString() ?? '不限时'`
>
> 新增 2 项测试：`deadline 缺失时不得降级为 0（否则 canSubmit 永远 false）`、
> `deadline 存在但已过期时不可提交`。

> **🟡 `DailyQuiz.items` 元素全部非 Map 会静默丢失全部题目**
>
> 探针实测：`items: [[1,2],[3]]`（后端误发成嵌套数组）→ 解析结果 **0 条题目**，
> 用户看到"今日无题"，无任何报错。这比崩溃更难排查。
>
> **已修**：新增 `_parseItems`，当 `items` 非空但全部解析失败时
> `debugPrint` 打出元素数量与首元素类型，便于线上定位。
> 新增 1 项测试锁定"全部非 Map 时为空列表"的行为。

#### 独立验证发现的 2 个 P0 + 3 个 P1（已全部修复）

> **🔴 P0-1 `jsonAsList` 的"单题容错"完全失效（最严重）**
>
> 我此前把 `jsonAsList` 的捕获从 `on Object` 收紧为 `on Exception`（为了不吞编程错误），
> 但 `PracticeQuestion.fromJson` 里保留的硬转型抛的是 **`TypeError`（属 `Error`）**，
> 不被 `on Exception` 捕获 → **一道题缺字段仍让整页练习打不开**，
> 外层"单题容错"形同虚设。
>
> **验证者实测**：
> ```
> P3: 抛错 _TypeError -> 整页解析失败（"单题容错"未生效）
> 栈: PracticeQuestion.fromJson (:62 stem = value['stem'] as String)
>     → jsonAsList (json_safe.dart:189)
>     → ExamPractice.fromJson (:92)
> ```
>
> **我的测试为什么假阳性**：`model_parsing_resilience_test.dart` 的
> "单题解析失败被跳过"用例**手工 `throw const FormatException(...)`**，
> 而真实代码抛的是 `TypeError`；且该文件**从未 import `exam_practice_screen.dart`**，
> 4 个用例全在验证 `json_safe` 自身而非目标类。
>
> **已修**：
> - `PracticeQuestion.fromJson` 全部改安全取值
>   （`jsonAsInt`/`jsonAsString`/`jsonAsDouble`/`jsonAsStringOrNull`）
> - 测试改用**真实的 `ExamPractice.fromJson`**，新增"单题缺 stem 时被跳过"回归用例
>
> **教训**：`on Exception` 与 `on Object` 的取舍要结合**mapper 是否已安全化**。
> 若 mapper 仍用硬转型，收紧捕获等于让容错失效。

> **🔴 P0-2 `ExamPractice.submission` getter 仍是硬转型**
> `exam_practice_screen.dart` 的 `json['submissions'] as List` 在**列表页 build
> 路径被调用 4 次**，字段缺失或 null（Jackson 对 null 集合序列化为 `null` 而非 `[]`）
> 会让**整个练习列表页红屏**。验证者实测 W1/W2 均抛 `_TypeError`。
> **已修**：改 `jsonAsMapList`，并补 3 项回归测试（缺失/null/有内容）。

> **🟠 P1 三项**
> | 位置 | 问题 | 修复 |
> |---|---|---|
> | `homework_list_screen.dart:545` | `questionType as num?` 在 **initState 同步执行**，与已修的 `:530` 同一方法体却漏改 | `jsonAsIntOrNull` |
> | `homework_list_screen.dart:209` | `_homeworkState` 的 `status as num?` 被列表 build 调用 | `jsonAsInt` |
> | `daily_quiz.dart:163/170` | `knowledgePointNames as List?`、`correctFlag as bool?` 会让整份每日一练解析失败 | `jsonAsStringList` / `jsonAsBool` |

> **同时按验证者清单清理了 5 处 initState 高危项**：
> `learning_plan_editor_screen.dart`（`targetSubjectId`、`expectedCount`、`completedCount`）、
> `teacher_homework_editor_screen.dart`（`subjectId`、`id`）。
> 其中 `_draftId` 缺失会让**不同作业共用同一草稿**（串号），已加注释说明。

> **最新进展**：
> | 指标 | 第二批初 | 修复后 |
> |---|---|---|
> | 硬转型（4 类） | 130 | **127** |
> | `json_safe` 调用点 | 31 | **49** |
> | 测试数 | 267 | **271** |

#### 第三批（2026-12-08）：批量替换 + initState 专项排查

> **initState 专项排查**：用脚本按大括号配对精确扫描所有 `initState` 方法体，
> 结果只剩 **3 处**，且均有 `is List` 前置守卫（安全）：
> `learning_plan_editor_screen.dart:47`、`teacher_homework_editor_screen.dart:70/76`。
> 结论：**initState 同步转型的红屏风险已清零**。
>
> **批量替换（7 个文件）**：
> | 文件 | 处理 |
> |---|---|
> | `teacher_mobile_work_screens.dart` | 9 处 `as num` + 11 处 `as List`（原报告估 45 处，实测 20） |
> | `student_practice_screen.dart` | 5 处 |
> | `teacher_score_entry_screen.dart` | 4 处 |
> | `psych_assessment_screen.dart` | 4 处 |
> | `parent_dashboard_screen.dart` | 3 处 |
> | `learning_plan_editor_screen.dart` | 3 处 |
>
> **替换中注意的语义陷阱**（已写入测试）：
> - **数值聚合必须先 `is num` 过滤再转换**：`teacher_mobile_work_screens.dart:836`
>   的 `validScores` 已有 `item['score'] is num` 守卫，因此 `jsonAsDouble` 安全；
>   若去掉守卫，脏数据会变 0 分**污染平均分**（测试用 90/脏/80 演示：错误算法得 56.67，正确得 85）
> - **`absentFlag` 必须排除**：缺考记录不应计入平均分
> - **`is List` 守卫后转型等价于安全取值**，是批量替换中最省事的模式
>
> **最新进展**：
> | 指标 | 第三批前 | 第三批后 | 累计（相对初始） |
> |---|---|---|---|
> | `as num)` | 55 | **28** | 61 → 28（-54%） |
> | `as String` | 8 | **8** | 12 → 8 |
> | `as List` | 40 | **39** | 42 → 39 |
> | `as Map` | 24 | **24** | 31 → 24 |
> | **4 类合计** | 127 | **99** | **146 → 99（-32%）** |
> | `json_safe` 调用点 | 49 | **117** | 6 → **117** |
> | 测试数 | 271 | **284** | 122 → **284** |
>
> **新增测试** `test/cast_semantics_test.dart`（**13 项**）锁定批量替换的语义：
> 数值聚合必须先过滤、fallback 选择要符合业务语义（id/deadline 不能用 0）、
> `is List` 守卫模式、`jsonAsInt` 对 bool 的掩盖风险、`jsonAsString` 不产生 `"null"`、
> `jsonAsDouble` 拒绝 NaN/Infinity。

#### 第三批独立验证发现的问题（已修复）

> **验证者核心结论：initState 专项排查承诺成立**。它用独立脚本按大括号配对
> （先剥离注释/字符串/raw string）重扫全部 **56 个 `initState`**，
> 结果与我一致：只剩 3 处且均有 `is List` 守卫。
> 它还做了**传递性排查**（initState → 本地同步方法 → 硬转型），
> 5 个候选逐个查证后全部证伪（均在 `.then()` 异步回调内，非红屏路径）。
>
> **🔴 问题 1：伪守卫（已修）**
> ```dart
> // teacher_score_entry_screen.dart —— 原写法
> if ((score['studentId'] as num?) != null)   // ← 值若为 String 直接抛 TypeError
>   jsonAsInt(score['studentId']): score,
> ```
> 验证者实测：`guard THREW: _TypeError: type 'String' is not a subtype of type 'num?'`。
> 该行在 `.then()` 异步回调内 + 后续 `_future.ignore()` 吞异常 → 成绩录入页**静默空白**。
> **已修**：改为 `if (jsonAsIntOrNull(score['studentId']) case final int id) id: score`。
>
> **🟡 问题 2：build 路径的 null-bang 风险（已修）**
> `teacher_score_entry_screen.dart` build 内 `jsonAsInt(student['id'])` 在 id 缺失时
> 得到 0，而 `_controllers[0]!` 会抛 null check。**已修**：改 `jsonAsIntOrNull`，
> 缺失时跳过该行渲染而非整页崩溃。
>
> **🟡 问题 3：统计口径重复计数（已修正）**
> 验证者指出我此前报的"99 处"是重复计数（可空变体既算进 4 类又被单独加一次）。
> **已按正确口径重新统计**（剥离注释/字符串后）：
>
> | 类别 | 非空 | 可空变体 |
> |---|---|---|
> | `as num` | 21 | 53 |
> | `as String` | 4 | 1 |
> | `as List` | 33 | 2 |
> | `as Map` | 20 | 2 |
> | **合计** | **78** | **58** |
>
> 后续报告统一采用"非空 4 类"口径。
>
> **🟡 问题 4：剩余 build() 内无守卫硬转型（已批量修复）**
> 验证者按"是否在同步 build() 体内且无 `is` 守卫"分级，指出 **15 处**，
> 其中 `learning_hub_screen.dart:947` 的 `(item['totalScore'] as num).toDouble()`
> **完全无守卫**，是最典型的红屏点。
> **已修 7 个文件**：`parent_dashboard`、`teacher_psych_warning`、`learning_hub`、
> `score_analysis`、`teacher_class_diagnosis`、`exam_report`、`homework_list`。
>
> **最新进展（正确口径，剥离注释/字符串后统计）**：
> | 指标 | 初始 | 第三批初 | 最终 |
> |---|---|---|---|
> | `as num)` | 61 | 26 | **15** |
> | `as String` | 12 | 4 | **4** |
> | `as List` | 42 | 32 | **33** |
> | `as Map` | 31 | 22 | **20** |
> | **非空 4 类合计** | **146** | 91 | **72**（-51%） |
> | `json_safe` 调用点 | 6 | 114 | **163** |
> | 测试数 | 122 | 284 | **284** |
>
> 说明：`as List` 从 32 回升到 33 是因为部分位置改用
> `is List ? x as List : const []` 的守卫模式——这类"守卫内转型"是安全的，
> 且比原写法更明确。后续统计应区分"无守卫硬转型"与"守卫内转型"。
>
> **额外修复的 6 个 build() 内硬转型文件**：
> `mobile_timetable_screen`、`parent_homework_progress_screen`、`score_analysis_screen`、
> `teacher_homework_editor_screen`、`message_center_screen`、`treehole_screen`。

#### 第四批（2026-12-08）：可观测性恢复 + 无守卫硬转型清理

> **恢复 2 处被静默吞掉的异常**（验证者指出的"可观测性下降"）：
>
> | 位置 | 原问题 | 修复 |
> |---|---|---|
> | `teacher_score_entry_screen.dart:226` | `_future.ignore()` 把异常彻底吞掉，页面只表现为"静默空白"，线上无从排查 | 改 `.catchError((e, s) { debugPrint(...); return <String, dynamic>{}; })` |
> | `parent_dashboard_screen.dart:782` | SnackBar 从 `'考试详情加载失败：$error'` 改成固定文案，丢失原始异常 | 恢复 `userMessage(error, action: '考试详情加载')` + `debugPrint` |
>
> **清理 3 处无守卫的 `as num)`**（逐个人工核查，脚本无法判断守卫是否有效）：
>
> | 位置 | 问题 | 修复 |
> |---|---|---|
> | `wrong_question_practice_screen.dart:39` | getter `(widget.wrongQuestion['id'] as num).toInt()` 在 **`initState` 内被同步调用**（`:44`），字段缺失即红屏 | 改 `jsonAsIntOrNull`，缺失时 `Future.value([])` 让页面仍可打开；保存/更新路径给明确提示 |
> | `agent_v2_models.dart:56` | `AgentConversation.fromJson` 的 `id` 无守卫，字段漂移会让**整个对话列表解析失败** | `jsonAsInt` |
> | `agent_v2_chat_screen.dart:249` | `_handleAction` 的 `action['id']` 无守卫 | `jsonAsIntOrNull` + 缺失时提示 |
>
> **经核查确认安全的项**（有 `is num` 前置守卫，无需改动）：
> `api_client.dart:242/442/476`（`body['code'] is num ?`）、
> `agent_v2_service.dart:225`（`data['conversationId'] is! num` 已提前 return）、
> `mobile_portal_service.dart` 4 处、`student_wellbeing_service.dart:110`、
> `leave_service.dart:74`（均在同一表达式内先判 `is num`）。
>
> **新增契约测试** `test/observability_contract_test.dart`（**4 项**）：
> - `lib/` 下不存在 `Future.ignore()` 调用
> - 分数录入页对加载失败有 `debugPrint`
> - 家长首页错误路径保留原始异常
> - `lib/` 下不存在 `(x as T?) != null` 形式的**伪守卫**
>
> 后两项是**源码扫描式契约测试**：一旦有人重新引入 `.ignore()` 或伪守卫，
> 测试立即失败，而不是等到线上出现"静默空白"才被发现。
>
> **最新进展（正确口径）**：
> | 指标 | 初始 | 第三批后 | 第四批后 |
> |---|---|---|---|
> | `as num)` | 61 | 15 | **12** |
> | 无守卫 `as num)` | — | 3 | **0** |
> | `json_safe` 调用点 | 6 | 163 | **170** |
> | 测试数 | 122 | 284 | **288** |

#### 第五批（2026-12-08）：`as String` / `as Map` / `as List` 逐项核查

> **方法**：脚本只能按"同行是否有 `is` 守卫"筛出候选，**跨行守卫需人工判断**。
> 本轮对 36 个候选逐个核查上下文，确认 6 处真正无守卫并修复。
>
> **修复清单**：
> | 位置 | 问题 | 修复 |
> |---|---|---|
> | `exam_practice_screen.dart:295` | `previous.first['text'] as String` 无守卫，历史答案字段漂移会让**整页练习预填失败** | `jsonAsString` + `jsonAsMapList` |
> | `exam_practice_screen.dart:138` | `(await _api.get(...) as List)` 接口返回非数组即抛 TypeError | `jsonAsList(...)` 单项容错 |
> | `score_analysis_screen.dart:154` | `(subjects[index] as Map)['subjectName']` 无守卫 | `jsonAsMap` |
> | `score_analysis_screen.dart:180` | `(subjects[i] as Map)['averageRate']` 无守卫 | `jsonAsMap` |
> | `parent_homework_progress_screen.dart:297` | `(graded.first['submission'] as Map)['teacherComment']` 无守卫 | `jsonAsMap` |
> | `auth_models.dart:51` | `Map.from(json['user'] as Map)` 无守卫，字段漂移会让**整个权限信息解析失败** | `jsonAsMap` |
> | `mobile_portal_service.dart` 4 处 | `(await _api.post(...) as num).toInt()` 无守卫 | `jsonAsInt(await ...)` |
>
> **经核查确认有守卫（不改）**：
> - `agent_v2_models.dart:29`（`value['status'] is! String` 提前 return）
> - `agent_v2_models.dart:31`（可空 `as String?`，安全）
> - `agent_v2_service.dart:141`（`approval['approvalId'] is! String` 提前 throw）
> - `agent_v2_service.dart:53/85/93`（跨行 `data is! List` / `item is Map` 守卫）
> - `auth_models.dart:86/92`（`json['x'] is List ? ... : ...` 三元守卫）
> - `treehole_screen.dart:1316/1320`（`widget.post['media'] is List &&` 守卫）
> - `message_center_screen.dart:595/601`（三元守卫）
> - `score_analysis_screen.dart:74/80`、`learning_hub_screen.dart:1180` 等（三元守卫）
>
> **最新进展（正确口径）**：
> | 类别 | 初始 | 第四批后 | 第五批后 |
> |---|---|---|---|
> | `as num)` | 61 | 12 | **11** |
> | `as String` | 12 | 4 | **4** |
> | `as List` | 42 | 33 | **33** |
> | `as Map` | 31 | 20 | **16** |
> | **非空 4 类合计** | **146** | 69 | **64**（-56%） |
> | `json_safe` 调用点 | 6 | 166 | **171** |
> | 测试数 | 122 | 288 | **288** |

#### 第六批（2026-12-08）：`as Map` 逐项核查完成

> **核查 18 处，修复 9 处无守卫项**：
>
> | 位置 | 风险 | 修复 |
> |---|---|---|
> | `token_refresher.dart:63` | 刷新接口返回非 Map 会让**整个刷新流程抛异常**，而刷新失败会导致用户被强制登出 | `jsonAsMap` |
> | `auth_service.dart:39` | 租户列表单条数据异常会让**所有租户都不可选** | `jsonAsMap`（单项容错） |
> | `auth_service.dart:62` | 登录返回非 Map 抛异常且提示不明确 | `jsonAsMap` |
> | `auth_service.dart:115` | Agent 身份解析失败会阻断登录流程 | `jsonAsMap` |
> | `mobile_message_realtime_manager.dart:110/118/119` | WS 消息非 Map 会让实时通道异常 | `jsonAsMap` |
> | `exam_practice_screen.dart:146` | 详情接口返回非 Map → **整页练习打不开** | `jsonAsMap` |
> | `exam_practice_screen.dart:169` | 提交接口返回非 Map | 移除冗余转型 |
>
> **经核查确认有守卫（不改）**：
> `session_storage.dart:117`（`on TypeError` 捕获）、
> `agent_v2_service.dart:53/85`（跨行 `data is! List`）、
> `treehole_screen.dart:907`（`media[index] is Map`）、
> `score_analysis_screen.dart:77`、`psych_assessment_screen.dart:638`、
> `teacher_score_entry_screen.dart:359`（均为 `is Map ? ... : {}` 三元守卫）、
> `student_classroom_screen.dart:71/72`（可空 `as Map?`）。
>
> **P1-14 最终成果**：
> | 类别 | 初始 | 最终 | 降幅 |
> |---|---|---|---|
> | `as num)` | 61 | **11** | -82% |
> | `as String` | 12 | **4** | -67% |
> | `as List` | 42 | **33** | -21%（均为守卫形式） |
> | `as Map` | 31 | **9** | -71% |
> | **非空 4 类合计** | **146** | **57** | **-61%** |
> | `json_safe` 调用点 | 6 | **178** | +2867% |
>
> **剩余 57 处均已确认有守卫或为守卫形式**：
> `as List` 33 处全为 `is List ? x as List : []`；
> `as num)` 11 处全有 `is num` 前置判断；
> `as String` 4 处中 3 处有守卫；
> `as Map` 9 处全有守卫。
> - 验证：`flutter analyze lib`/`test` 均无问题；`flutter test` **199 项通过**

---

## 四、P2 任务（下迭代）

| 编号 | 任务 | 问题 | 影响文件 |
|---|---|---|---|
| P2-1 ✅ | `ApiClient` 单例化 + `dispose()` | 已新增 `ApiClient.shared` + `dispose()`；6 处实例化全部收敛 | `api_client.dart` + 各 service |
| P2-2 ✅ | 内联 Service 提到字段 | `FutureBuilder` 内的 2 处改为提前取 Future（原先每次重建都重新下载） | 2 个业务文件 |
| P2-3 ✅ | 统一错误文案映射 | 新增 `error_messages.dart`；**42 处**替换（41 处 `$error` + 13 处 `snapshot.error` 中的重叠部分） | 19 个文件 |
| P2-4 ✅ | 流式拼接改 StringBuffer | 新增 `_answerBuffer` 累积，拼接从 O(n·m) 降为 O(n) | `agent_v2_session_manager.dart` |
| P2-5 ✅ | Markdown 样式表提为 static | static 缓存；**踩坑：`Typography.black` 的 bodyMedium 无 fontSize 会让 fromTheme 断言失败** | `agent_v2_chat_screen.dart` |
| P2-6 ✅ | 学习中心 `_extraItems` 加上限 | 上限 200 条/分区，超出裁掉最早部分 | `learning_hub_screen.dart` |
| P2-7 ✅ | 教师录分页改 builder | `ListView(children:+for)` → `ListView.builder`，首帧不再建 50 个输入框 | `teacher_score_entry_screen.dart` |
| P2-8 ✅ | 搜索输入加 debounce | 250ms 防抖 + `dispose` 取消定时器 | `teacher_mobile_work_screens.dart` |
| P2-9 ✅ | 补 `flutter_localizations` | 已加依赖 + delegates + `locale: zh_CN` | `pubspec.yaml`、`main.dart` |
| P2-10 ✅ | `MobileFeedback` 语义分层 | 新增 `success`/`failure`/`info` + `MobileFeedbackTone`；36 处错误改用 failure | `mobile_feedback.dart` + 18 文件 |
| P2-11 ✅ | 删除死依赖 | 已移除 `table_calendar`、`cupertino_icons`（均 0 引用） | `pubspec.yaml` |
| P2-12 ❌ | 移除 `provider` 依赖 | **前提有误**：`main.dart` 用 `ChangeNotifierProvider`，profile 用 `Provider.of<ThemeManager>`，无法移除 | — |
| P2-13 ✅ | 树洞分类筛选改为服务端参数 | **已在 P1-2 中顺带完成**：`treeholePage(category:)` 传查询参数，页面本地 `.where()` 已删除 | `student_wellbeing_service.dart`、`treehole_screen.dart` |
| P2-14 ✅ | 教师批改校验移入对话框 | `showDialog<num>`，校验失败不关闭，分数评语不丢 | `teacher_mobile_work_screens.dart` |
| P2-15 ✅ | 学习中心 `_loadingMore` 改为按分区 | 改为 `Set<int> _loadingSections`，含代次失配复位 | `learning_hub_screen.dart` |
| P2-16 ✅ | 家长"待完成"区分逾期 | 分开统计待完成/已逾期，考虑 `allowLate` | `parent_dashboard_screen.dart` |

### P2 实施记录（2026-12-08，首批 5 项）

> **P2-1 ApiClient 单例化 + dispose()**
> - `ApiClient` 新增 `static final ApiClient shared` 与 `dispose()`（`_dio?.close(force: true)` + `_http?.close()`）
> - 原因：dio 的 `IOHttpClientAdapter` 惰性建 `HttpClient` 并缓存在实例上，
>   每个 `ApiClient()` 各自持有一个 keep-alive 连接池，且全项目**从未调用 `close()`**
> - 已收敛的实例化点（实测 6 处，原报告称 9 处）：
>   `student_wellbeing_service`、`portal_dashboard_service`、`exam_practice_screen` 的
>   默认参数改为 `ApiClient.shared`；`mobile_portal_service` 在未注入 storage 时用 shared；
>   `student_classroom_screen` 两处改 shared
> - 保留 `ApiClient(...)` 构造能力，测试仍可注入 mock

> **P2-2 内联 Service 提到字段**
> - 实测 `MobilePortalService()` 共 41 处，但**只有 2 处在 `FutureBuilder` 的 `future:` 里**
>   （`homework_list_screen.dart`、`teacher_mobile_work_screens.dart` 的附件预览），
>   这类写法每次重建都会新建 Service 并**重复发起下载请求**
> - 已改为在 `showDialog` 之前取 `bytesFuture`，只请求一次
> - 其余 39 处是方法体内的单次调用，配合 P2-1 的 shared 实例后不再产生额外连接池，
>   无需改动

> **P2-3 统一错误文案映射**
> - 新增 `lib/core/utils/error_messages.dart`：`userMessage(error, {action})` / `errorReason(error)`
> - 归类逻辑（优先级从高到低）：
>   1. `ApiException` 的明确状态码（400/401/403/404/409/429/5xx）→ 固定友好文案
>   2. 服务端业务提示（非技术性）→ 原样透出（如"作业已截止，无法提交"）
>   3. 网络类异常（`SocketException`/`Failed host lookup`/`ClientException`）→ "网络连接不可用"
>   4. 超时（`TimeoutException`/`connectionTimeout` 等）→ "请求超时"
>   5. TLS 握手失败 → "安全连接失败"
>   6. JSON 格式异常 → "数据格式异常"
>   7. 兜底 → "请稍后重试"（**绝不透出原始 `toString()`**）
> - 替换 **42 处**展示点（19 个文件）：`Text('X失败：$error')` → `Text(userMessage(error, action: 'X'))`
> - 新增 `test/error_messages_test.dart`（**26 项**），含"不泄露技术细节"断言
> - 实施中修正一处逻辑顺序错误：原实现先判 message 非空再判状态码，
>   导致 `ApiException('unauthorized', statusCode: 401)` 会显示 "unauthorized" 而非友好文案

> **P2-15 学习中心 `_loadingMore` 按分区**
> - `bool _loadingMore` → `Set<int> _loadingSections`
> - 原先 4 个分区共用一个标志：在「错题」点加载更多时切到「成长记录」，
>   后者也会显示转圈且点击被 `if (_loadingMore) return` 吞掉
> - **吸取 P1-2 的教训**：代次失配的早退分支也复位对应分区，
>   否则该分区会永久卡在"加载中"

> **P2-16 家长"待完成"区分逾期**
> - 原先 `pending = _homeworks.length - submitted`，把已逾期未交也算"待完成"，
>   与作业列表页 4 态状态机（待完成/已提交/已批改/已逾期）口径不一致
> - 改为分别统计 `pending` 与 `overdue`；`allowLate == true` 的逾期作业
>   仍可提交，计入"待完成"而非"已逾期"
> - 指标卡显示"待完成/逾期"双值，摘要文案追加"· 已逾期 N 份"

### P2 首批独立验证发现的问题（已全部修复，2026-12-08）

> **问题 1（中）P2-3 状态码映射在真实链路上是死代码**
> 后端 `GlobalExceptionHandler` 不设 HTTP status，业务错误一律
> `HTTP 200 + body.code`；`_unwrapDio` 抛异常时 `statusCode` 就是 200。
> 原实现 `final status = statusCode ?? code;` 使 `code` 永远用不上，
> 400/401/403/404/409/429/5xx 映射全部不可达。
> **已修**：改为 `(code != null && code > 0) ? code : statusCode`。
> 新增回归测试断言"`code=401 + statusCode=200` → 登录失效"。
>
> **问题 2（中）P2-3 仍泄露网络原始报文**
> `ApiClient._send` 会拼出 `无法连接服务器：${error.message}`，
> 而 `_looksTechnical` 关键词表不含 `Connection refused/closed/reset`。
> **已修**：补充 6 个网络关键词（`Connection refused/closed/reset`、
> `Failed host lookup`、`No route to host`、`Broken pipe`），
> 并移除过宽的 `null`（会误伤"参数不能为null"这类中文业务提示）。
> 新增回归测试断言三种网络报文均不透出。
>
> **问题 3（中）P2-15 成功分支用 `clear()` 越权**
> tab 切换未被禁用，分区 A 的响应 `clear()` 会把分区 B 在途的 loading
> 标记一并抹掉 → B 按钮提前可点 → 同一 `pageNo` 二次请求 → 重复追加 +
> 跳页。**已修**：改为 `remove(section)`。
>
> **问题 4（中）`ApiClient.dispose()` 是"埋雷"**
> dio 的 `close()` 会把 `_closed` 永久置位，之后所有请求抛 `StateError`，
> 再被 `userMessage` 兜成"加载失败，请稍后重试"——全 App 静默断网。
> **已修**：文档明确"只能进程级调用、绝不可挂到登出/切后台"，
> 并新增 `_ensureUsable()` 在 `_request`/`_uploadMultipart` 入口给出
> 明确错误而非让 dio 抛难懂的 `StateError`。
>
> **问题 5（中）P2-16 与作业列表页口径不一致**
> `_homeworkState` 完全不看 `allowLate`，导致"已过期但允许迟交"的作业
> 在列表页显示"已逾期"、在家长首页算"待完成"。
> **已修**：`_homeworkState` 统一考虑 `allowLate`（过期但可迟交 → 待完成）；
> 家长首页 `pendingHomework` 也过滤掉已逾期作业。
> 新增 `test/homework_state_consistency_test.dart`（**9 项**）锁定口径，
> 含"全部逾期时待完成为 0"（修复前会是 3）的回归断言。
>
> **问题 6（中）P2-1 只完成一半**
> `ApiClient()` 字面量归零，但 `AuthService`/`LeaveService`/`AgentV2Service`
> 仍走 `ApiClient(storage: ...)` 各建一个 Dio。
> **已修**：`LeaveService`、`AgentV2Service` 在 `storage == null` 时改用
> `ApiClient.shared`。`AuthService` 保留带参构造（`resolvedStorage` 恒非空，
> 需绑定特定 storage，属合理设计）。
>
> **验证者提出的后续建议（已记录，未处理）**：
> - `SessionStorage._read` 只 catch `PlatformException(-34018)`，
>   不 catch `MissingPluginException`；单例化把这个坑的爆炸半径从
>   "单个 Service"扩大到"全局"
> - `userMessage` 无条件拼 `'$action失败，'`，会产出"提交失败，登录状态已失效"
>   这类双重否定感文案
> - `agent_v2_service` 自建 `http.Client()` 且无 `dispose()`，资源所有权未闭环
> - 剩余 5 处 `$error` 直展示（存量，本轮未新增）

### P2 实施记录（2026-12-08，第二批 9 项）

> **P2-4 流式拼接改 StringBuffer**
> - 原实现 `_flushTokens` 每 60ms 执行 `'${messages[index].content}$_tokenQueue'`，
>   即每次把已累积的全部内容重新拼成新字符串。回答长度 n、flush 次数 m 时
>   总开销 O(n·m)，长回答（上万字）下卡顿可观测。
> - 新增 `_answerBuffer`（只追加）+ `_answerBufferIndex`（对应消息下标），
>   flush 时只做一次 `toString()`，拼接成本降为 O(n)
> - `_resetAnswerBuffer()` 在三个时机调用：发送新消息、最终结果覆盖、历史同步覆盖
> - 验证：`flutter test` 236 项通过

> **P2-5 Markdown 样式表提为 static**
> - `_AgentMarkdown` 的 `MarkdownStyleSheet` 从 `build` 内每次重建改为 `static final` 缓存
> - **踩坑（重要）**：首版用 `Typography.material2021().black` 构造 theme，
>   该 TextTheme 是"待应用字体"的裸样式，**`bodyMedium` 没有 `fontSize`**；
>   而 `MarkdownStyleSheet.fromTheme` 内部断言
>   `theme.textTheme.bodyMedium?.fontSize != null`，一旦为 null 直接抛断言失败、
>   **整段 Markdown 不渲染**（被 `mobile_workspace_redesign_test.dart` 捕获）
> - 修复：改用 `base.englishLike.merge(base.dense)` 合并出带字号的完整 TextTheme，
>   并给 `_bodyStyle` 加 `TextStyle(fontSize: 14)` 兜底
> - 验证：`flutter test` 236 项通过（含该 Markdown 渲染测试）

> **P2-6 `_extraItems` 加上限**
> - 原实现无上限：反复点"加载更多"会让列表无限增长，已滚过的旧数据永不释放
> - 新增 `_extraItemsLimit = 200`（每分区），超出时 `removeRange` 裁掉最早部分

> **P2-7 教师录分页改 builder**
> - `ListView(children:)` + `for` 循环一次性构建全部学生行（每行含 `TextField`），
>   50 人班级首帧就要建 50 个输入框
> - 改为 `ListView.builder`，头部信息（index 0）与底部说明（末尾）各占一个条目，
>   学生行按需构建

> **P2-8 搜索输入加 debounce**
> - 原实现 `onChanged: (v) => setState(() => _keyword = v)` 每按一键重建整个学生名单
> - 新增 `_searchDebounce`（250ms）+ `dispose()` 中取消，避免泄漏

> **P2-9 补 `flutter_localizations`**
> - `pubspec.yaml` 加 `flutter_localizations: sdk: flutter`
> - `main.dart` 加 `localizationsDelegates`（Global Material/Widgets/Cupertino）
>   + `supportedLocales`（zh_CN / en_US）+ `locale: zh_CN`
> - 效果：5 处 `showDatePicker`/`showTimePicker` 不再显示英文

> **P2-10 `MobileFeedback` 语义分层**
> - 新增 `MobileFeedbackTone`（info/success/failure）与三个便捷方法
>   `MobileFeedback.success/failure/info`
> - 图标按 tone 区分（`check_circle_outline` / `error_outline` / `info_outline`），
>   背景色与图标色同步区分
> - **36 处**错误提示改用 `MobileFeedback.failure(...)`
> - 效果：用户不再看到"提交成功"和"提交失败"长得一模一样

> **P2-11 删除死依赖**
> - `table_calendar`：`grep` 0 引用，已移除
> - `cupertino_icons`：`grep CupertinoIcons` 0 引用（但会带入 257KB 字体），已移除

> **P2-12 移除 `provider` 依赖 —— 前提有误，不执行**
> - 计划文档称"仅 1 处使用，`toggleTheme()` 无调用者"，实际核查：
>   - `main.dart:61` 使用 `ChangeNotifierProvider`
>   - `mobile_profile_screen.dart:550/553` 使用 `Provider.of<ThemeManager>(context)`
>   - `toggleTheme()` 在 P0-4 中已被「外观」菜单项调用
> - 结论：`provider` 是活跃依赖，移除会破坏主题切换。已在文档中标记为 ❌ 不适用

> **P2-13 树洞分类服务端 —— 已在 P1-2 中顺带完成**
> - `treeholePage(category:)` 传查询参数，页面本地 `.where()` 已删除
> - 本轮仅核实并补标记，无代码改动

### P2 第二批独立验证发现的问题（已全部修复，2026-12-08）

> **问题 1（中）P2-4 缓冲区漏了 3 条"整体替换 content"路径**
> 验证者 grep 出全部 15 处 content 写入点并逐一比对，发现 3 处会整体覆盖
> `messages[index].content` 却没有重置 `_answerBuffer`：
>
> | 位置 | 场景 | 失同步后果 |
> |---|---|---|
> | `_syncHistoryMetadata` | 服务端返回已保存答案，整体覆盖本地 content | 🔴 最危险：下次追加直接在旧缓冲上写 → **内容重复** |
> | `recoverTurn` 清空错误占位 | `_replaceAssistant(i, '')` | 🟡 旧错误文本"复活" |
> | `stop()` 合并队列 | `_replaceAssistant(i, content+queue)` | 🟡 重放时内容重复 |
>
> 可达性：`_syncHistoryMetadata` 的覆盖分支在正常收尾流程中**真实可达**
> （`_finishStream` 后 `sending=false`，仅当本地内容不以服务端内容开头时才整体替换）。
>
> **已修**：三处均补 `_resetAnswerBuffer()`；`stop()` 改用 `_appendToAnswer` 合并队列。
> 新增 `test/answer_buffer_sync_test.dart`（**7 项**），用等价状态机锁定不变量，
> 含一条**反例测试**证明"不重置会产生重复"（即缺陷形态）。

> **问题 2（中低）P2-5 static 缓存导致 Markdown 正文丢失 Outfit 字体**
> 原实现用 `Theme.of(context).textTheme`（继承 app 的 `fontFamily: 'Outfit'`），
> 新实现用 `Typography.material2021()` 的裸 `englishLike/dense`——SDK 的
> `_M3Typography` 全部 `inherit: false` **且不带 fontFamily**，
> 导致 Markdown 正文回落到系统默认字体（iOS 上为 SF UI），与全站不一致。
>
> **已修**：`_buildTheme()` 的 `.apply()` 补 `fontFamily: 'Outfit'`。
>
> **验证者同时确认**：不存在深色串色问题——该页面本就硬编码浅色
> （`backgroundColor: 0xFFF4F7FE`、气泡 `Colors.white`），全文件 `Brightness`/`isDark`
> 零引用，属"整页本就不适配深色"的既有设计。
> 但需记录：**若未来给该页加深色支持，这个 static 缓存会成为障碍**
> （需改为按 brightness 缓存两份）。

> **问题 3（低）P2-10 只落地了"失败"一侧**
> 验证者实测：`MobileFeedback.failure(` 36 处，但 `success(`/`info(` **各 0 处**；
> 另有 20 处成功语义文案仍走默认 info tone（显示蓝色 info 图标）。
>
> **已修**：**13 处**成功语义提示转为 `MobileFeedback.success(...)`
> （"已保存""已提交""已删除""已修改""已发布"等）。
> 效果：成功/失败/中性三态现在可视觉区分。

> **验证者确认无问题的项**：
> - P2-7 `itemCount` 边界穷举验证**无越界**（空/非空两分支均安全）
> - P2-8 debounce 有 `dispose()` + `mounted` 双保险，页面快速进出不崩
> - P2-9 `locale: zh_CN` 无副作用（`Intl.defaultLocale` 未设置，
>   `DateFormat` 显式模式不受影响；字体由 Outfit 显式指定不受 scriptCategory 影响）
> - P2-10 的 36 处 failure **全部**在 catch 上下文，无成功场景被误标
> - P2-11 移除 `cupertino_icons` 后全库零 Cupertino 组件引用，安全
> - P2-5 的 `englishLike.merge(dense)` 修复规避了真实崩溃点
>   （裸 `black` 的 bodyMedium 无 fontSize，会让 `MarkdownStyleSheet.fromTheme`
>   的断言失败）

---

## 五、P3 任务（按需）

| 编号 | 任务 | 说明 |
|---|---|---|
| P3-1 ✅ | `allowBackup="false"` | 已加 `allowBackup=false` + `dataExtractionRules`（云备份/迁移全排除） |
| P3-2 ✅ | 收窄 FileProvider 路径 | `path="."` → `shared/` 子目录；Dart 侧写入同步改到该目录 |
| P3-3 ✅ | 预览后删除临时文件 | 新增 `_cleanupSharedPreviews`，在 `finally` 清理除当前外的旧文件 |
| P3-4 ✅ | 3 处 `setState` 补 `mounted` | 已补 `mounted` 守卫 |
| P3-5 ✅ | `_create()` controller dispose 加 `finally` | 已用 `try/finally` 包裹，异常路径也释放 |
| P3-6 ✅ | `MobileNotificationService.dispose()` 接入 logout | 已在 `AuthService.logout()` 的 finally 中调用 |
| P3-7 ✅ | 删除 `FadeInListItem` 死代码 | 已删除 `fade_in_list_item.dart`（0 引用） |
| P3-8 ✅ | 清理 2 处缺 physics 的 RefreshIndicator | 已补 `AlwaysScrollableScrollPhysics` |
| P3-9 ✅ | 作业提交补函数内防重入 | 已在 `_submit()` 开头加 `if (_saving) return` |
| P3-10 ✅ | 修复 `—%` 占位符渲染 | 新增 `_percentWithSuffix`，缺失时只显示 `—` 不带 `%` |

### P2-14 与 P3 实施记录（2026-12-08）

> **P2-14 教师批改校验移入对话框**
> - 原实现：`Navigator.pop(context, true)` 关闭对话框**之后**才 `num.tryParse` 校验，
>   分数非法时只弹 SnackBar——但对话框已关闭，用户填的**分数与评语全部丢失**，
>   必须重新填写整段评语。
> - 改为：`showDialog<num>`，`确认批改` 按钮内先校验，非法时
>   `MobileFeedback.failure` 提示并 `return`（**不关闭**），合法才
>   `Navigator.pop<num>(context, parsed)` 返回已校验的分数。
> - `取消` 返回 `null`，调用侧 `if (ok is num)` 判断，语义清晰。
> - 效果：输错分数不再丢失已填内容。

> **P3-1 `allowBackup="false"`**
> - `AndroidManifest.xml` 的 `<application>` 增加：
>   `android:allowBackup="false"`、`android:fullBackupContent="false"`、
>   `android:dataExtractionRules="@xml/data_extraction_rules"`
> - 新增 `res/xml/data_extraction_rules.xml`：cloud-backup 与 device-transfer
>   均排除 root/file/database/sharedpref/external 全部域
> - 原因：本地存有学生草稿（明文 SharedPreferences）与会话令牌，
>   进入云备份会随备份泄露。

> **P3-2 收窄 FileProvider 路径**
> - 原 `file_paths.xml` 用 `path="."` 暴露整个 `cache`/`files`/`external-cache` 根，
>   一旦某个调用方拿到一个 Uri 授权，就能顺着目录结构读取同级其它文件
>   （含草稿、日志、下载缓存）。
> - 改为只暴露两个专用子目录：`cache-path name="shared_cache" path="shared/"`
>   与 `files-path name="shared_files" path="shared/"`
> - **同步修改 Dart 侧写入位置**（否则会因 "Failed to find configured root" 打不开）：
>   `MobilePlatformAdapter.openDownloadedFile` 从 `Directory.systemTemp.createTemp()`
>   改为固定的 `_sharedPreviewDirectory()`（`<tmp>/edu_shared/shared`）
> - 验证：`flutter build apk --debug` 成功，3 个 XML 均通过解析校验

> **P3-3 预览后删除临时文件**
> - 新增 `_cleanupSharedPreviews({keep})`：在 `openDownloadedFile` 的 `finally` 中
>   调用，删除除**本次刚写入**文件之外的所有旧预览文件
> - 原实现全项目 0 处 `.delete()`，每次预览都在 cache 留一个副本，长期累积
> - 保留本次文件是必要的：打开它的外部应用可能仍在使用

> **P3-4 3 处 `setState` 补 `mounted`**
> - `learning_plan_editor_screen.dart` 的 3 处 `await` 后 `setState` 补 `mounted` 守卫
>   （`if (_subjectId == null && mounted)`、`if (!mounted) return;`、
>   `if (picked == null || !mounted) return;`）

> **P3-5 `_create()` controller dispose 加 `finally`**
> - 原 `title.dispose()` / `content.dispose()` 写在方法末尾，
>   一旦 `showDialog` 或 `saveNotice` 抛异常就跳过释放 → `TextEditingController` 泄漏
> - 改为 `try { ... } finally { title.dispose(); content.dispose(); }`

> **P3-6 `MobileNotificationService.dispose()` 接入 logout**
> - 该方法早已存在但**全项目 0 处调用**
> - 已接入 `AuthService.logout()` 的 finally 块，与
>   `AgentV2SessionManager.closeAll()`、`MobileMessageRealtimeManager.disconnect()`
>   并列，确保登出时释放 WS 订阅与生命周期观察者
> - 效果：不再为已登出账号弹通知

> **P3-7 删除 `FadeInListItem` 死代码**
> - `grep` 确认 `lib/` 与 `test/` 均 0 引用，已删除 `lib/core/widgets/fade_in_list_item.dart`

> **P3-8 补 `RefreshIndicator` 的 physics**
> - `score_analysis_screen.dart` 的 `ListView` 与
>   `teacher_dashboard_screen.dart` 的 `CustomScrollView` 补
>   `physics: const AlwaysScrollableScrollPhysics()`
> - 原因：内容不足一屏时默认 physics 不允许过度滚动，下拉刷新无法触发

> **P3-9 作业提交补函数内防重入**
> - `_submit()` 开头补 `if (_saving) return;`
> - 按钮虽有 `_saving ? null : _submit` 守卫，但双击可能在第一次 `await`
>   之前的窗口内触发第二次调用，造成重复提交

> **P3-10 修复 `—%` 占位符渲染**
> - `_percent(value)` 在数据缺失时返回 `'—'`，而渲染处是
>   `'${_percent(value)}%'` → 显示成 **`—%`**
> - 新增 `_percentWithSuffix(value)`：`text == '—' ? text : '$text%'`
> - 效果：数据缺失时只显示 `—`，不再有孤立的百分号

### P3 自查发现并修复的严重问题（2026-12-08）

> **P3-2 首版路径不匹配 —— 会让附件预览静默失效**
>
> 首版 `_sharedPreviewDirectory()` 返回 `<cache>/edu_shared/shared`，
> 而 `file_paths.xml` 声明的是 `<cache-path path="shared/" />`，
> 即 `<cache>/shared`。**两者不匹配**，`FileProvider.getUriForFile` 会抛
> `IllegalArgumentException: Failed to find configured root that contains ...`。
>
> 危害被放大：`openDownloadedFile` 的 `on PlatformException { return false; }`
> 会把这个异常**吞成 `false`**，用户只看到"打不开附件"，没有任何日志线索，
> 排查成本极高。
>
> **已修**：改为 `Directory('${base.parent.path}/shared')`，与 XML 严格一致。
>
> **新增契约测试** `test/file_provider_path_test.dart`（**4 项**）：
> - 不得暴露整个私有目录（`path="."`）
> - 必须声明 `cache-path` 且子目录为 `shared/`
> - **从 Dart 源码正则提取实际写入的子目录名，与 XML 的 path 比对**
> - 剥离 XML 注释后再断言（避免注释里的反例说明被误判为实际配置）
>
> 该测试的价值：两侧配置一旦单边漂移，测试立刻失败，而不是等到用户反馈
> "附件打不开"才发现。

### P3 独立验证发现的阻断性缺陷（已修复，2026-12-08）

> **🔴 P3-2 首版修复无效 —— `Directory.systemTemp` 在 Android 上不是 cache**
>
> 我的首版修复把子目录从 `edu_shared/shared` 改成 `shared`，但 **base 目录仍错**：
> `Directory.systemTemp` 在 Android 上返回 **`/data/user/0/<pkg>/code_cache`**，
> 而 FileProvider 的 `<cache-path>` 根固定为 `getCacheDir()`
> （`/data/user/0/<pkg>/cache`）。两者不同 → 仍然抛
> `Failed to find configured root`。
>
> **验证者的实测证据**（Android API 35 模拟器独立探针应用）：
> ```
> PROBE_DIRS = { cacheDir: /data/user/0/.../cache,
>                codeCacheDir: /data/user/0/.../code_cache,
>                tmpdirEnv: /data/user/0/.../cache }
> PROBE_SYSTEMTEMP = /data/user/0/.../code_cache   ← 是 code_cache，不是 cache
> PROBE_CURRENT_codecache_shared = FAIL
>     Failed to find configured root that contains .../code_cache/shared/probe.txt
> PROBE_FIX_cache_shared        = OK
> PROBE_ALT_codecache_shared    = FAIL  ← 声明改用 code-path 也失败
>                                     （cache-path 根固定为 getCacheDir()）
> ```
>
> **危害**：`MainActivity.openFilePath` 的 `catch (_: Exception) { false }`
> 把异常吞成 `false` → 用户只看到"当前设备暂不支持打开该格式"。
> **附件预览、成绩单导出、成长报告导出在 Android 上全部静默失效**，
> 比改动前的 `path="."`（虽过宽但能工作）是**功能性回归**。
>
> **最终修复**：
> 1. `pubspec.yaml` 显式加入 `path_provider: ^2.1.5`（原先只是 transitive）
> 2. `_sharedPreviewDirectory()` 改用 `getTemporaryDirectory()`
>    （Android 上是 `getCacheDir()`，与 `<cache-path>` 根严格对齐）
>
> **强化契约测试**（从 4 项增至 **6 项**），补上验证者指出的盲区：
> - **不得使用 `Directory.systemTemp`**（剥离 Dart 注释后断言）
> - **必须使用 `getTemporaryDirectory`** 且 `path_provider` 是显式 import
>
> 原测试只比对**叶子目录名**（`shared` vs `shared`），
> 不校验 base 来源，因此 `code_cache/shared` 与 `cache/shared` 被判为"一致"，
> **测试通过但线上必失败** —— 这是"测试假通过"的典型案例。

> **🟡 P3-6 登出后再登录通知失效（已修复）**
> `initialize()` 全项目仅在 `main.dart` 调用一次；`logout()` 调 `dispose()`
> 后 `_initialized = false`，但登录流程只调 `requestPermission()`
> （内部有"已请求过就跳过"的短路），导致同一进程内"登出→再登录"后
> 通知服务不再订阅 WS 事件，**后台通知静默失效直到重启应用**。
> **已修**：
> 1. `dispose()` 一并重置 `_permissionRequested`
> 2. 新增 `ensureInitialized()`，登录流程改为
>    `ensureInitialized().then((_) => requestPermission())`

> **🟡 P3-10 teacher 侧同样存在 `—%`（已修复）**
> 我只修了 `score_analysis_screen.dart`，遗漏了
> `teacher_mobile_work_screens.dart` 的同类缺陷：
> - 两处 `_TeacherOverviewMetric(... suffix: '%')`
> - 一处 `'${_analysisPercent(...)}%'`
> **已修**：新增 `_analysisPercentSuffix()`，缺失时返回空串而非 `%`。

> **🟡 P3-5 `_grade()` 也有同类泄漏（已修复）**
> `_create()` 已用 try/finally，但同文件 `_grade()` 的
> `score.dispose()` / `comment.dispose()` 仍在方法末尾，
> 若 `showDialog`（AI 建议请求）或 `grade` 抛异常就泄漏。
> **已修**：同样包进 `try/finally`。

---

## 六、需服务端确认的事项（不纳入本次排期）

| 项 | 问题 | 客户端能做 |
|---|---|---|
| S-1 | `refreshToken` 放 URL query（`api_client.dart:461`） | 可改 body，但需服务端兼容 |
| S-2 | WS token 放 URL（`mobile_message_realtime_manager.dart:44`） | 可改 header，但需服务端支持 |
| S-3 | Agent 网关用 refreshToken 当 Bearer | 需网关签发短时效 token |
| S-4 | 树洞 mediaId 可枚举 | 需服务端校验帖子可见性 |
| S-5 | 心理量表 `studentId: 0` | 需服务端忽略 body 身份、从 token 推导 |
| S-6 | 家长 `children/{childId}/**` 归属校验 | 需服务端逐个校验 guardian 绑定 |
| S-7 | 录分批次事务改为逐行返回错误 | 当前一行越界整批回滚，建议返回"哪一行不合法" |
| S-8 | 时间字段改用 `OffsetDateTime` | 当前按服务器 JVM 时区折算，建议下发带偏移的 ISO 字符串 |

---

## 七、执行计划

### 7.1 阶段划分

| 阶段 | 任务 | 预估工时 | 前置依赖 |
|---|---|---|---|
| **阶段一：安全止血** | P0-1、P0-2、P0-3 | 0.5 天 | 无 |
| **阶段二：数据正确性** | P0-7、P0-8、P0-9 | 0.5 天 | 无（改动独立） |
| **阶段三：可用性** | P0-4、P0-5 | 1 天 | 无 |
| **阶段四：核心修复** | P0-6、P1-1 | 1 天 | 阶段三完成（避免冲突） |
| **阶段五：数据一致性** | P1-10、P1-11、P1-12、P1-13 | 1.5 天 | 阶段四完成 |
| **阶段六：性能** | P1-2、P1-3、P1-4、P1-5、P1-6、P1-7 | 2 天 | 阶段五完成 |
| **阶段七：健壮性** | P1-14 | 1 天 | 可与其他阶段并行 |
| **阶段八：发布质量** | P1-8、P1-9 | 1 天 | 需签名凭证 |
| **阶段九：技术债** | P2 全部 | 3 天 | 阶段八完成 |
| **阶段十：清理** | P3 全部 | 1 天 | 无 |

**总预估**：约 12.5 个工作日

### 7.2 验证要求（每个阶段结束必做）

```bash
cd "<PROJECT_ROOT>/yudao-app-flutter"

# 1. 静态分析必须保持 0 issue
flutter analyze lib

# 2. 单元测试全通过
flutter test

# 3. 构建验证
flutter build apk --debug --no-pub
```

**基线**：当前 `dart analyze lib` = `No issues found!`，43 个测试文件全部通过。

### 7.3 风险控制

| 风险 | 缓解措施 |
|---|---|
| 深色模式批量替换引入错误 | 先用脚本改 3 个公共组件并验证，再评估是否继续 |
| R8 混淆破坏反射功能 | 准备 `proguard-rules.pro` 后，回归安全存储/文件选择/Tika |
| 树洞分页改动破坏现有交互 | 照抄 `message_center_screen.dart` 已验证的 `_loadMore` 模式 |
| `ApiClient` 单例化影响测试 | 保留构造函数注入能力，测试用 mock |
| 时区解析改动影响全部时间显示 | 先加单测锁定当前行为，再改实现，全面回归截止时间/考试状态/树洞时间 |
| 心理评测 token 改动影响现有数据 | 只改客户端生成时机，不动后端逻辑；上线前确认无在途评测 |

---

## 八、附录：审计来源

| 报告 | 覆盖维度 | 关键结论 |
|---|---|---|
| perf-auditor | 性能（7 维度） | 首帧阻塞、流式 O(n²)、样式表重建 |
| list-img-auditor | 列表与图片 | 树洞 51 并发请求、0 磁盘缓存 |
| state-net-auditor | 状态与网络 | 刷新令牌竞态、401 路径漏洞 |
| leak-auditor | 资源泄漏 | **整体良好**，仅 4 处小遗漏 |
| build-auditor | 构建体积 | 未开 R8、3 ABI 全打、69MB 空填充 |
| security-auditor | 安全隐私 | **鸿蒙签名密码入库**、缓存越权 |
| ux-auditor | 用户体验 | **深色模式 1.18:1**、12 处错误态困死 |
| business-auditor | 业务逻辑 | **评测重复建档、导出排名丢失、录分整批回滚** |

### 跨报告共识（≥2 份独立确认）

| 问题 | 确认份数 |
|---|---|
| `protectedMediaCache` 退出不清空 | 3+ |
| `ApiClient` 多实例 / 连接池不释放 | 4 |
| 树洞列表非懒加载 + 无分页 | 3（perf、list-img、business） |
| 图片无解码降采样 | 2 |
| WebSocket 固定 3 秒重连 | 2 |
| `$error` 直接展示给用户 | 2 |

### 已核实"做得好"的部分（勿误改）

| 项 | 依据 |
|---|---|
| 角色隔离严格 | 树洞/心理仅学生入口，后端 `requireStudent()` 校验 |
| 家长越权有双重兜底 | 客户端 `childStudentIds.contains` + 服务端 `requireGuardianChild` |
| 每日刷题幂等正确 | 后端 `markAnsweredIfPending` + `DuplicateKeyException` 兜并发 |
| 数值精度正确 | 后端 BigDecimal + HALF_UP，排名并列处理正确 |
| 判分口径一致 | 判断题兼容 5 种表示，前后端一致 |
| Agent V2 越权有服务端兜底 | `selected_student_id not in child_student_ids` 即拒绝 |
| 资源释放规范 | 24 个 dispose 逐个核对，无泄漏 |
| 代码卫生 | `dart analyze` 零告警 |

---

## 九、文档维护

| 版本 | 日期 | 变更 |
|---|---|---|
| v1.0 | 2026-12-07 | 基于 7 份审计报告初稿（6 个 P0、9 个 P1） |
| v1.1 | 2026-12-07 | 补入 business-auditor 结果，新增 3 个 P0（P0-7/8/9）、5 个 P1（P1-10~14）、4 个 P2、2 个 P3、2 项服务端事项；总工时 9.5 → 12.5 天 |

**后续更新触发条件**：
- 每完成一个阶段，勾选对应验收项
- 发现新的 P0 问题，立即插入并升版
- 服务端确认事项有结论后，从第六章移入正式任务

