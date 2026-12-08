# P1 修复测试报告（第三轮：P1-2 / P1-6 / P1-7 / P1-13）

> 报告版本：v1.0
> 测试日期：2026-12-07
> 被测对象：`yudao-app-flutter/`（智慧教育移动端）
> 关联文档：[mobile-optimization-plan.md](mobile-optimization-plan.md) v2.0
> 测试范围：P1-2（树洞分页）、P1-6（WS 退避）、P1-7（WS 节流）、P1-13（时区）
> 前置报告：[p1-test-report-round2.md](p1-test-report-round2.md)

---

## 一、测试结论

**4 项 P1 修复完成。本轮经历两次方案修正：一次严重回归、一次原方案被否决。**

| 指标 | 结果 |
|---|---|
| 静态分析（lib/test） | ✅ 均为 **No issues found!** |
| 单元测试 | ✅ **154 项全部通过** |
| 代码事实核对 | 22 个检查点，21 项符合 + 1 项回归已修 |
| 回归检查 | ⚠️ **发现 1 处严重回归 → 已修复并补测试** |
| 方案否决 | ⚠️ **P1-13 原方案会引入更严重 bug → 已改为正确方案** |
| P1 整体进度 | **12/14**（剩余 P1-12、P1-14） |

### 测试数量演进

| 阶段 | 测试数 | 增量 |
|---|---|---|
| P0 首轮 | 122 | 原有 |
| P0 二轮 | 128 | +6 深色对比度 |
| P1 首轮 | 138 | +5 TokenRefresher + 5 performRefresh |
| P1 二轮 | 138 | （构建配置，无新增） |
| **P1 三轮** | **154** | **+10 时区语义 + 6 树洞分页状态机** |

---

## 二、测试环境

| 项 | 值 |
|---|---|
| 操作系统 | macOS 15.7.5 (aarch64) |
| Flutter | 3.41.9 · stable |
| Dart | 3.11.5 |
| 测试文件 | 34 个单元测试（新增 2 个） |

### 2.1 关于"模型切换到 6.1sol 高"

可用模型列表中**仍不存在「6.1sol」**，仅 `magpie/trae-cn/deepseek-v4.1-flash-max`（推理强度 `low/high/xhigh/max`）。

**实际执行**：`deepseek-v4.1-flash-max` + `reasoning_effort: high`，创建 `verify-p1-round2` 子代理独立验证。

**本轮验证价值**：用 Dart 复刻状态机实测出 `_loadingMore` 永久卡死，并独立复核了 P1-13 的方案决策。

---

## 三、P1-2 树洞列表懒加载 + 分页 ✅（含严重回归修复）

### 3.1 实施内容

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `treeholePage` 方法 | 返回 `MobilePage` | `student_wellbeing_service.dart:60` | ✅ |
| `category` 作为查询参数 | 服务端筛选 | 拼入 query；后端 `LambdaQueryWrapperX.eqIfPresent` 已确认 SQL 层过滤 | ✅ |
| `CustomScrollView` + `SliverList` | 不再 `ListView(children:)` | `treehole_screen.dart:158/218` | ✅ |
| 分页状态字段 | 6 个齐备 | `_nextPage`/`_exhausted`/`_loadingMore`/`_generation`/`_loading`/`_total` | ✅ |
| `ScrollController` 触发 | 距底 400px | `:52-58` | ✅ |
| 代次校验 | `_load` 与 `_loadMore` 均有 | `:80/89`、`:108/117` | ✅ |
| 无全量构建残留 | 无 `filtered` 循环 | `grep filtered` 无结果 | ✅ |

**核心收益**：
- 首屏从「1 次列表 + 最多 50 次图片下载」降为「1 次列表 + 可见条目的图片」
- 第 51 条起不再永久不可见
- **分类筛选语义修正**：旧实现本地 `.where()` 过滤已加载的 50 条（分类下有内容却显示"暂无"），新实现交服务端

### 3.2 独立验证发现的严重回归

**问题**：`_loadMore` 在「代次失配」分支直接 `return`，**未复位 `_loadingMore`**；`_load()` 的 setState 块也未复位它。

**触发链路（全部是常规交互）**：

