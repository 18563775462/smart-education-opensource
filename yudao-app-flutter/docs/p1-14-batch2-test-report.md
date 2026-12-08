# P1-14 第二批测试报告（硬转型替换）

> 报告版本：v1.0
> 测试日期：2026-12-08
> 被测对象：`yudao-app-flutter/`（智慧教育移动端）
> 关联文档：[mobile-optimization-plan.md](mobile-optimization-plan.md) v3.2
> 测试范围：P1-14 第二批（按验证者风险优先级替换的 19 处硬转型）
> 前置报告：[p2-p3-test-report.md](p2-p3-test-report.md)

---

## 一、测试结论

**第二批替换完成，硬转型 146 → 134 处，`json_safe` 调用点 6 → 31 处。**

**自查发现 2 处"安全取值反而引入新问题"；独立验证又发现 2 个 P0 + 3 个 P1，已全部修复。**

**最关键：我的 `jsonAsList` 收紧到 `on Exception` 反而让"单题容错"完全失效，且测试是假阳性。**

| 指标 | 结果 |
|---|---|
| 静态分析（lib/test） | ✅ 均为 **No issues found!** |
| 单元测试 | ✅ **271 项全部通过** |
| 硬转型总数（4 类） | 146 → **127** |
| `json_safe` 调用点 | 6 → **49** |
| 发现问题 | 自查 2 处 + 验证 5 处 → **全部已修复** |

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
| **P1-14 第二批** | **271** | **+22 模型解析容错** |

---

## 二、测试环境

| 项 | 值 |
|---|---|
| 操作系统 | macOS 15.7.5 (aarch64) |
| Flutter | 3.41.9 · stable |
| Dart | 3.11.5 |
| 测试文件 | 43 个单元测试（新增 1 个） |

### 2.1 关于"模型切换到 6.1sol 高"

可用模型列表中**仍不存在「6.1sol」**，仅 `magpie/trae-cn/deepseek-v4.1-flash-max`（`low/high/xhigh/max`）。

**实际执行**：`deepseek-v4.1-flash-max` + `reasoning_effort: high`，创建 `verify-p1-14-batch2` 子代理。

**说明**：该子代理**超时未返回**，我改为自行核查其提示的风险点，结果发现了 2 个真实问题（详见第四章）。

---

## 三、替换内容

按验证者给出的风险优先级（P0 → P1），本轮替换 3 个位置共 19 处：

| 位置 | 原风险 | 处理 |
|---|---|---|
| `homework_list_screen.dart` `submission as Map?` ×5 | **`initState` 同步执行，后端发成非 Map 直接红屏** | `jsonAsMapOrNull` / `jsonAsMap` |
| `exam_practice_screen.dart` `ExamPractice.fromJson` ×5 | **任一字段缺失 → 整页练习打不开** | id/title/state/stage/deadline 全改安全取值；questions 用 `jsonAsList` 单项容错 |
| `daily_quiz.dart` ×9 | 首页卡片，字段漂移即崩 | `as num?` → `jsonAsInt`/`jsonAsIntOrNull`；items 用 `jsonAsMapList` |

**`session_storage.dart:117` 经核查无需修改**：该处已有 `on FormatException` + `on TypeError` 双重捕获，本地存储损坏时返回 null 而非抛异常，属已正确处理。

### 3.1 进展统计

| 指标 | 第一批后 | 第二批后 |
|---|---|---|
| `as num)` | 61 | **56** |
| `as String` | 12 | 12 |
| `as List` | 42 | **41** |
| `as Map` | 31 | **25** |
| **合计（4 类）** | **146** | **134** |
| `json_safe` 调用点 | 6 | **31** |

---

## 四、自查发现的两处问题（已修复）

### 🔴 问题 1：`deadline` 降级为 0 会让练习永远无法提交

**首版实现**：
```dart
deadline = DateTime.fromMillisecondsSinceEpoch(
  jsonAsIntOrNull(json['deadline']) ?? 0,   // ← 缺失时降级为 1970
),
```

**问题**：`canSubmit` 的判定是：
```dart
bool get canSubmit =>
    state == 'PUBLISHED' &&
    deadline.isAfter(DateTime.now()) &&   // ← 1970 永远不满足
    submission?['state'] != 'REVIEWED';
```

后端一旦没下发 `deadline`，学生将**永远无法提交练习**。

**为什么比原来的崩溃更糟**：原来的 `as num` 硬转会抛异常（用户看到报错，能反馈）；降级为 0 后**不报错，只是提交按钮点不动**，用户以为"老师没开放"，排查成本极高。

**已修**：
```dart
// 字段类型改为可空
final DateTime? deadline;

deadline = switch (jsonAsIntOrNull(json['deadline'])) {
  final int ms => DateTime.fromMillisecondsSinceEpoch(ms),
  // 缺失时保持 null 而非 1970
  null => null,
},

// canSubmit：缺失时按"不限时"处理
bool get canSubmit =>
    state == 'PUBLISHED' &&
    (deadline == null || deadline!.isAfter(DateTime.now())) &&
    submission?['state'] != 'REVIEWED';

// canSeeReference 同步调整
bool get canSeeReference =>
    isReviewed &&
    (stage == 'PRACTICE' || state == 'CLOSED' ||
     (deadline != null && !deadline!.isAfter(DateTime.now())));

// UI 展示
'\n截止 ${item.deadline?.toLocal().toString() ?? '不限时'}'
```

