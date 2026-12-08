# P1 收尾测试报告（第四轮：P1-12 / P1-14）

> 报告版本：v1.0
> 测试日期：2026-12-08
> 被测对象：`yudao-app-flutter/`（智慧教育移动端）
> 关联文档：[mobile-optimization-plan.md](mobile-optimization-plan.md) v2.1
> 测试范围：P1-12（草稿冲突）、P1-14（安全 JSON 取值层）
> 前置报告：[p1-test-report-round3.md](p1-test-report-round3.md)

---

## 一、测试结论

**P1 阶段全部 14 项完成。** 本轮独立验证发现了 **2 个真实缺陷 + 1 处批量替换遗漏 + 1 处策略过度**，均已修复。

| 指标 | 结果 |
|---|---|
| 静态分析（lib/test） | ✅ 均为 **No issues found!** |
| 单元测试 | ✅ **199 项全部通过** |
| P0 进度 | **9/9** ✅ |
| **P1 进度** | **14/14** ✅ |
| 独立验证发现 | 4 处问题 → **全部已修复** |

### 测试数量演进

| 阶段 | 测试数 | 增量 |
|---|---|---|
| P0 首轮 | 122 | 原有 |
| P0 二轮 | 128 | +6 深色对比度 |
| P1 首轮 | 138 | +10 TokenRefresher |
| P1 二轮 | 138 | （构建配置） |
| P1 三轮 | 154 | +10 时区 + 6 分页状态机 |
| **P1 四轮** | **199** | **+36 JSON 安全 + 9 草稿策略** |

---

## 二、测试环境

| 项 | 值 |
|---|---|
| 操作系统 | macOS 15.7.5 (aarch64) |
| Flutter | 3.41.9 · stable |
| Dart | 3.11.5 |
| 测试文件 | 36 个单元测试（新增 2 个） |

### 2.1 关于"模型切换到 6.1sol 高"

可用模型列表中**仍不存在「6.1sol」**，仅 `magpie/trae-cn/deepseek-v4.1-flash-max`（`low/high/xhigh/max`）。

**实际执行**：`deepseek-v4.1-flash-max` + `reasoning_effort: high`，创建 `verify-p1-final` 子代理独立验证。

**本轮验证价值极高**：用 6 个 Dart 探针脚本实测动态行为，抓出了我用静态 grep 无法发现的问题。

---

## 三、P1-12 草稿冲突策略 ✅（含策略修正）

### 3.1 用户决策

经确认采用**服务端优先**：服务端已批改内容绝不被旧草稿覆盖。

### 3.2 独立验证发现的问题：首版过度丢弃

**首版规则**："服务端有提交就丢弃草稿"。

**验证者指出的真实路径**：

```
1. 作业已提交并被批改
2. 用户打开详情，想修改后「重新提交」
   （按钮文案：submission == null ? '提交作业' : '重新提交'，
     canSubmit 不排除已提交状态）
3. 用户编辑内容 → 500ms 防抖写入草稿
4. 用户中途返回列表（未提交）
5. 再次进入 → hasServerSubmission == true → 草稿被删除
   → _controller 回滚为服务端旧内容
6. 用户的修改无任何提示地永久丢失
```

且由于删除后 `_draftReady = true`，用户再次编辑会写新草稿，下次进入又被删——对已提交作业，**草稿机制永久失效**。

**验证者的关键判断**：用户决策是"服务端优先"，但**"服务端优先"不等于"禁止在已提交基础上继续编辑"**。

### 3.3 修正后的判定规则（按顺序）

| 顺序 | 条件 | 动作 |
|---|---|---|
| 1 | 草稿超过 7 天 | 丢弃（优先于冲突判断，避免恢复极旧内容） |
| 2a | 服务端有提交 且 草稿 `savedAt` **不晚于** `submitTime` | 丢弃草稿 + 提示（服务端优先） |
| 2b | 服务端有提交 且 草稿 `savedAt` **晚于** `submitTime` | **保留草稿**（用户提交后的修改） |
| 2c | 服务端有提交 但时间信息缺失 | 保守按服务端优先 |
| 3 | 服务端无提交 | 正常恢复 |

**后端支持**：`EduMobileHomeworkRespVO.Submission` 已下发 `submitTime` 字段，无需改接口。

### 3.4 其他修正

