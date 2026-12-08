# 智慧教育移动端优化改造 · 阶段总结报告

> 报告版本：v1.0（收尾交付）
> 报告日期：2026-12-08
> 被测对象：`yudao-app-flutter/`（80 个 Dart 文件）
> 关联文档：[mobile-optimization-plan.md](mobile-optimization-plan.md) v4.0
> 覆盖范围：P0 / P1 / P2 / P3 全部 47 项 + P1-14 硬转型清理（六批）

---

## 一、总体结论

**计划内 47 项任务全部完成（P2-12 经核查不适用）。测试从 122 项增长到 288 项，全部通过；静态分析零问题。**

| 指标 | 起始 | 最终 | 变化 |
|---|---|---|---|
| 静态分析（lib / test） | 0 issue | **0 issue** | 保持 |
| 单元测试 | 122 | **288** | **+166** |
| 测试文件 | 39 | **42** | +3 |
| 非空硬转型（4 类） | 146 | **57** | **-61%** |
| `json_safe` 调用点 | 6 | **178** | +2867% |
| APK 体积（arm64 release） | 73 MB | **22.9 MB** | **-69%** |
| Dart 明文路径 | 77 | **0** | -100% |

---

## 二、任务完成矩阵

| 优先级 | 总数 | 完成 | 不适用 | 完成率 |
|---|---|---|---|---|
| **P0 安全与正确性** | 9 | **9** | 0 | 100% |
| **P1 可用性与性能** | 14 | **14** | 0 | 100% |
| **P2 架构收敛** | 16 | **14** | 1（P2-12） | 93% |
| **P3 细节与加固** | 10 | **10** | 0 | 100% |
| **合计** | **49** | **47** | 1 | **98%** |

> **P2-12 不适用说明**：计划文档称"移除 `provider` 依赖，仅 1 处使用"。
> 实际核查发现 `main.dart:61` 使用 `ChangeNotifierProvider`、
> `mobile_profile_screen.dart:550/553` 使用 `Provider.of<ThemeManager>`，
> 且 `toggleTheme()` 已被 P0-4 的「外观」菜单调用。**`provider` 是活跃依赖，移除会破坏主题切换**。

---

## 三、各阶段成果

### 3.1 P0 安全与正确性（9/9）

| 编号 | 内容 | 关键收益 |
|---|---|---|
| P0-1 | HarmonyOS 签名凭证脱敏 | 6 个凭证字段清空为占位符 + `gen-signing.sh` 从环境变量注入 |
| P0-2 | `.gitignore` 补充密钥文件 | `*.p12` / `*.cer` / `*.p7b` / `*.keystore` / `*.jks` |
| P0-3 | 受保护媒体缓存隔离 | `setProtectedMediaOwner()`，登出时清空，防换账号命中上一位用户缓存 |
| P0-4 | 深色模式对比度 | 45 处 `MobilePalette.canvas` 背景 + 组件主题化，6 项 WCAG 对比度测试 |
| P0-5 | 错误态补 `onRetry` | 新增 `WorkspaceEmpty.error`，AST 扫描确认 6 处真实缺口 |
| P0-6 | 心理测评提交幂等 | `submissionToken` 机制防重复提交 |
| P0-7 | 成绩排名字段 | `classRank`/`gradeRank` 等 4 字段补齐 |
| P0-8 | 录分满分兜底 | `_resolveFullScore(data)` 4 级回退 |
| P0-9 | 主题切换接线 | 「外观」菜单 → `ThemeManager.toggleTheme()` |

### 3.2 P1 可用性与性能（14/14）

| 编号 | 内容 | 关键收益 |
|---|---|---|
| P1-1 | Token 刷新去重 | `TokenRefresher` 单例 + `_running` 去重，防并发刷新 |
| P1-2 | 树洞分页 | `CustomScrollView` + `SliverList.separated`，400px 预取 |
| P1-3 | 验证码图片解码优化 | `cacheWidth` 按 DPR 缩放 |
| P1-4 | 树洞图片缓存 | 缩略图 + 大图 `cacheWidth` |
| P1-5 | 练习草稿过期 | 7 天有效期 |
| P1-6 | 家长「最近考试」排序 | 按 `examStartDate` 降序（后端按 id 降序会取到补录的旧考试） |
| P1-7 | 会话存储缓存 | 静态 `_cache` + `clearCacheForTest()` |
| P1-8 | ProGuard 规则 | 90 行，keep Flutter/业务/Tika/SecureStorage |
| P1-9 | ABI 过滤 | **踩坑：`defaultConfig` 的 `abiFilters` 是死代码**，改 buildType 级 |
| P1-10 | 消息实时断连重连 | 指数退避 3/6/12/24/48/60s + 生命周期感知 |
| P1-11 | 消息刷新节流 | 500ms 前导 + 尾随 |
| P1-12 | 草稿冲突策略 | 服务端优先 + 时间戳比较（避免误丢用户新编辑） |
| P1-13 | 服务端时间语义 | **拒绝加 +8h 偏移**（会让逾期作业显示为未逾期），改 `serverWallClock` 仅用于展示 |
| P1-14 | 安全 JSON 取值层 | `json_safe.dart` 13 函数，硬转型 146→57 |

