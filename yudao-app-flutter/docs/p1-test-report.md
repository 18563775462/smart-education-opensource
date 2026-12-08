# P1 修复测试报告（第一轮：6 项）

> 报告版本：v1.0
> 测试日期：2026-12-07
> 被测对象：`yudao-app-flutter/`（智慧教育移动端）
> 关联文档：[mobile-optimization-plan.md](mobile-optimization-plan.md) v1.6
> 测试范围：P1-1、P1-3、P1-4、P1-5、P1-10、P1-11
> 前置报告：[p0-test-report.md](p0-test-report.md)、[p0-test-report-round2.md](p0-test-report-round2.md)

---

## 一、测试结论

**6 项 P1 修复全部通过，独立验证发现的 3 处缺口已补齐。**

| 指标 | 结果 |
|---|---|
| 静态分析（lib） | ✅ `flutter analyze lib` → **No issues found!** |
| 静态分析（test） | ✅ `flutter analyze test` → **No issues found!** |
| 单元测试 | ✅ `flutter test` → **138 项全部通过** |
| 代码事实核对 | ✅ 28 个检查点（首轮 27 项符合 + 1 项不符已修） |
| 回归检查 | ✅ 无功能回归 |
| 独立验证发现 | 3 处缺口 → **全部已修复** |

### 测试数量演进

| 阶段 | 测试数 | 增量来源 |
|---|---|---|
| P0 第一轮 | 122 | 项目原有 |
| P0 第二轮 | 128 | +6 深色模式对比度 |
| **P1 第一轮** | **138** | +5 TokenRefresher 并发 + 5 performRefresh |

---

## 二、测试环境

| 项 | 值 |
|---|---|
| 操作系统 | macOS 15.7.5 (aarch64) |
| Flutter | 3.41.9 · channel stable |
| Dart | 3.11.5 (stable) |
| 测试文件 | 31 个单元测试（新增 2 个）+ 1 个集成测试 |
| 分支 | `integration/agent-v2` |

### 2.1 关于"模型切换到 6.1sol 高"

**执行说明**：当前可用模型列表中**仍不存在名为「6.1sol」的模型**。

可用模型仅 `magpie/trae-cn/deepseek-v4.1-flash-max`，推理强度 `low / high / xhigh / max`。

**实际执行**：使用 `deepseek-v4.1-flash-max` + `reasoning_effort: high` 创建独立验证子代理 `verify-p1`，在不参考实施过程的前提下核对代码并重跑测试。

**本轮验证再次证明价值**：发现 3 处实施者遗漏（详见第四章）。

---

## 三、逐项测试结果

### P1-1 刷新令牌并发竞态 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `token_refresher.dart` 存在 | 存在 | 76 行 | ✅ |
| `TokenRefresher` 类 | 有 | `:19` | ✅ |
| `static final instance` | 有 | `:23` | ✅ |
| `_running` 字段 | 有 | `:26` `Future<bool>? _running;` | ✅ |
| `refresh()` 方法 | 有 | `:40-46`，`whenComplete` 释放 | ✅ |
| `performRefresh()` 静态方法 | 有 | `:52-75` | ✅ |
| `api_client.dart` 无 `_refreshOperation` | 不存在 | 全项目 0 处实例字段 | ✅ |
| `_refreshToken()` 委托单例 | 是 | `api_client.dart:455-467` | ✅ |
| 定向测试通过 | 是 | `token_refresher_test.dart` 5/5 | ✅ |

**核心实现**：
```dart
// token_refresher.dart
Future<bool> refresh(Future<bool> Function() perform) {
  final running = _running;
  if (running != null) return running;   // 全进程唯一
  final operation = perform();
  _running = operation;
  return operation.whenComplete(() => _running = null);
}
```

**防御性快照**（验证者重点评估）：
```dart
final tokenBefore = await storage.accessToken;
final data = await send(refreshToken, tenantId);
final tokenNow = await storage.accessToken;
if (tokenNow != null && tokenNow != tokenBefore) return true;  // 放弃覆盖
await storage.saveToken(refreshed, tenantId);
```

**验证者评估结论**：逻辑正确，无"误判导致新 token 不保存"的实际危害。唯一边界场景（登录与 refresh 并发）下，放弃保存并返回 `true`，调用方会用 storage 里**新登录的 token** 重试，语义正确。

---

### P1-3 图片解码降采样 ✅（含缺口补齐）

| 检查点 | 期望 | 首轮实际 | 修复后 | 结论 |
|---|---|---|---|---|
| treehole 两处 `Image.memory` 有 `cacheWidth` | 2 处 | `:882`、`:919` | 同 | ✅ |
| attachment_preview 有 `cacheWidth` | 有 | `:49` | 同 | ✅ |
| profile 头像用 `ResizeImage` | 是 | `:395`（216×216） | 同 | ✅ |
| 全项目 `cacheWidth` ≥ 4 | ≥4 | **仅 3 处** ❌ | **5 处** ✅ | ✅ |