**差异提示改为比较全部载体**：首版只比 `content`，会漏掉"学生只改了选择题答案"这一最常见情况（`_answers` 才是主要作答载体）。新增 `_draftDiffersFromServer()` 比较正文 + 附件数量 + 客观题答案。

**健壮性加固**：`_drafts.read` 加 try/catch——读取失败时视为"无草稿"并**务必置位 `_draftReady`**，否则后续自动保存永久失效（验证者指出的问题 6）。

### 3.5 新增测试（9 项）

`test/draft_conflict_policy_test.dart` 锁定判定顺序：

| 测试 | 验证点 |
|---|---|
| 无草稿时无需处理 | 基础分支 |
| 服务端无提交正常恢复 | 草稿主要场景 |
| 服务端无提交但草稿超 7 天 → 丢弃 | 过期优先 |
| 草稿早于提交时间 → 丢弃 | 服务端优先 |
| **草稿晚于提交时间 → 保留** | **修正后的关键行为** |
| 时间相同 → 按服务端优先 | 边界 |
| 缺时间信息 → 保守处理 | 降级 |
| 7 天过期优先于冲突判断 | 顺序正确性 |
| `savedAt` 在未来不误判过期 | 设备时钟回拨 |

---

## 四、P1-14 安全 JSON 取值层 ✅（含 2 个缺陷修复）

### 4.1 实施内容

新增 `lib/core/utils/json_safe.dart`（约 200 行），13 个函数：

| 函数 | 说明 |
|---|---|
| `jsonAsInt` / `jsonAsIntOrNull` | 兼容 `int`/`double`/`"12"`/`"12.0"`/`bool` |
| `jsonAsDouble` / `jsonAsDoubleOrNull` | 拒绝 `Infinity`/`NaN` |
| `jsonAsString` / `jsonAsStringOrNull` / `jsonAsTrimmedString` | 字符串取值 |
| `jsonAsBool` | 兼容 `true/1/y/yes/on` 与 `false/0/n/no/off` |
| `jsonAsMap` / `jsonAsMapOrNull` / `jsonAsMapList` | Map 取值 |
| `jsonAsList<T>` | **单项 `Exception` 跳过，`Error` 透传** |
| `jsonAsStringList` | 字符串列表 |

### 4.2 独立验证发现的 2 个真实缺陷（已修复）

#### 缺陷 1：`jsonAsIntOrNull` 遇 `Infinity` 抛异常

**验证者的探针实测**：
```
{"a": 1e999} 经 jsonDecode -> Infinity (double)
   jsonAsDoubleOrNull -> Infinity
   !! jsonAsIntOrNull THROWS UnsupportedError: Unsupported operation: Infinity or NaN toInt
```

**关键**：`jsonDecode('{"a":1e999}')` **确实会产出 `double.infinity`**（`NaN`/`Infinity` 字面量会抛 FormatException，但 `1e999` 溢出会静默变 Infinity）。这条崩溃路径在真实后端返回超大数值时可达。

**修复**：
```dart
if (value is num) {
  // 必须先判有限性：jsonDecode('1e999') 会产出 double.infinity，
  // 直接 .toInt() 会抛 UnsupportedError，违背本模块"不抛异常"的承诺。
  if (value is double && !value.isFinite) return null;
  return value.toInt();
}
```

#### 缺陷 2：`jsonAsDoubleOrNull` 对原生 `double` 不校验有限性

**问题**：`if (value is double) return value;` 直接原样返回 `NaN`/`Infinity`。而原测试只覆盖了**字符串形态** `'NaN'`/`'Infinity'`，恰好绕过了真正的漏洞。

**修复**：
```dart
if (value is double) return value.isFinite ? value : null;
if (value is num) {
  final asDouble = value.toDouble();
  return asDouble.isFinite ? asDouble : null;
}
```

### 4.3 独立验证发现的遗漏（已补齐）

**首轮批量替换脚本因 `max()` 异常中断**（`daily_quiz.dart` 无 import 行导致 `max()` 抛 `ValueError`），实际只成功改了 1 处。验证者实测：

```
全 lib/ 除定义文件外，json_safe 调用点总共只有 1 处（daily_quiz.dart:132）
auth_models.dart 未 import json_safe，:10/:29-31 仍是硬转型
treehole_screen.dart 未 import json_safe，:1223 仍是硬转型
```