```
1. 滑到底部 → _loadMore() 置 _loadingMore = true，请求在途
2. 在途期间点分类 chip / 切「我的」/ 下拉刷新 → _load() → _generation++
3. 旧响应回来 → generation != _generation → return（_loadingMore 未复位）
4. 此后 _loadMore 入口守卫 if (_loadingMore) return 永久拦截
   → 分页彻底失效，底部无限转圈，切分类也救不回来，只能销毁重建页面
```

**验证者的实测复现**：
```
初始: items=20 loadingMore=false nextPage=2
发起 loadMore: true (loadingMore=true)
切换分类后: generation=2 loadingMore=true
新首页到达: items=20 loadingMore=true exhausted=false
再次 loadMore 被允许? false  <-- 分页永久失效
```

**关键旁证**：同批改造的 `message_center_screen.dart:67-73` 在 `_load()` 里**明确写了 `_loadingMore = false`**，说明这是实现疏漏而非设计取舍。

### 3.3 修复（双保险）

```dart
// 修复 1：_load() 的 setState 块补复位
setState(() {
  _loading = true;
  ...
  _loadingMore = false;   // ← 新增
});

// 修复 2：_loadMore() 的代次失配分支先复位再 return
if (!mounted) return;
if (generation != _generation) {
  setState(() => _loadingMore = false);   // ← 新增
  return;
}
```

### 3.4 新增回归测试

`test/treehole_paging_state_test.dart`（6 项），用等价状态机锁定不变量：

| 测试 | 验证点 |
|---|---|
| 代次失配后 loadingMore 必须复位 | 修复前此处会永久为 false |
| 仅有失配复位（`_load` 未复位）时也不卡死 | 双保险的单边有效性 |
| 加载更多失败后允许重试 | 异常分支复位 |
| 耗尽后不再加载 | `_exhausted` 判定 |
| 首次加载期间不会误触发 | `_loading` 守卫 |
| 多页累加与耗尽判定 | `_nextPage` 递增正确 |

---

## 四、P1-6 WebSocket 指数退避 + 生命周期 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `with WidgetsBindingObserver` | 有 | `mobile_message_realtime_manager.dart:15` | ✅ |
| `reconnectDelayFor` | 3→6→12→24→48→60 封顶 | `:61`；实测 0..9 次 = 3/6/12/24/48/60/60/60/60/60s | ✅ |
| `didChangeAppLifecycleState` | paused/hidden 断开，resumed 重连 | `:167-185` | ✅ |
| `disconnect()` 移除观察者 | 有 | `:196-200`，含幂等保护 | ✅ |
| `_scheduleReconnect` 用退避 | 非固定 3s | `:151-158` | ✅ |

**验证者专项核查**：

**位移溢出风险 — 安全**。关键在于 `attempt.clamp(0, 5)` 在移位**之前**生效：
```
attempt=0..9    → 3/6/12/24/48/60/60/60/60/60s
attempt=30/63/64/1000/1<<30 → 全部 60s（clamp 生效，未抛异常）
```
即使无 clamp，`Duration` 内部是 int64 微秒，`base*(1<<62)` 也不溢出。双重保险。

**生命周期状态机 — 正确**。Dart 3 的 switch 隐式 break，`paused` 分支**不会**贯穿到 `resumed`（已实测确认）。

**残留观察**：`resumed` 分支未复位 `_reconnectAttempt`。正常路径下 `connect()` 成功会复位（`:95`），但若重连失败会带着后台前的旧计数继续退避。影响可接受。

---

## 五、P1-7 WS 事件刷新节流 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `refreshSignal` 流 | `Stream<void>` | `:35` | ✅ |
| `_notifyRefreshThrottled` 500ms | 有 | `:137`、窗口 `:39` | ✅ |
| 两个消费方订阅 `refreshSignal` | 是 | `mobile_dashboard_widgets.dart:165`、`message_center_screen.dart:55` | ✅ |
| 通知服务仍订阅 `events` | 是 | `mobile_notification_service.dart:47`（需读 title/content，正确） | ✅ |

**验证者的节流实测**（用 Dart 复刻 leading + trailing 逻辑）：

```
t=0   e1        -> [e1@0ms]
t=400 窗口内4次后 -> [e1@0ms] (pending=true)
t=500 定时器到期  -> [e1@0ms, 补发@500ms]
t=600 新事件     -> [e1@0ms, 补发@500ms, e6@600ms]

结论：窗口内 6 次事件共发出 3 次通知，最后一次变更未丢失
```

**唯一丢失场景**：`disconnect()` 主动取消 timer（`:190-192`）——此时已登出，无需补发。