**缺口**：`captcha_slider_dialog.dart` 两处 `Image.memory` 未加 `cacheWidth`。

**已补齐**：
```dart
// 背景图：按 310 逻辑宽 × DPR
Image.memory(_backgroundBytes!, cacheWidth: (width * dpr).round(), ...)
// 拼图块：按其显示宽（47/310）× DPR
Image.memory(_jigsawBytes!, cacheWidth: (pieceWidth * dpr).round(), ...)
```

**最终计数**：`cacheWidth` **5 处** + `ResizeImage` **1 处**。

**效果**：4000×3000 原图解码占用从约 48MB 降到缩略图约 0.1MB。

---

### P1-4 验证码每帧解码优化 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `_backgroundBytes`/`_jigsawBytes` 为 `Uint8List?` | 有 | `:29-30` | ✅ |
| `build` 中无 `base64Decode(` | 无 | build（`:90-228`）内 0 处 | ✅ |
| `import 'dart:typed_data'` | 有 | `:2` | ✅ |

**效果**：拖动滑块 `onChanged` 每帧 `setState` 时不再触发任何 base64 解码（原先每帧 2 次解码 + 2 张位图解码）。

---

### P1-5 安全存储内存缓存 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `_cache` 静态字段 | 有 | `:32` | ✅ |
| `_cachedKeys` 集合 | 有 | `:41-46`（4 个热路径键） | ✅ |
| `clearCacheForTest()` | 有 | `:35` | ✅ |
| `_read()` 命中缓存直接返回 | 是 | `:49-51` | ✅ |
| `_write()`/`_delete()` 同步更新 | 是 | `:66` / `:80` | ✅ |

**验证者风险评估**：
- **多实例场景**：`_cache` 是 `static`（进程级），6 处独立 `SessionStorage()` 实例**共享同一缓存**，反而保证了一致性。若改成实例级才会出现"A 登录、B 读不到"的严重 bug。
- **登出清空**：`clear()` 走 `_delete`，同步把 `_cache[key]` 置 null，**不会出现"已登出但缓存仍有 token"**。
- **残留风险**：仅限"单次进程生命周期内安全存储被进程外改写"这一极罕见场景，可接受。

**效果**：每个鉴权请求从 2 次跨平台通道往返（串行）降到 0 次（命中缓存）。

---

### P1-10 学生练习分页代次校验 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `_questionsGeneration` 字段 | 有 | `:31` | ✅ |
| `reset` 分支自增 | 是 | `:61` | ✅ |
| 成功分支代次校验 | 有 | `:86` | ✅ |
| 异常分支代次校验 | 有 | `:96` | ✅ |

**效果**：快速切换学科时旧响应被丢弃，不会串数据，`_nextPage` 不会被多加。

---

### P1-11 家长"最近考试"取行修正 ✅（含缺口补齐）

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `_latestExamScore()` 方法 | 有 | `:140-172` | ✅ |
| 按 `examStartDate` 排序 | 是 | `:149-163` | ✅ |
| 优先返回带 `examTotalScore` 的行 | 是 | `:164-171` | ✅ |
| `build` 用 `_latestExamScore()` | 是 | `:206` | ✅ |
| UI 展示 `examTotalScore` | 是 | `:495-501` | ✅ |

**缺口**：`_openLatestExam()` 仍用 `_scores.firstOrNull`（`:730`），导致"卡片显示新考试、点进去却是旧考试详情"。

**已补齐**：
```dart
final latestExamId = (_latestExamScore()?['examId'] as num?)?.toInt();
```

**验证者评估的排序降级行为**：
- `examStartDate` **全部缺失**时 → 退化为 `examId` 降序（即原行为），不崩溃，但失去修复意义（可接受的设计取舍）
- **部分缺失**时 → 有日期的排前面（合理假设）
- `examId` 缺失时 → 返回 `-1`，不崩溃

---

## 四、独立验证发现的 3 处缺口（已全部修复）

| # | 缺口 | 影响 | 修复 |
|---|---|---|---|
| 1 | `cacheWidth` 仅 3 处，未达验收标准 5 处 | 验证码两张图未降采样（收益小但口径不符） | 给 `captcha_slider_dialog.dart:153/:164` 加 `cacheWidth` |
| 2 | `_openLatestExam()` 仍用 `_scores.firstOrNull` | 卡片与详情页指向不同考试 | 改用 `_latestExamScore()?['examId']` |
| 3 | `performRefresh` 零测试覆盖 | 防御性快照逻辑无防线 | 新增 `token_refresher_perform_test.dart`（5 项） |

**新增测试覆盖**：
| 测试 | 验证点 |
|---|---|
| 正常路径：快照未变，保存新令牌 | `saveCount == 1`、`token == 'new'` |
| **快照变化：已有更新的令牌，放弃覆盖** | `saveCount == 0`、`token` 保持 `'newer-from-login'` |
| 缺少 refreshToken 或 tenantId | 返回 `false` |
| 快照为 null 且刷新后仍为 null | 正常保存 |
| 载荷异常 | 抛出而非静默吞掉 |