**已补齐至 6 处调用**：

| 位置 | 风险 |
|---|---|
| `daily_quiz.dart:132` `itemId` | 唯一不带 `?` 的字段，缺失即整页解析失败 |
| `auth_models.dart` `TenantOption.id` | 租户列表解析 |
| `auth_models.dart` `AuthToken.userId` | 登录/刷新响应 |
| `auth_models.dart` `AuthToken.accessToken` | **`.toString()` 在字段缺失时得到字符串 `"null"`，会发出 `Bearer null` 请求头，鉴权静默失败** |
| `auth_models.dart` `AuthToken.refreshToken` | 同上 |
| `treehole_screen.dart:1225` 详情页 `comments(id)` | **`initState` 内同步转型，失败即红屏** |

**验证者特别强调的 `accessToken` 风险**（P0 级）：
> `json['accessToken'].toString()` 在字段缺失时得到**字符串 `"null"`**（实测 `isEmpty=false`），会生成 `Bearer null` 请求头，鉴权全链路静默失败，排查成本极高。

### 4.4 其他改进

**`jsonAsList` 收紧异常捕获**（验证者问题 9）：从 `on Object` 改为 `on Exception`，只跳过数据问题（`FormatException`），`Error`（`TypeError`、`NoSuchMethodError`、`ArgumentError` 等编程错误）继续抛出。

### 4.5 新增测试（36 项）

`test/json_safe_test.dart` 覆盖：

| 分组 | 用例数 | 内容 |
|---|---|---|
| `jsonAsInt` | 6 | 整数/浮点截断/字符串数字/布尔/null/空串/**Infinity 不抛异常**/**真实 JSON 溢出** |
| `jsonAsDouble` | 4 | 正常值/null 非法值/**原生 NaN/Infinity 拒绝**/Infinity 字符串拒绝 |
| `jsonAsString` | 4 | 正常值/数字布尔转字符串/null 空串/trim |
| `jsonAsBool` | 4 | 布尔/数字/各种字符串/null 未知值 |
| `jsonAsMap` | 4 | 正常/动态类型/null/OrNull |
| `jsonAsMapList` | 3 | 正常/过滤非 Map/null |
| `jsonAsList` | 4 | 单项容错/**Exception 跳过 vs Error 透传**/null |
| `jsonAsStringList` | 2 | 过滤空值/null |
| 真实场景回归 | 3 | 字段缺失/类型漂移 |

### 4.6 行为变更导致的测试更新

`AuthToken.fromJson` 改用安全取值后**不再抛异常**，导致 `token_refresher_perform_test.dart` 的原断言失败。这是**行为改善**，已更新测试：

```dart
test('载荷字段缺失时不再抛异常（P1-14 后行为变更）', () async {
  // P1-14 把 AuthToken.fromJson 改为安全取值：字段缺失时得到空串/0，
  // 不再抛 TypeError。这避免了"后端少发一个字段就整条刷新链路崩溃"。
  ...
  expect(storage.token, '', reason: '缺失字段应降级为空串');
});
```

---

## 五、自动化测试详情

### 5.1 静态分析

```
$ flutter analyze lib
Analyzing lib...
No issues found! (ran in 1.5s)

$ flutter analyze test
Analyzing test...
No issues found! (ran in 1.1s)
```

### 5.2 单元测试

```
$ flutter test
00:08 +199: All tests passed!
```

**199 项全部通过**，0 失败。

### 5.3 定向测试

```
$ flutter test test/json_safe_test.dart           → 36/36 通过
$ flutter test test/draft_conflict_policy_test.dart → 9/9 通过
$ flutter test test/token_refresher_perform_test.dart → 5/5 通过
```

---

## 六、改动清单

| 文件 | 改动 | 关联 |
|---|---|---|
| `lib/core/utils/json_safe.dart` | **新增**（约 200 行，13 个函数） | P1-14 |
| `lib/core/models/auth_models.dart` | 4 处改安全取值（含 `accessToken` 的 `"null"` 修复） | P1-14 |
| `lib/features/learning/models/daily_quiz.dart` | `itemId` 改安全取值 | P1-14 |
| `lib/features/treehole/screens/treehole_screen.dart` | 详情页 `initState` 转型改安全取值 | P1-14 |
| `lib/features/homework/screens/homework_list_screen.dart` | 草稿策略精细化 + 差异比较 + 异常保护 | P1-12 |
| `lib/features/learning/screens/student_practice_screen.dart` | 草稿 7 天过期清理 | P1-12 |
| `test/json_safe_test.dart` | **新增**（36 项） | P1-14 |
| `test/draft_conflict_policy_test.dart` | **新增**（9 项） | P1-12 |
| `test/token_refresher_perform_test.dart` | 更新 1 项（行为变更） | P1-14 |