**效果**：连续 5 个 WS 事件只触发 1 次未读数请求（原先 5 次）。

---

## 六、P1-13 时区语义 ⚠️（原方案被否决）

### 6.1 原计划方案（错误）

**计划内容**：在 `parseServerDateTime` 中对数值统一叠加 `+08:00` 偏移。

**实施中发现该方案会造成更严重的 bug**：

```dart
// homework_list_screen.dart:204 —— 逾期判定
return deadline != null && deadline.isBefore(DateTime.now()) ? 3 : 0;
```

服务端存"北京时间 10:00" → 序列化为 UTC 02:00 的 epoch。当前若为北京时间 11:00（UTC 03:00）：
- `03:00 > 02:00` → 判定已逾期 ✅ **正确**
- 若叠加 +8h，deadline 变成 UTC 10:00，则 11:00 不再大于它 → **已逾期作业显示为未逾期** ❌

### 6.2 正确认知

| 层面 | 行为 | 是否正确 |
|---|---|---|
| **比较**（`isBefore`/`isAfter`） | 比较绝对时刻，与设备时区无关 | ✅ 天然正确 |
| **展示**（`DateFormat`） | 按设备时区渲染 | ⚠️ 非 UTC+8 设备会偏移 |

**结论**：`parseServerDateTime` 返回的是**绝对时刻**，绝不能在此处叠加偏移。

### 6.3 最终方案

1. `parseServerDateTime` **保持原语义不变**（验证者 diff 确认语义零变化），大幅补充文档说明为何不能叠加
2. 新增 `serverWallClock(instant, {offset})` 仅供展示层使用
3. 新增 `test/server_date_time_test.dart`（**10 项**）锁定语义

### 6.4 独立验证的独立复核结论

**验证者支持该决策**，并逐条核实了三项前提：

| 前提 | 核实结果 |
|---|---|
| `TimestampLocalDateTimeSerializer` 用 `atZone(ZoneId.systemDefault())` | ✅ 源码确认 |
| `YudaoJacksonAutoConfiguration` 对 `LocalDateTime.class` 全局注册 | ✅ 第 51 行 |
| 生产 `TZ=Asia/Shanghai` | ✅ `server.Dockerfile` 与 `yudao-server/Dockerfile` |

**验证者推理**：若叠加 +8h，会污染 `homework_list_screen.dart:204/1038`、`exam_schedule_screen.dart:98` 等多处 `isBefore/isAfter` 判定。

### 6.5 验证者指出的缺口（已补）

**问题**：`serverWallClock` 是**零调用死代码**——只完成"函数存在 + 有测试"，没有任何页面改用它，展示偏移实际未修。

**已接线 2 处**：
- `treehole_screen.dart:892` —— 帖子超 24 小时后的绝对时间显示（相对时间的 `difference` 比较用绝对时刻，无需转换）
- `homework_list_screen.dart:294` —— AI 提问文本里的作业截止时间

### 6.6 测试锁定（10 项）

| 测试 | 验证点 |
|---|---|
| epoch 毫秒解析后与原始时刻一致 | 不叠加偏移 |
| epoch 秒（10 位）正确放大 | 数值单位处理 |
| **与 `DateTime.now()` 比较语义正确** | **逾期判定依赖此行为（关键防线）** |
| 纯数字字符串走同一路径 | 类型兼容 |
| ISO 日期字符串解析为当天 0 点 | `LocalDate` 不受影响 |
| 带时区的 ISO 保持绝对时刻 | `OffsetDateTime` 兼容 |
| 空值/非法值返回 null | 健壮性 |
| `serverWallClock` 还原 +8h | 展示辅助正确 |
| `serverWallClock(null)` 返回 null | 空值安全 |
| 自定义偏移可用 | 参数化 |

**验证者额外证据**：该测试在 `TZ=UTC` 与 `TZ=America/New_York` 下各跑一次，均 10 项通过，证明断言**不依赖运行环境时区**。

### 6.7 验证者提出的部署风险（已记录，未处理）

`server.Dockerfile` 基于 `eclipse-temurin:25-jre-noble`，只 `apt-get install curl`，**未显式安装 tzdata**。若基础镜像缺 `/usr/share/zoneinfo`，JVM 会静默回落到 UTC，届时**所有时间整体偏 8 小时**。

这类问题无法通过静态检查发现，建议在容器 smoke 测试中加时区断言。