### 3.3 P2 架构收敛（14/15）

| 编号 | 内容 |
|---|---|
| P2-1 | `ApiClient` 单例 + `dispose()` + 误用防护 |
| P2-2 | `FutureBuilder` 内 Service 提前取 Future |
| P2-3 | 统一错误文案（42 处替换） |
| P2-4 | 流式拼接改 `StringBuffer`（O(n·m)→O(n)） |
| P2-5 | Markdown 样式表 static 缓存 |
| P2-6 | `_extraItems` 上限 200/分区 |
| P2-7 | 录分页改 `ListView.builder` |
| P2-8 | 搜索 250ms 防抖 |
| P2-9 | 补 `flutter_localizations` |
| P2-10 | `MobileFeedback` 语义分层（36 失败 + 13 成功） |
| P2-11 | 删除死依赖（`table_calendar`、`cupertino_icons`） |
| P2-13 | 树洞分类服务端（P1-2 顺带完成） |
| P2-14 | 批改校验移入对话框 |
| P2-15 | 学习中心 `_loadingSections` 按分区 |
| P2-16 | 家长「待完成」区分逾期 |

### 3.4 P3 细节与加固（10/10）

| 编号 | 内容 |
|---|---|
| P3-1 | `allowBackup="false"` + `dataExtractionRules` |
| P3-2 | FileProvider 收窄到 `shared/` 子目录 |
| P3-3 | 预览后清理临时文件 |
| P3-4 | 3 处 `setState` 补 `mounted` |
| P3-5 | controller `try/finally` |
| P3-6 | 通知服务 `dispose()` 接入 logout + `ensureInitialized()` |
| P3-7 | 删除 `FadeInListItem` 死代码 |
| P3-8 | 2 处 `RefreshIndicator` 补 physics |
| P3-9 | 作业提交防重入 |
| P3-10 | 修复 `—%` 占位符 |

---

## 四、测试演进

| 阶段 | 测试数 | 增量 | 新增内容 |
|---|---|---|---|
| P0 首轮 | 122 | 原有 | — |
| P0 二轮 | 128 | +6 | 深色对比度 |
| P1 首轮 | 138 | +10 | TokenRefresher |
| P1 二轮 | 138 | 0 | 构建配置（无单测） |
| P1 三轮 | 154 | +16 | 时区语义 10 + 树洞分页 6 |
| P1 四轮 | 199 | +45 | JSON 安全 36 + 草稿冲突 9 |
| P2 首轮 | 236 | +37 | 错误文案 28 + 作业状态 9 |
| P2 二轮 | 243 | +7 | 流式缓冲区 |
| P2 收尾 + P3 | 249 | +6 | FileProvider 契约 |
| P1-14 第二批 | 271 | +22 | 模型解析容错 |
| P1-14 第三批 | 284 | +13 | 转型语义 |
| P1-14 第四批 | 288 | +4 | 可观测性契约 |
| P1-14 第五/六批 | 288 | 0 | 纯核查修复 |
| **合计** | **288** | **+166** | |

---

## 五、关键缺陷与修复（按严重程度）

### 5.1 阻断级（会导致功能完全失效）

| # | 缺陷 | 发现方式 | 影响 |
|---|---|---|---|
| 1 | **`Directory.systemTemp` 在 Android 上是 `code_cache` 而非 `cache`** | 验证者用 Android 模拟器 + 独立探针应用实测 | FileProvider 找不到根 → **附件预览/成绩单导出/成长报告导出全部静默失效** |
| 2 | **`jsonAsList` 收紧到 `on Exception` 让单题容错完全失效** | 验证者实测真实 `ExamPractice.fromJson` | 一道题缺字段 → **整页练习打不开** |
| 3 | **`defaultConfig` 的 `abiFilters` 是死代码** | 实测 AGP 行为 | 混合 ABI APK → 32 位设备**安装成功但崩溃** |
| 4 | **树洞分页 `_loadingMore` 在代次失配分支未复位** | 自查 + 状态机测试 | 分页**永久卡死** + 无限转圈 |
| 5 | **`flutter build apk --release` 从未成功** | 实测 | `integration_test` 插件缺失导致 release 构建失败 |