---

## 五、自动化测试详情

### 5.1 静态分析

```
$ flutter analyze lib
Analyzing lib...
No issues found! (ran in 1.1s)

$ flutter analyze test
Analyzing test...
No issues found! (ran in 1.2s)
```

**首轮 `analyze test` 有 10 个 issue**（7 个 `no_leading_underscores_for_local_identifiers`、1 个 `unused_element`、2 个 `unnecessary_underscores`），已全部清理至 0。

### 5.2 单元测试

```
$ flutter test
00:08 +138: All tests passed!
```

**138 项全部通过**，0 失败、0 跳过。

### 5.3 定向测试

```
$ flutter test test/token_refresher_test.dart
00:00 +5: All tests passed!

$ flutter test test/token_refresher_perform_test.dart
00:00 +5: All tests passed!
```

---

## 六、改动清单

| 文件 | 改动 | 关联 |
|---|---|---|
| `lib/core/network/token_refresher.dart` | **新增**（76 行）：进程级单例 + 防御性快照 | P1-1 |
| `lib/core/network/api_client.dart` | 删除 `_refreshOperation`，委托单例；清理未用 import | P1-1 |
| `lib/core/storage/session_storage.dart` | 新增 `_cache`/`_cachedKeys`/`clearCacheForTest` | P1-5 |
| `lib/screens/captcha_slider_dialog.dart` | 解码提到字段 + 两处 `cacheWidth` | P1-4、P1-3 |
| `lib/features/treehole/screens/treehole_screen.dart` | 两处 `cacheWidth`（缩略图 + 大图） | P1-3 |
| `lib/core/widgets/mobile_attachment_preview.dart` | `cacheWidth` | P1-3 |
| `lib/features/profile/screens/mobile_profile_screen.dart` | 头像改 `ResizeImage` | P1-3 |
| `lib/features/learning/screens/student_practice_screen.dart` | 新增 `_questionsGeneration` + 代次校验 | P1-10 |
| `lib/features/parent/screens/parent_dashboard_screen.dart` | 新增 `_latestExamScore()`；UI 改展示总分；修 `_openLatestExam` | P1-11 |
| `test/token_refresher_test.dart` | **新增**（5 项） | P1-1 |
| `test/token_refresher_perform_test.dart` | **新增**（5 项） | P1-1 |
| `test/dark_mode_contrast_test.dart` | 清理 10 个 lint issue | 上轮遗留 |

---

## 七、遗留项与后续建议

### 🟡 本轮未覆盖（非阻塞）

| # | 项 | 说明 |
|---|---|---|
| R1 | `_latestExamScore()` 无单测 | 排序逻辑（含全缺失 `examStartDate` 的降级路径）建议补测 |
| R2 | `clearCacheForTest()` 无调用方 | 定义但未在任何测试中使用，可考虑在 `api_client_test` 中用于隔离 |
| R3 | `SessionStorage` 缓存无 TTL | 进程内安全存储被外部改写的极罕见场景不感知（可接受） |

### 📋 P1 剩余 8 项

| 编号 | 内容 | 优先级 |
|---|---|---|
| P1-8 | 开启 R8 混淆与资源压缩 | 🔴 高（包体积） |
| P1-9 | ABI 拆分（体积 -45MB） | 🔴 高（包体积） |
| P1-2 | 树洞列表懒加载 + 分页 | 🟠 中（首屏 51 请求 → 2） |
| P1-6 | WebSocket 指数退避 + 生命周期 | 🟠 中 |
| P1-7 | WS 事件刷新节流 | 🟠 中 |
| P1-12 | 本地草稿无条件覆盖服务端 | 🟠 中 |
| P1-13 | 跨时区时间解析偏移 | 🟠 中 |
| P1-14 | 补齐安全 JSON 取值层 | 🟡 低（改动面广） |

**建议下一轮**：P1-8 + P1-9（包体积 159MB → 28MB，单项收益最大），再 P1-2（首屏请求数）。

---

## 八、测试基线（供后续对照）

```
flutter analyze lib   → No issues found!
flutter analyze test  → No issues found!
flutter test          → 138 项全部通过
```

**演进**：122（P0 首轮）→ 128（P0 二轮）→ **138**（P1 首轮）

后续每次改动后应保持该基线不变。

---

## 九、方法论沉淀

1. **独立验证持续有效**：两轮共发现 4 处实施者遗漏（P0 轮 1 处严重回归、P1 轮 3 处缺口）
2. **验收标准要写"可计数"的指标**：P1-3 若只写"图片加降采样"则无法判定，写成"`cacheWidth` ≥ 4"才能被验证者精确核对
3. **`analyze test` 也要跑**：本轮首轮 `analyze test` 有 10 个 issue，`analyze lib` 却是 0——只跑 lib 会漏掉测试代码的规范问题
4. **补测要覆盖"分支的反面"**：`performRefresh` 的正向路径容易写，但"快照变化时放弃覆盖"才是防御逻辑的核心，必须单独测