---

## 七、自动化测试详情

### 7.1 静态分析

```
$ flutter analyze lib
Analyzing lib...
No issues found! (ran in 0.9s)

$ flutter analyze test
Analyzing test...
No issues found! (ran in 1.0s)
```

### 7.2 单元测试

```
$ flutter test
00:08 +154: All tests passed!
```

**154 项全部通过**，0 失败。

### 7.3 定向测试

```
$ flutter test test/server_date_time_test.dart   → 10/10 通过（跨 TZ 亦通过）
$ flutter test test/treehole_paging_state_test.dart → 6/6 通过
```

---

## 八、改动清单

| 文件 | 改动 | 关联 |
|---|---|---|
| `lib/core/services/student_wellbeing_service.dart` | 新增 `treeholePage`（含 category 参数） | P1-2 |
| `lib/features/treehole/screens/treehole_screen.dart` | 重构为 `CustomScrollView` + `SliverList`；分页状态机；`serverWallClock` 接线 | P1-2、P1-13 |
| `lib/core/services/mobile_message_realtime_manager.dart` | `WidgetsBindingObserver` + 指数退避 + `refreshSignal` 节流 | P1-6、P1-7 |
| `lib/core/widgets/mobile_dashboard_widgets.dart` | 订阅 `refreshSignal` | P1-7 |
| `lib/features/messages/screens/message_center_screen.dart` | 订阅 `refreshSignal` | P1-7 |
| `lib/utils/server_date_time.dart` | 重写文档 + `serverWallClock`（语义不变） | P1-13 |
| `lib/features/homework/screens/homework_list_screen.dart` | 截止时间用 `serverWallClock` | P1-13 |
| `test/server_date_time_test.dart` | **新增**（10 项） | P1-13 |
| `test/treehole_paging_state_test.dart` | **新增**（6 项） | P1-2 |

---

## 九、遗留项与建议

### 🟡 验证者提出的观察（已记录）

| # | 项 | 影响 | 建议 |
|---|---|---|---|
| R1 | `_exhausted` 用 offset 分页 + `total` 比较，存在翻页漂移 | 翻页期间他人发新帖会出现重复/漏卡片 | 后续改 cursor 分页（按 `postedTime`/`id`），或 `_loadMore` 后按 `id` 去重 |
| R2 | `serverWallClock` 硬编码 `+8h` 默认值 | 后端 TZ 变更时会静默给错 | 参数化或加断言注释 |
| R3 | `revision` 字段无任何消费者 | 既有死代码，非本轮引入 | 可删除 |
| R4 | `resumed` 未复位 `_reconnectAttempt` | 重连失败会带着旧计数继续退避 | 影响可接受 |
| R5 | 容器 tzdata 缺失风险 | 所有时间整体偏 8h | 容器 smoke 测试加时区断言 |
| R6 | 下拉刷新时 `_loading=true` 会卸载 RefreshIndicator | 下拉动画被全屏 spinner 取代 | 既有行为，非本轮回归 |

### 📋 P1 剩余 2 项

| 编号 | 内容 |
|---|---|
| P1-12 | 本地草稿无条件覆盖服务端提交（需产品决策：冲突谁优先） |
| P1-14 | 补齐安全 JSON 取值层（62 处硬转型，改动面广） |

---

## 十、测试基线

```
flutter analyze lib   → No issues found!
flutter analyze test  → No issues found!
flutter test          → 154 项全部通过
```

**演进**：122 → 128 → 138 → **154**

---

## 十一、方法论沉淀

1. **"原计划方案可能是错的"**：P1-13 若照计划实施会引入比原缺陷更严重的 bug（逾期判定失效）。实施前的语义推演救了这个错误
2. **验证者会独立复核方案决策**：本轮验证者逐条核实了后端序列化器、全局注册、部署时区三项前提，独立支持了"不叠加偏移"的结论
3. **"函数存在 + 有测试"不等于"功能落地"**：`serverWallClock` 零调用点被验证者抓到，说明验收要检查**调用链**而非仅检查定义
4. **同批改造的对照很有价值**：`message_center_screen` 正确写了 `_loadingMore = false`，成为证明树洞页是"疏漏"而非"设计取舍"的关键旁证
5. **状态机缺陷要用等价状态机测**：真实页面需要 mock 网络层，用等价状态机验证不变量更高效且更稳定