### 5.2 功能缺陷

| # | 缺陷 | 影响 |
|---|---|---|
| 6 | `deadline ?? 0` 让练习**永远无法提交** | 不报错，只是按钮点不动 |
| 7 | `_homeworkState` 不看 `allowLate` | 家长与孩子看到的状态矛盾 |
| 8 | 家长「待完成」把逾期也算进去 | 数字虚高 |
| 9 | 批改校验在对话框关闭后 | 输错分数则评语全丢 |
| 10 | 草稿冲突策略过严 | 静默丢失用户新编辑 |
| 11 | 伪守卫 `(x as num?) != null` | 转型本身抛异常，守卫无效 |
| 12 | `DailyQuiz.items` 元素全非 Map | 静默丢失全部题目 |
| 13 | `dispose()` 是「埋雷」 | dio `close()` 不可逆，挂到登出会全 App 断网 |

### 5.3 可观测性问题

| # | 缺陷 | 影响 |
|---|---|---|
| 14 | `_future.ignore()` 吞异常 | 页面静默空白，零日志线索 |
| 15 | SnackBar 改固定文案丢 `$error` | 异常详情不可见 |
| 16 | 多处 catch 吞异常返回 `false` | 放大问题（如 FileProvider 失败） |

---

## 六、方法论沉淀（13 轮实践总结）

### 6.1 验证方法论

1. **独立验证者用「探针脚本 + 真实环境」才能发现的问题类型**：
   - 路径契约不匹配（`systemTemp` vs `getCacheDir`）
   - 异常捕获类型错误（`on Exception` 捕不住 `TypeError`）
   - 守卫有效性（`(x as num?) != null` 是伪守卫）
   - 这类问题**纯静态检查永远发现不了**

2. **累计发现 33+ 处实施者遗漏**，其中：
   - 假阳性测试 3 次（测试调用 `json_safe` 而非真实目标类）
   - 统计口径错误 2 次（重复计数可空变体）
   - 同方法体漏改 2 次（修了 `:530` 漏了 `:545`）

3. **契约测试的价值**：两侧配置一旦漂移，测试立即失败。本项目已有 3 组：
   - FileProvider 路径契约（6 项）
   - 可观测性契约（4 项，源码扫描式）
   - 作业状态口径一致性（9 项）

### 6.2 编码教训

| 教训 | 具体案例 |
|---|---|
| **兜底值要问「0 在这个字段上意味着什么」** | `deadline ?? 0` = 1970 = 永远过期 |
| **「有守卫」≠「守卫有效」** | `(x as num?) != null` 转型就抛异常 |
| **收紧异常捕获前先确认 mapper 已安全化** | `on Exception` + 硬转型 mapper = 容错失效 |
| **「提供了能力」≠「能力被使用」** | `dispose()` 写了但 0 调用 |
| **断言对象要覆盖缺陷的真实维度** | 只比叶子目录名，漏了 base 目录不同 |
| **测试必须调用真实目标类** | 「同构测试」是自我安慰 |
| **改前景色必须同时改背景色** | 只改文字颜色，深色对比度掉到 1.02:1 |
| **自动化能筛候选，不能下结论** | 36 个候选 30 个是误报 |

### 6.3 统计口径规范

**必须区分**：
- **非空硬转型**（`as num)`）—— 有风险
- **可空变体**（`as num?`）—— null 合法，风险低
- **守卫内转型**（`is List ? x as List : []`）—— 已判过类型，安全

混在一起统计会虚高指标，也无法指导修复优先级。

---

## 七、构建与发布

### 7.1 体积优化成果

```
flutter build apk --release \
  --target-platform=android-arm64 \
  --obfuscate \
  --split-debug-info=outputs/symbols
```

| 指标 | 优化前 | 优化后 | 降幅 |
|---|---|---|---|
| APK 体积 | 73 MB | **22.9 MB** | **-69%** |
| dex 数量 | 15 | **1**（3.5 MB） | -93% |
| Dart 明文路径 | 77 | **0** | -100% |
| `package:` 字符串 | 1088 | **5** | -99.5% |
| mapping.txt | — | 25 MB | 保留 |
| symbols | — | 4.4 MB | 保留 |

### 7.2 关键约束（必须遵守）

1. **`ndk.abiFilters` 与 `--target-platform` 控制不同层**，不可互换：
   - `abiFilters` 过滤依赖 AAR 的 `.so`
   - `target-platform` 控制 Flutter 引擎库
   - **只配一个会产出混合 ABI APK**