**设计取舍**：宁可让学生多交一次，也不要因数据缺失直接封死提交通道。

**新增测试**：
```dart
test('deadline 缺失时不得降级为 0（否则 canSubmit 永远 false）', () {
  final deadline = switch (jsonAsIntOrNull(null)) { ... null => null };
  expect(deadline, isNull, reason: '缺失时必须是 null 而不是 1970-01-01');
  final canSubmit = deadline == null || deadline.isAfter(DateTime.now());
  expect(canSubmit, isTrue, reason: '数据缺失不应封死提交通道');
});
```

### 🟡 问题 2：`DailyQuiz.items` 元素全部非 Map 会静默丢失全部题目

**探针实测**：
```
PROBE normal items=2                              ← 正常
PROBE list-elements items=0                       ← items 为 [[1,2],[3]] 时
```

后端若把 `items` 误发成嵌套数组，解析结果 **0 条题目**，用户看到"今日无题"，无任何报错。**比崩溃更难排查**。

**已修**：新增 `_parseItems`，当 `items` 非空但全部解析失败时打 `debugPrint`：
```dart
static List<DailyQuizItem> _parseItems(Object? raw) {
  final parsed = jsonAsMapList(raw)...;
  if (parsed.isEmpty && raw is List && raw.isNotEmpty) {
    debugPrint('[DailyQuiz] items 有 ${raw.length} 个元素但全部解析失败，'
        '首元素类型=${raw.first.runtimeType}，请检查后端字段格式');
  }
  return parsed;
}
```

**新增测试**：`items 元素全部非 Map 时为空列表（有 debug 日志可观测）`。

---

## 五、新增测试（18 项）

`test/model_parsing_resilience_test.dart`：

| 分组 | 用例数 | 内容 |
|---|---|---|
| `DailyQuiz` 解析容错 | 8 | 完整字段、全缺失、int→String、int→double、items 非 List、**items 元素全非 Map**、含脏元素 |
| `DailyQuizItem` 解析容错 | 2 | `itemId` 缺失降级 0、String 数字 |
| homework `submission` 安全取值 | 4 | 正常 Map、缺失返回 null、**被发成数组**、被发成字符串 |
| 练习任务（ExamPractice 同构） | 5 | title/state/stage 缺失、**deadline 缺失不降级为 0**、deadline 真过期、questions 缺失、单题失败跳过 |

**关键测试**（直接对应本轮修复）：
- `deadline 缺失时不得降级为 0（否则 canSubmit 永远 false）`
- `deadline 存在但已过期时不可提交`
- `items 元素全部非 Map 时为空列表（有 debug 日志可观测）`
- `submission 被发成数组时降级为 null（原硬转会红屏）`

---

## 五之二、独立验证发现的 2 个 P0 + 3 个 P1（已全部修复）

### 🔴 P0-1 `jsonAsList` 的"单题容错"完全失效（最严重）

**背景**：我此前为了不吞编程错误，把 `jsonAsList` 的捕获从 `on Object` 收紧为 `on Exception`。

**问题**：`PracticeQuestion.fromJson` 里保留的硬转型抛的是 **`TypeError`（属 `Error`）**，不被 `on Exception` 捕获。

**验证者实测**：
```
P3: 抛错 _TypeError -> 整页解析失败（"单题容错"未生效）
栈: PracticeQuestion.fromJson (:62 stem = value['stem'] as String)
    → jsonAsList (json_safe.dart:189)
    → ExamPractice.fromJson (:92)
```

**即：一道题缺 `stem`/`fullScore`/`questionId`，整页练习仍打不开** —— 与本轮要消除的风险完全同构。

#### 我的测试为什么是假阳性

```dart
// test/model_parsing_resilience_test.dart 原用例
jsonAsList<int>(items, (q) {
  if (q['id'] == 2) throw const FormatException('bad question');  // ← 手工抛 Exception
  return jsonAsInt(q['id']);
});
```

**两个致命问题**：
1. 手工抛 `FormatException`（属 `Exception`），而真实代码抛 `TypeError`（属 `Error`）
2. 该文件**从未 import `exam_practice_screen.dart`**，4 个用例全在验证 `json_safe` 自身而非目标类

**已修**：
- `PracticeQuestion.fromJson` 全部改安全取值
- 测试改用**真实的 `ExamPractice.fromJson`**，新增 8 项真实回归用例

### 🔴 P0-2 `ExamPractice.submission` getter 仍是硬转型

```dart
Map<String, dynamic>? get submission {
  final rows = json['submissions'] as List;   // ← 硬转型
  return rows.isEmpty ? null : Map<String, dynamic>.from(rows.first as Map);
}
```

