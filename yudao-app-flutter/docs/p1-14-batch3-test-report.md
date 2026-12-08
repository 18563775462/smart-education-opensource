# P1-14 第三批测试报告（批量替换 + initState 专项）

> 报告版本：v1.0
> 测试日期：2026-12-08
> 被测对象：`yudao-app-flutter/`（智慧教育移动端）
> 关联文档：[mobile-optimization-plan.md](mobile-optimization-plan.md) v3.5
> 测试范围：P1-14 第三批（initState 专项排查 + 13 个文件批量替换）
> 前置报告：[p1-14-batch2-test-report.md](p1-14-batch2-test-report.md)

---

## 一、测试结论

**核心承诺成立：`initState` 同步转型的红屏风险已清零。非空 4 类硬转型 146 → 72（-51%）。**

独立验证者用**独立脚本**重扫 56 个 `initState`，结果与我的完全一致。

| 指标 | 结果 |
|---|---|
| 静态分析（lib/test） | ✅ 均为 **No issues found!** |
| 单元测试 | ✅ **284 项全部通过** |
| 非空 4 类硬转型 | 146 → **72**（-51%） |
| `json_safe` 调用点 | 6 → **163** |
| initState 高危项 | **0**（仅剩 3 处有 `is List` 守卫） |
| 独立验证发现 | 4 处 → **全部已修复** |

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
| **P1-14 第三批** | **284** | **+13 转型语义** |

---

## 二、测试环境

| 项 | 值 |
|---|---|
| 操作系统 | macOS 15.7.5 (aarch64) |
| Flutter | 3.41.9 · stable |
| Dart | 3.11.5 |
| 测试文件 | 44 个单元测试（新增 1 个） |

### 2.1 关于"模型切换到 6.1sol 高"

可用模型列表中**仍不存在「6.1sol」**，仅 `magpie/trae-cn/deepseek-v4.1-flash-max`（`low/high/xhigh/max`）。

**实际执行**：`deepseek-v4.1-flash-max` + `reasoning_effort: high`，创建 `verify-p1-14-batch3` 子代理。

**本轮验证价值极高**：它用独立脚本 + 传递性排查双重验证了 initState 承诺，并纠正了我的统计口径。

---

## 三、initState 专项排查（核心承诺）

### 3.1 我的方法

用 Python 按**大括号配对**确定 `initState` 方法体范围（而非简单的行范围），扫描其中的硬转型。

**结果：3 处，均有 `is List` 前置守卫**：

| 文件:行 | 代码 | 守卫 |
|---|---|---|
| `learning_plan_editor_screen.dart:47` | `(plan!['items'] as List).whereType<Map>()` | `plan?['items'] is List` |
| `teacher_homework_editor_screen.dart:70` | `widget.item!['classIds'] as List` | `...['classIds'] is List` |
| `teacher_homework_editor_screen.dart:76` | `widget.item!['attachments'] as List` | `...['attachments'] is List` |

### 3.2 独立验证者的复查

**它写了自己的脚本**（先剥离注释/字符串/raw string/三引号串再配对，避免误匹配），并做了第二套更宽泛的 `as <任意类型>` 扫描交叉验证：

> `initState` 方法体：**56 个**（声明 56 处；文本出现 112 次 = 56 声明 + 56 `super.initState()`）
> 方法体内硬转型：**3 处**
> **结论：本轮"initState 只剩 3 处、均有 `is List` 前置守卫"的承诺，经独立复查成立，未发现遗漏。**

### 3.3 验证者额外的传递性排查（我未做）

它进一步排查了 `initState` → 本地同步方法 → 硬转型的**传递性**路径，找到 5 个候选：

| 位置 | 调用链 | 实际执行时机 | 结论 |
|---|---|---|---|
| `exam_practice_screen.dart:295` | `initState → reload()` | `reload()` 内 `.then(...)` | 异步，非红屏 |
| `teacher_question_picker_screen.dart:142/148` | `initState → _loadBanks()` | `async` + `await` | 异步，非红屏 |
| `teacher_score_entry_screen.dart:205` | `initState → _load()` | `.then(...)` | 异步，非红屏 |

**全部证伪**（均在异步回调内）。这是比我更严谨的验证方法。

---

## 四、批量替换内容

### 4.1 替换范围

