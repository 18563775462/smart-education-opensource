# P1-14 第四批测试报告（可观测性恢复 + 无守卫清理）

> 报告版本：v1.0
> 测试日期：2026-12-08
> 被测对象：`yudao-app-flutter/`（智慧教育移动端）
> 关联文档：[mobile-optimization-plan.md](mobile-optimization-plan.md) v3.6
> 测试范围：P1-14 第四批（恢复 2 处异常可观测性 + 清理 3 处无守卫硬转型）
> 前置报告：[p1-14-batch3-test-report.md](p1-14-batch3-test-report.md)

---

## 一、测试结论

**验证者指出的"可观测性下降"已恢复，3 处无守卫硬转型已清理，并新增契约测试防止回归。**

| 指标 | 结果 |
|---|---|
| 静态分析（lib/test） | ✅ 均为 **No issues found!** |
| 单元测试 | ✅ **288 项全部通过** |
| 非空 4 类硬转型 | 146 → **69**（-53%） |
| **无守卫 `as num)`** | 3 → **0** |
| `json_safe` 调用点 | 6 → **166** |
| 新增契约测试 | **4 项**（源码扫描式） |

### 测试数量演进

| 阶段 | 测试数 | 增量 |
|---|---|---|
| P0 首轮 | 122 | 原有 |
| P0 二轮 | 128 | +6 深色对比度 |
| P1 首轮 | 138 | +10 TokenRefresher |
| P1 二轮 | 138 | （构建配置） |
| P1 三轮 | 154 | +10 时区 + 6 分页 |
| P1 四轮 | 199 | +36 JSON + 9 草稿 |
| P2 首轮 | 236 | +28 错误文案 + 9 作业状态 |
| P2 二轮 | 243 | +7 流式缓冲区 |
| P2 收尾 + P3 | 249 | +6 FileProvider 契约 |
| P1-14 第二批 | 271 | +22 模型解析容错 |
| P1-14 第三批 | 284 | +13 转型语义 |
| **P1-14 第四批** | **288** | **+4 可观测性契约** |

---

## 二、测试环境

| 项 | 值 |
|---|---|
| 操作系统 | macOS 15.7.5 (aarch64) |
| Flutter | 3.41.9 · stable |
| Dart | 3.11.5 |
| 测试文件 | 45 个单元测试（新增 1 个） |

### 2.1 关于"模型切换到 6.1sol 高"

可用模型列表中**仍不存在「6.1sol」**，仅 `magpie/trae-cn/deepseek-v4.1-flash-max`（`low/high/xhigh/max`）。

**实际执行**：`deepseek-v4.1-flash-max` + `reasoning_effort: high`。

---

## 三、恢复 2 处异常可观测性

### 3.1 问题来源

上轮验证者指出：

> **是否丢失"数据异常"可观测性？→ 是，且有 2 处具体案例。**
> - `teacher_score_entry:205` 硬转型异常被 `_future.ignore()` 吞掉 → 页面静默空白
> - `parent_dashboard` 把 `SnackBar('考试详情加载失败：$error')` 改成固定文案，
>   异常详情不再可见

### 3.2 修复 1：`_future.ignore()`

**原代码**：
```dart
_future.ignore();   // ← 彻底吞掉异常
```

**问题**：`ignore()` 会静默丢弃 Future 的所有异常。成绩录入页加载失败时，用户只看到空白表格，**没有任何日志线索**。

**已修**：
```dart
// 不用 `.ignore()`：它会把异常彻底吞掉，页面只表现为"静默空白"，
// 线上无从排查。这里显式记录，用户仍看到空态但开发者有线索。
_future.catchError((Object error, StackTrace stack) {
  debugPrint('[ScoreEntry] 加载成绩数据失败: $error');
  return <String, dynamic>{};
});
```

### 3.3 修复 2：`parent_dashboard` 固定文案

**原代码**：
```dart
} on Object catch (_) {
  MobileFeedback.showSnackBar(
    context,
    const SnackBar(content: Text('考试详情加载失败，请稍后重试')),   // ← 丢失 error
  );
}
```