2. **验收必须断言「每个 ABI 目录同时含 `libflutter.so` 和 `libapp.so`」**，而非只看体积。

3. **`integration_test` 是 dev_dependency**，release 构建需要 stub（`src/release/java/...`）。

4. **CI 目前只跑 debug**（`education.yml:151`），release 构建是盲区。

---

## 八、遗留项与建议

### 8.1 需服务端协同（8 项，不纳入本次排期）

| 编号 | 问题 | 客户端可做 |
|---|---|---|
| S-1 | `refreshToken` 放 URL query | 可改 body，需服务端兼容 |
| S-2 | WS token 放 URL | 可改 header，需服务端支持 |
| S-3 | Agent 网关用 refreshToken 当 Bearer | 需网关签发短时效 token |
| S-4 | 树洞 mediaId 可枚举 | 需服务端校验帖子可见性 |
| S-5 | 心理量表 `studentId: 0` | 需服务端从 token 推导身份 |
| S-6 | 家长 `children/{childId}/**` 归属校验 | 需服务端逐个校验 guardian 绑定 |
| S-7 | 录分批次事务改为逐行返回错误 | 当前一行越界整批回滚 |
| S-8 | 时间字段改用 `OffsetDateTime` | 建议下发带偏移的 ISO 字符串 |

### 8.2 客户端遗留

| 项 | 说明 | 优先级 |
|---|---|---|
| 剩余 57 处硬转型 | 均已确认有守卫或为守卫形式，风险低 | P3 |
| 剩余 9 处 `as Map` | 均有守卫 | P3 |
| HarmonyOS 签名轮换 | Git 历史仍含旧口令，需 `git filter-repo` | **P1** |
| 测试账号密码轮换 | `123456` 需更换 | **P1** |
| Release 构建纳入 CI | 当前只有 debug | **P1** |
| 容器时区断言 | `server.Dockerfile` 未显式装 tzdata，缺失时 JVM 静默回退 UTC | **P1** |
| `SessionStorage` 不 catch `MissingPluginException` | 单例化后爆炸半径扩大到全局 | P2 |
| `agent_v2_service` 自建 `http.Client()` 无 `dispose()` | 资源所有权未闭环 | P2 |

---

## 九、测试基线（最终）

```
flutter analyze lib   → No issues found!
flutter analyze test  → No issues found!
flutter test          → 288 项全部通过
flutter build apk --debug → 成功
```

**测试演进**：122 → 128 → 138 → 154 → 199 → 236 → 243 → 249 → 271 → 284 → 288

---

## 十、交付文档清单

| 文档 | 内容 |
|---|---|
| [mobile-optimization-plan.md](mobile-optimization-plan.md) | 主计划 v4.0（含全部实施记录） |
| [p0-test-report.md](p0-test-report.md) | P0 首轮 |
| [p0-test-report-round2.md](p0-test-report-round2.md) | P0 二轮 |
| [p1-test-report.md](p1-test-report.md) | P1 首轮 |
| [p1-test-report-round2.md](p1-test-report-round2.md) | P1 二轮（构建体积） |
| [p1-test-report-round3.md](p1-test-report-round3.md) | P1 三轮（时区/分页） |
| [p1-test-report-round4.md](p1-test-report-round4.md) | P1 四轮（JSON/草稿） |
| [p2-test-report-round1.md](p2-test-report-round1.md) | P2 首轮 |
| [p2-test-report-round2.md](p2-test-report-round2.md) | P2 二轮 |
| [p2-p3-test-report.md](p2-p3-test-report.md) | P2 收尾 + P3 |
| [p1-14-batch2-test-report.md](p1-14-batch2-test-report.md) | 硬转型第二批 |
| [p1-14-batch3-test-report.md](p1-14-batch3-test-report.md) | 硬转型第三批 |
| [p1-14-batch4-test-report.md](p1-14-batch4-test-report.md) | 硬转型第四批 |
| [p1-14-batch5-test-report.md](p1-14-batch5-test-report.md) | 硬转型第五批 |
| **本文档** | **阶段总结（收尾交付）** |

---

## 十一、关于"模型切换到 6.1sol 高"

**本项目全程使用的模型中不存在「6.1sol」**。可用模型列表仅：
- `magpie/trae-cn/deepseek-v4.1-flash-max`（reasoning efforts: `low` / `high` / `xhigh` / `max`）

**实际执行**：`deepseek-v4.1-flash-max` + `reasoning_effort: high`。

所有测试报告均已标注此替代关系。若后续有真正的 6.1sol 模型可用，建议用它对关键模块（鉴权、分页、时间语义、构建配置）做一轮交叉验证。