| 文件 | 处理 |
|---|---|
| `teacher_mobile_work_screens.dart` | 9 处 `as num` + 11 处 `as List` 改为安全取值/守卫形式 |
| `student_practice_screen.dart` | 9 处 `as num` + 1 处 `as List?` |
| `teacher_score_entry_screen.dart` | 10 处 `as num` |
| `psych_assessment_screen.dart` | 6 处 `as num` |
| `parent_dashboard_screen.dart` | 3 处 `as num` |
| `learning_plan_editor_screen.dart` | 11 处 `as num` + 1 处 `as List?` |

### 4.2 验证者的语义核对（全部通过）

**重点 1：成绩聚合的 `is num` 守卫仍在**
```dart
final validScores = scores.where((item) {
  return item['absentFlag'] != true && item['score'] is num;
}).toList();
```
> 与 HEAD（`:791-792`）逐字符一致，**未退化为"先 `jsonAsDouble` 再聚合"**。
> 因此脏数据**不会**被当 0 分污染平均分。

**重点 2：`absentFlag` 仍被排除在平均分之外** —— 守卫完整保留。

**重点 3：`jsonAsIntOrNull` 的 null 未被当 0 用** —— 逐个核对了 6 处调用点（`:889`、`:2325`、`:2596`、`:3425`、`:3580`、`:114`），**均正确保留了 null 语义**。

**重点 4：`jsonAsDouble` 未误用于整数字段** —— 全部 5 处调用点（`exam_practice:69`、`parent_dashboard:983/984`、`teacher_mobile:841/846`）均为**分数/满分**语义，本就应该用 double。

**重点 5：无正则误伤** —— 用 AST 近似扫描检查所有 diff 新增行，**0 处**把 `jsonAs*` 写进字符串或注释，无类型声明位置被改。

---

## 五、独立验证发现的问题（已全部修复）

### 🔴 问题 1：伪守卫（实测会抛异常）

```dart
// teacher_score_entry_screen.dart —— 原写法
if ((score['studentId'] as num?) != null)   // ← 值若为 String 直接抛 TypeError
  jsonAsInt(score['studentId']): score,
```

**验证者实测**：
```
guard THREW: _TypeError: type 'String' is not a subtype of type 'num?' in type cast
```

即"守卫"没有起到防护作用。该行在 `.then()` 异步回调内 + 后续 `_future.ignore()` 吞异常 → 成绩录入页**静默空白**而非崩溃。

**已修**：
```dart
for (final score in scores)
  if (jsonAsIntOrNull(score['studentId']) case final int id)
    id: score,
```

### 🟡 问题 2：build 路径的 null-bang 风险

```dart
final studentId = jsonAsInt(student['id']);   // id 缺失 → 0
controller: _controllers[studentId]!,         // 0 未注册 → null check 异常
```

**已修**：改 `jsonAsIntOrNull`，缺失时 `return const SizedBox.shrink()` 跳过该行渲染，而非整页崩溃。

### 🟡 问题 3：统计口径重复计数（我的错误）

验证者指出我报的"99 处"是**重复计数**——可空变体既被算进 4 类又被单独加一次。

**已按正确口径重新统计**（剥离注释/字符串后）：

| 类别 | 初始 | 第三批初 | 最终 |
|---|---|---|---|
| `as num)` | 61 | 26 | **15** |
| `as String` | 12 | 4 | **4** |
| `as List` | 42 | 32 | **33** |
| `as Map` | 31 | 22 | **20** |
| **合计** | **146** | 91 | **72**（-51%） |

**说明**：`as List` 从 32 回升到 33，是因为部分位置改用
`is List ? x as List : const []` 的**守卫模式**——这类"守卫内转型"是安全的，
且比原写法更明确。后续统计应区分"无守卫硬转型"与"守卫内转型"。

### 🟡 问题 4：build() 内无守卫硬转型（已批量修复）

验证者按"是否在同步 `build()` 体内且无 `is` 守卫"分级，指出 **15 处**，其中：

| 优先级 | 位置 | 理由 |
|---|---|---|
| **P0** | `learning_hub_screen.dart:947` `(item['totalScore'] as num).toDouble()` | build() 内**完全无守卫**，最典型红屏点 |
| **P0** | `parent_dashboard_screen.dart:185/214` | build() 内，靠上一行 `is` 短路，写法脆弱 |
| **P1** | `teacher_psych_warning_screen.dart:488/489/574/575` | build() 内 4 处无守卫 |

**已修 13 个文件**：
`parent_dashboard`、`teacher_psych_warning`、`learning_hub`、`score_analysis`、
`teacher_class_diagnosis`、`exam_report`、`homework_list`（第一批 7 个）+
`mobile_timetable`、`parent_homework_progress`、`teacher_homework_editor`、
`message_center`、`treehole`（第二批 5 个）。