**已修**：
```dart
} on Object catch (error) {
  // 记录原始异常：固定文案对用户友好，但会丢失排查线索。
  debugPrint('[ParentDashboard] 打开考试详情失败: $error');
  if (mounted) {
    MobileFeedback.failure(
      context,
      userMessage(error, action: '考试详情加载'),
    );
  }
}
```

**设计取舍**：`userMessage` 对用户展示友好文案（不泄露技术细节），`debugPrint` 保留原始异常供排查。两者兼顾。

---

## 四、清理 3 处无守卫硬转型

### 4.1 人工逐项核查结果

上轮脚本统计剩余 15 处 `as num)`，但**脚本无法判断"守卫是否有效"**。本轮逐个人工核查：

| 位置 | 是否有守卫 | 判定 |
|---|---|---|
| `api_client.dart:242/442/476` | ✅ `body['code'] is num ?` | 安全，不改 |
| `agent_v2_service.dart:225` | ✅ `data['conversationId'] is! num` 已提前 return | 安全，不改 |
| `mobile_portal_service.dart:119/219/584/621` | ✅ 同表达式内先判 `is num` | 安全，不改 |
| `student_wellbeing_service.dart:110` | ✅ 同上 | 安全，不改 |
| `leave_service.dart:74` | ✅ 同上 | 安全，不改 |
| **`wrong_question_practice_screen.dart:39`** | ❌ **无守卫** | **已修** |
| **`agent_v2_models.dart:56`** | ❌ **无守卫** | **已修** |
| **`agent_v2_chat_screen.dart:249`** | ❌ **无守卫** | **已修** |

### 4.2 修复详情

#### 🔴 `wrong_question_practice_screen.dart:39`（风险最高）

**原代码**：
```dart
int get _wrongQuestionId => (widget.wrongQuestion['id'] as num).toInt();
```

**风险**：该 getter 在 **`initState` 内被同步调用**（`:44`）：
```dart
_attemptsFuture = _service.wrongQuestionAttempts(_wrongQuestionId);
```
字段缺失或类型漂移 → **整页红屏**。

**已修**：
```dart
/// 错题 ID。
/// 返回可空：该 getter 在 `initState` 内被同步调用（`:44`），
/// 若 id 字段缺失或类型漂移，硬转型会直接让整页红屏。
int? get _wrongQuestionId => jsonAsIntOrNull(widget.wrongQuestion['id']);

// initState 内：id 缺失时给一个已完成的空列表，页面仍可打开
final id = _wrongQuestionId;
_attemptsFuture = id == null
    ? Future<List<Map<String, dynamic>>>.value(const <Map<String, dynamic>>[])
    : _service.wrongQuestionAttempts(id);

// 保存路径：id 缺失时提示而非崩溃
final questionId = _wrongQuestionId;
if (questionId == null) {
  if (mounted) MobileFeedback.failure(context, '题目数据异常，无法保存记录');
  return;
}
```

**处理了 4 处调用点**：`initState` 的 attempts 加载、保存记录、刷新 attempts、更新掌握状态。

#### `agent_v2_models.dart:56`

```dart
// 前
id: (json['id'] as num).toInt(),

// 后
// 无守卫的硬转型：字段缺失/漂移会让整个对话列表解析失败。
id: jsonAsInt(json['id']),
```

#### `agent_v2_chat_screen.dart:249`

```dart
// 前
final id = (action['id'] as num).toInt();

// 后
final id = jsonAsIntOrNull(action['id']);
if (id == null) {
  if (mounted) MobileFeedback.failure(context, '操作数据异常，请刷新后重试');
  return;
}
```

---

## 五、新增契约测试（4 项）

`test/observability_contract_test.dart` —— **源码扫描式契约测试**：

| 测试 | 验证点 |
|---|---|
| `lib/` 下不存在 `Future.ignore()` 调用 | 防止再次静默吞异常 |
| 分数录入页对加载失败有 `debugPrint` | 保证有日志线索 |
| 家长首页错误路径保留原始异常 | 保证 `debugPrint` 或 `userMessage(error` |
| `lib/` 下不存在 `(x as T?) != null` 形式的**伪守卫** | 防止重新引入伪守卫 |

### 为什么用源码扫描而非单元测试