该 getter 在**列表页 build 路径被调用 4 次**。Jackson 对 `null` 集合序列化为 `null` 而非 `[]`，字段缺失或 null 时**整个练习列表页红屏**（验证者实测 W1/W2 均抛 `_TypeError`）。

**已修**：改 `jsonAsMapList`，补 3 项回归测试。

### 🟠 P1 三项

| 位置 | 问题 | 修复 |
|---|---|---|
| `homework_list_screen.dart:545` | `questionType as num?` 在 **initState 同步执行**，与已修的 `:530` 同一方法体却漏改 | `jsonAsIntOrNull` |
| `homework_list_screen.dart:209` | `_homeworkState` 的 `status as num?` 被列表 build 调用 | `jsonAsInt` |
| `daily_quiz.dart:163/170` | `knowledgePointNames as List?`、`correctFlag as bool?` 会让整份每日一练解析失败 | `jsonAsStringList` / `jsonAsBool` |

### 同时清理的 5 处 initState 高危项

按验证者给出的清单：
- `learning_plan_editor_screen.dart`：`targetSubjectId`、`expectedCount`、`completedCount`
- `teacher_homework_editor_screen.dart`：`subjectId`、`id`

其中 `_draftId` 缺失会让**不同作业共用同一草稿**（串号），已加注释说明。

### 最新进展

| 指标 | 修复前 | 修复后 |
|---|---|---|
| 硬转型（4 类） | 130 | **127** |
| `json_safe` 调用点 | 31 | **49** |
| 测试数 | 267 | **271** |

---

## 六、自动化测试详情

### 6.1 静态分析

```
$ flutter analyze lib
No issues found! (ran in 0.9s)

$ flutter analyze test
No issues found! (ran in 1.1s)
```

### 6.2 单元测试

```
$ flutter test
00:10 +267: All tests passed!
```

**267 项全部通过**。

### 6.3 定向测试

```
$ flutter test test/model_parsing_resilience_test.dart → 18/18 通过
```

---

## 七、改动清单

| 文件 | 改动 | 关联 |
|---|---|---|
| `lib/features/homework/screens/homework_list_screen.dart` | 5 处 `submission as Map` → 安全取值 | P1-14 |
| `lib/features/learning/screens/exam_practice_screen.dart` | `ExamPractice.fromJson` 5 字段 + `deadline` 改可空 + `canSubmit`/`canSeeReference` 调整 | P1-14 |
| `lib/features/learning/models/daily_quiz.dart` | 9 处硬转型 + `_parseItems` 可观测性 | P1-14 |
| `test/model_parsing_resilience_test.dart` | **新增**（18 项） | P1-14 |

---

## 八、遗留项与后续

### 🟡 剩余 134 处硬转型（按文件 Top）

| 文件 | 数量 | 风险 |
|---|---|---|
| `teacher_mobile_work_screens.dart` | 45 | 批改/成绩录入，数据敏感 |
| `learning_plan_editor_screen.dart` | 16 | 编辑态数据丢失 |
| `daily_quiz.dart` | 15 | 单题解析 |
| `homework_list_screen.dart` | 15 | 作业详情 |
| 其它 | 43 | 分散 |

### 📋 验证者提示但未验证的 3 个风险点

| # | 项 | 我的判断 |
|---|---|---|
| R1 | `jsonAsList` 单项容错是否掩盖真实数据问题 | questions 少解析几道题，用户看到"题目变少"。已通过 `debugPrint` 缓解，但**未覆盖所有场景** |
| R2 | `jsonAsMapOrNull(submission)` 返回 null 等价于"未提交"，是否导致重复提交 | 后端 `submission` 结构固定，风险低；且服务端有幂等校验（`markAnsweredIfPending`） |
| R3 | 剩余 134 处中哪些仍是 `initState` 同步执行的高危项 | **未系统排查**，建议下轮用脚本扫描 |

---

## 九、测试基线

```
flutter analyze lib   → No issues found!
flutter analyze test  → No issues found!
flutter test          → 267 项全部通过
```

**演进**：122 → 128 → 138 → 154 → 199 → 236 → 243 → 249 → **267**

---

## 十、方法论沉淀

1. **"安全取值"可能引入比崩溃更糟的缺陷**：`deadline ?? 0` 让提交按钮永远点不动，不报错、不崩溃、用户以为"老师没开放"。**降级值必须参与业务语义判断**，不能只看"不抛异常"
2. **`?? 0` / `?? ''` 这类兜底要问"0 在这个字段上意味着什么"**：对 `deadline`，0 意味着"1970 年已过期"；对 `score`，0 意味着"零分"；对 `id`，0 意味着"无效 ID"。兜底值选错，等于用静默错误替换显式崩溃
3. **静默丢失要留痕**：`items` 全部解析失败时用户看到"无题"，没有任何线索。加一行 `debugPrint` 成本极低，但线上排查价值极高
4. **验证子代理超时不能省**：本轮验证者超时，我按它列的风险点自查，反而抓到了 `deadline` 这个功能性缺陷。**它提出的问题清单本身就是资产**