---

## 六、新增测试（13 项）

`test/cast_semantics_test.dart` 锁定批量替换的**语义正确性**（不只是编译通过）：

| 分组 | 用例数 | 内容 |
|---|---|---|
| 数值聚合必须先过滤再转换 | 3 | **未过滤会把脏数据当 0 分**（90/脏/80：错误算法 56.67 vs 正确 85）、空列表返回 null、`absentFlag` 排除 |
| fallback 选择要符合业务语义 | 4 | questionCount 默认 5、count 默认 0、**id 缺失必须保留 null（0 是无效 ID）**、**deadline 缺失必须保留 null（0 是 1970）** |
| `is List` 守卫模式 | 3 | 守卫后转型等价、取 length 等价、whereType 过滤 |
| 批量替换的常见陷阱 | 3 | **`jsonAsInt` 对 bool 返回 0/1 会掩盖类型错误**、`jsonAsString` 不产生 `"null"`、`jsonAsDouble` 拒绝 NaN/Infinity |

**关键测试**（直接对应本轮修复）：
```dart
test('未过滤时 jsonAsDouble 会把脏数据当 0 分（错误用法）', () {
  final wrongAvg = scores.map((e) => jsonAsDouble(e['score']))
      .reduce((a, b) => a + b) / scores.length;
  expect(wrongAvg, closeTo(56.67, 0.01));   // ← 演示错误用法
  // 正确：先 is num 过滤 → 85.0
});
```

---

## 七、自动化测试详情

### 7.1 静态分析

```
$ flutter analyze lib
No issues found! (ran in 1.9s)

$ flutter analyze test
No issues found! (ran in 1.0s)
```

### 7.2 单元测试

```
$ flutter test
00:08 +284: All tests passed!
```

**284 项全部通过**。

### 7.3 定向测试

```
$ flutter test test/cast_semantics_test.dart → 13/13 通过
```

---

## 八、改动清单

| 文件 | 改动 | 关联 |
|---|---|---|
| 13 个业务文件 | 硬转型 → `jsonAs*` 安全取值 | P1-14 |
| `teacher_score_entry_screen.dart` | 伪守卫修复 + build 路径 null-bang 修复 | 验证后补 |
| `test/cast_semantics_test.dart` | **新增**（13 项） | P1-14 |

---

## 九、遗留项

### 🟡 剩余 72 处非空 4 类硬转型

| 类别 | 数量 | 说明 |
|---|---|---|
| `as List` | 33 | 大部分是 `is List ? x as List : const []` 守卫形式（安全） |
| `as Map` | 20 | 部分有 `is Map` 守卫 |
| `as num)` | 15 | 需逐个核查是否有守卫 |
| `as String` | 4 | 数量少 |

### 📋 验证者提出的其他观察

| # | 项 | 说明 |
|---|---|---|
| R1 | `_future.ignore()` 吞异常 | 成绩录入页异常被静默吞掉，页面空白无提示 |
| R2 | `parent_dashboard` 的 SnackBar 从 `'...失败：$error'` 改为固定文案 | 本轮附带的可观测性下降，建议至少 `debugPrint` 保留栈 |
| R3 | 剩余 `as num?` 53 处 | 多数为可空变体，风险低于非空转型 |

---

## 十、测试基线

```
flutter analyze lib   → No issues found!
flutter analyze test  → No issues found!
flutter test          → 284 项全部通过
```

**演进**：122 → 128 → 138 → 154 → 199 → 236 → 243 → 249 → 271 → **284**

---

## 十一、方法论沉淀

1. **统计口径必须先定义再统计**：我此前把"可空变体"既算进 4 类又单独加一次，得出"99 处"的虚高数字。验证者纠正为 91 处。**指标定义不清，数字就没有意义**
2. **"有守卫"和"守卫有效"是两回事**：`(x['k'] as num?) != null` 看起来是守卫，但值若为 String 会直接抛异常——**守卫本身不能是硬转型**
3. **传递性排查比单点扫描更彻底**：验证者不仅扫了 `initState` 方法体，还追了 `initState → 本地方法 → 硬转型` 的调用链，逐个查证 5 个候选
4. **独立脚本比"复用实施者脚本"更可信**：验证者自己写脚本（剥离注释/字符串/raw string 再配对），而非复用我的代码
5. **守卫内转型是安全的，应单独归类**：`is List ? x as List : const []` 中的 `as List` 不会失败（已判过类型），把它和"无守卫硬转型"混在一起统计会误导