这三类问题的共同特点是**"正确代码"和"错误代码"在运行时表现相同**：
- `.ignore()` vs `.catchError()` —— 用户都看到空白页
- 固定文案 vs `userMessage` —— 用户都看到一句提示
- `(x as num?) != null` vs `x is num` —— 正常数据下都通过

只有**扫描源码**才能区分。这类"结构性契约"适合用源码断言锁定。

**实现要点**：先剥离注释与字符串字面量，避免注释里的反例说明被误判。

---

## 六、自动化测试详情

### 6.1 静态分析

```
$ flutter analyze lib
No issues found! (ran in 1.3s)

$ flutter analyze test
No issues found! (ran in 1.0s)
```

### 6.2 单元测试

```
$ flutter test
00:09 +288: All tests passed!
```

**288 项全部通过**。

### 6.3 定向测试

```
$ flutter test test/observability_contract_test.dart → 4/4 通过
```

---

## 七、最终统计（正确口径）

剥离注释/字符串后统计：

| 类别 | 初始 | 第三批后 | 第四批后 |
|---|---|---|---|
| `as num)` | 61 | 15 | **12** |
| `as String` | 12 | 4 | **4** |
| `as List` | 42 | 33 | **33** |
| `as Map` | 31 | 20 | **20** |
| **非空 4 类合计** | **146** | 91 | **69**（-53%） |
| **无守卫 `as num)`** | — | 3 | **0** |
| `json_safe` 调用点 | 6 | 163 | **166** |

**说明**：`as List` 33 处中大部分是 `is List ? x as List : const []` 的**守卫形式**
（已判过类型，转型不会失败），属安全用法。

---

## 八、改动清单

| 文件 | 改动 | 关联 |
|---|---|---|
| `lib/features/teacher/screens/teacher_score_entry_screen.dart` | `_future.ignore()` → `catchError` + `debugPrint` | 可观测性 |
| `lib/features/parent/screens/parent_dashboard_screen.dart` | 固定文案 → `userMessage` + `debugPrint` | 可观测性 |
| `lib/features/learning/screens/wrong_question_practice_screen.dart` | getter 改可空 + 4 处调用点处理 | 无守卫清理 |
| `lib/core/models/agent_v2_models.dart` | `id` 改 `jsonAsInt` | 无守卫清理 |
| `lib/features/agent/screens/agent_v2_chat_screen.dart` | `action['id']` 改安全取值 | 无守卫清理 |
| `test/observability_contract_test.dart` | **新增**（4 项） | 契约测试 |

---

## 九、遗留项

### 🟡 剩余 69 处非空硬转型

| 类别 | 数量 | 说明 |
|---|---|---|
| `as List` | 33 | 多为 `is List ? x as List : const []` 守卫形式（安全） |
| `as Map` | 20 | 部分有 `is Map` 守卫 |
| `as num)` | 12 | **已确认全部有 `is num` 前置守卫** |
| `as String` | 4 | 需逐个核查 |

### 📋 建议下一步

| 项 | 说明 |
|---|---|
| `as String` 4 处核查 | 逐个确认是否有 `is String` 守卫 |
| `as Map` 20 处核查 | 同上 |
| 8 项需服务端确认 | S-1~S-8 |

---

## 十、测试基线

```
flutter analyze lib   → No issues found!
flutter analyze test  → No issues found!
flutter test          → 288 项全部通过
```

**演进**：122 → 128 → 138 → 154 → 199 → 236 → 243 → 249 → 271 → 284 → **288**

---

## 十一、方法论沉淀

1. **"安全取值"会带来"静默失败"，必须配套可观测性**：崩溃有栈可查，静默降级没有。每次把 `as T` 换成 `jsonAsX`，都应该问一句"失败时怎么知道"
2. **脚本无法判断"守卫是否有效"**：`(x as num?) != null` 在语法上是"判空"，但转型本身就会抛异常。这类判断必须人工逐项核查
3. **"正确"和"错误"代码在运行时表现相同时，用源码扫描锁定**：`.ignore()` vs `.catchError()`、伪守卫 vs 真守卫，都是运行时无法区分的。契约测试扫描源码才能防回归
4. **守卫形式应单独归类统计**：`is List ? x as List : const []` 里的 `as List` 永远不会失败，把它算进"硬转型"会虚高指标