---

## 七、遗留项与后续建议

### 🔴 剩余硬转型的替换优先级（验证者建议）

实测剩余 **146 处**（`as num)` 61、`as String` 12、`as List` 42、`as Map` 31），计入 `as num?` 为 295 处。

| 优先级 | 位置 | 风险 |
|---|---|---|
| **P0** | `homework_list_screen.dart:519` `submission as Map?` | `initState` 同步执行，后端发成非 Map 即红屏 |
| **P1** | `exam_practice_screen.dart:74-84` | `json['title'] as String` 等非空硬转，任一缺失即整页空白 |
| **P1** | `session_storage.dart:117` | 本地存储损坏时 `jsonDecode(value) as Map` 抛错，可能导致强制登出 |
| **P1** | `exam_practice_screen.dart:266` | 作答回填失败，已填答案丢失 |
| **P2** | `teacher_mobile_work_screens.dart`（45 处，最多） | 批改/成绩录入，数据敏感 |
| **P2** | `learning_plan_editor_screen.dart`（16 处） | 编辑态数据丢失 |
| **P2** | `daily_quiz.dart` 其余 14 处 | 单题解析 |

按文件 Top 5：`teacher_mobile_work_screens.dart` 45、`exam_practice_screen.dart` 20、`learning_plan_editor_screen.dart` 16、`daily_quiz.dart` 15、`homework_list_screen.dart` 15。

### 🟡 验证者提出的 API 语义建议

| # | 项 | 建议 |
|---|---|---|
| R1 | `jsonAsInt` 对 `bool` 返回 0/1 | 可能掩盖后端 bug（如把 `answered` 误发到 `itemId`）。建议加 `assert` 或 debug 日志 |
| R2 | `jsonAsInt` 对 `Map`/`List` 静默归零 | 同上，缺可观测性 |
| R3 | `jsonAsList` 的 `Exception` 跳过无日志 | 建议 `debugPrint` 记录被跳过的项 |

---

## 八、测试基线

```
flutter analyze lib   → No issues found!
flutter analyze test  → No issues found!
flutter test          → 199 项全部通过
```

**演进**：122 → 128 → 138 → 154 → **199**

---

## 九、P1 阶段总结（14/14 完成）

| 轮次 | 完成任务 | 测试数 |
|---|---|---|
| 首轮 | P1-1、P1-3、P1-4、P1-5、P1-10、P1-11 | 138 |
| 二轮 | P1-8、P1-9 | 138 |
| 三轮 | P1-2、P1-6、P1-7、P1-13 | 154 |
| 四轮 | P1-12、P1-14 | **199** |

### 累计修复的关键问题

| 类别 | 数量 | 代表 |
|---|---|---|
| 独立验证发现的实施者遗漏 | **11 处** | P0-4 深色回归（1.02:1）、P1-9 混合 ABI（能装必崩）、P1-2 `_loadingMore` 卡死、P1-14 批量替换中断 |
| 实施前否决的错误方案 | 1 处 | P1-13 时区叠加偏移会让已逾期显示为未逾期 |
| 实施后修正的过度策略 | 1 处 | P1-12 首版过度丢弃草稿 |

### 方法论沉淀

1. **批量替换脚本必须验证执行结果**：`max()` 异常导致 3/4 的替换静默失败，只有验证者实测调用点数量才发现
2. **测试要覆盖"同一语义的不同类型入口"**：`jsonAsDoubleOrNull` 的字符串路径测了，原生 `double` 路径没测，恰好漏掉真正的漏洞
3. **产品决策要问清边界**：「服务端优先」不等于「禁止在已提交基础上继续编辑」，需按时间戳精细判定
4. **探针脚本优于静态 grep**：`1e999` 经 `jsonDecode` 变 `infinity` 这类行为只能实测发现
