# P2 测试报告（第一轮：首批 5 项）

> 报告版本：v1.0
> 测试日期：2026-12-08
> 被测对象：`yudao-app-flutter/`（智慧教育移动端）
> 关联文档：[mobile-optimization-plan.md](mobile-optimization-plan.md) v2.3
> 测试范围：P2-1、P2-2、P2-3、P2-15、P2-16
> 前置报告：[p1-test-report-round4.md](p1-test-report-round4.md)

---

## 一、测试结论

**P2 首批 5 项完成。独立验证发现 6 处问题（3 项应修 + 3 项后续建议），应修项已全部修复。**

| 指标 | 结果 |
|---|---|
| 静态分析（lib/test） | ✅ 均为 **No issues found!** |
| 单元测试 | ✅ **236 项全部通过** |
| P2 进度 | **5/16** |
| 独立验证发现 | 6 处 → **全部应修项已修复** |

### 测试数量演进

| 阶段 | 测试数 | 增量 |
|---|---|---|
| P0 首轮 | 122 | 原有 |
| P0 二轮 | 128 | +6 深色对比度 |
| P1 首轮 | 138 | +10 TokenRefresher |
| P1 二轮 | 138 | （构建配置） |
| P1 三轮 | 154 | +10 时区 + 6 分页 |
| P1 四轮 | 199 | +36 JSON + 9 草稿 |
| **P2 首轮** | **236** | **+28 错误文案 + 9 作业状态一致性** |

---

## 二、测试环境

| 项 | 值 |
|---|---|
| 操作系统 | macOS 15.7.5 (aarch64) |
| Flutter | 3.41.9 · stable |
| Dart | 3.11.5 |
| 测试文件 | 38 个单元测试（新增 2 个） |

### 2.1 关于"模型切换到 6.1sol 高"

可用模型列表中**仍不存在「6.1sol」**，仅 `magpie/trae-cn/deepseek-v4.1-flash-max`（`low/high/xhigh/max`）。

**实际执行**：`deepseek-v4.1-flash-max` + `reasoning_effort: high`，创建 `verify-p2-batch1` 子代理独立验证。

**本轮验证价值**：发现 P2-3 的状态码映射在真实链路上是**死代码**（测试给的是虚假信心），以及 `dispose()` 是"埋雷"。

---

## 三、P2-1 ApiClient 单例化 + dispose() ✅

### 3.1 实施内容

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `static final ApiClient shared` | 存在 | `api_client.dart:38` | ✅ |
| `dispose()` 调 `close(force: true)` + `_http?.close()` | 存在 | `:48-53` | ✅ |
| `_disposed` 幂等保护 | 存在 | `:41`、`:49` | ✅ |
| 5 处默认参数改 shared | 是 | `student_wellbeing`、`portal_dashboard`、`exam_practice`、`mobile_portal`、`student_classroom`（2 处） | ✅ |
| `ApiClient()` 字面量剩余 | 0 | **0 处**（仅单例定义自身） | ✅ |

### 3.2 独立验证发现的问题（已修）

**问题 6：P2-1 只完成一半**

验证者指出：`ApiClient()` 字面量归零，但 3 处仍走 `ApiClient(storage: ...)` 各建一个 Dio：
- `auth_service.dart:19` —— `resolvedStorage` 恒非空，**每次 `AuthService()` 都新建 Dio**
- `leave_service.dart:37`、`agent_v2_service.dart:22` —— `storage` 通常为 null

**已修**：`LeaveService`、`AgentV2Service` 在 `storage == null` 时改用 `ApiClient.shared`。
`AuthService` 保留带参构造（`resolvedStorage` 恒非空，需绑定特定 storage，属合理设计）。

**问题 4：`dispose()` 是"埋雷"（验证者重点警告）**

验证者的实测：
```
dio 的 IOHttpClientAdapter.close() 把 _closed 永久置位（io_adapter.dart:252），
fetch 入口直接 throw StateError。
实测 dispose 后请求抛 ApiException('无法连接服务器：…
  Dio can't establish a new connection after it was closed…')，
再经 userMessage 被兜成 "加载失败，请稍后重试"
—— 也就是全 App 静默断网，用户只看到通用错误。
```

验证者强调：
> 谁应该调：**只能是进程终止级**，绝不能挂到"退出登录 / 切后台"。
> 目前 `lib/`、`test/`、`integration_test/` 中 **dispose() 调用点 = 0**，
> 所以当前无活跃 bug，但这颗雷已经埋好。

**已修**：
1. 文档明确标注"⚠️ **不可逆**，只能进程级调用，对 `shared` 实例尤其不要调用"
2. 新增 `_ensureUsable()`，在 `_request`/`_uploadMultipart` 入口检查 `_disposed`，
   抛出明确错误 `'客户端已释放，请重新创建后重试'` 而非让 dio 抛难懂的 `StateError`

---

## 四、P2-2 内联 Service 提前取 Future ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| homework `future:` 不再内联 | 已改 | `bytesFuture` 在 `:867`，`showDialog` 在 `:869` | ✅ |
| teacher 同处理 | 已改 | `bytesFuture` 在 `:2569`，`showDialog` 在 `:2571` | ✅ |
| **`bytesFuture` 严格前置** | 必须 | 两处行号均严格前置 | ✅ |

**实测 `MobilePortalService()` 共 41 处，但只有 2 处在 `FutureBuilder` 的 `future:` 里**——这类写法每次重建都会新建 Service 并**重复发起下载请求**。其余 39 处是方法体内单次调用，配合 P2-1 的 shared 实例后不再产生额外连接池。

**验证者提出的整洁性建议（未处理）**：两处仍 `new` 了 Service 而非复用已有 `_service`；teacher 版错误文案硬编码 `'附件读取失败，请稍后重试'`，homework 版用 `userMessage(...)`，不统一。

---

## 五、P2-3 统一错误文案映射 ✅（含 2 处严重问题修复）

### 5.1 实施内容

新增 `lib/core/utils/error_messages.dart`，`userMessage(error, {action})` / `errorReason(error)`。

归类优先级：
1. `ApiException` 的明确错误码（400/401/403/404/409/429/5xx）→ 固定友好文案
2. 服务端业务提示（非技术性）→ 原样透出
3. 网络类异常 → "网络连接不可用"
4. 超时 → "请求超时"
5. TLS 握手失败 → "安全连接失败"
6. JSON 格式异常 → "数据格式异常"
7. 兜底 → "请稍后重试"（**绝不透出原始 `toString()`**）

**替换 42 处展示点**（19 个文件），`userMessage(` 调用点达 **43 处 / 18 个文件**。

### 5.2 独立验证发现的问题 1：状态码映射是死代码（严重）

**验证者的关键发现**：

> `GlobalExceptionHandler` 未使用 `@ResponseStatus`，`ServletUtils.writeJSON` 也不设
> HTTP status → 业务错误一律 **HTTP 200 + body.code**。
> `_unwrapDio` 因此构造出 `ApiException(msg, code: xxx, statusCode: 200)`，
> 而 `_byStatusCode` 是 `final status = statusCode ?? code;` ——
> `statusCode` 非空（200），`code` 永远用不上。

**实测**：
```
code=401, statusCode=200 -> "后端业务文案"   （期望：登录状态已失效）
code=500, statusCode=200 -> "后端业务文案"   （期望：服务暂时不可用）
code=500, statusCode=500 -> "服务暂时不可用，请稍后重试"  ✅
```

**验证者还指出测试的虚假信心**：
> `test/error_messages_test.dart` 的"HTTP 状态码映射"组直接构造
> `ApiException(statusCode: 401)` 而**不带 `statusCode: 200`**，
> 所以测试通过但给出虚假信心。

**已修**：
```dart
// 判据优先用 code 而非 statusCode
final status = (code != null && code > 0) ? code : statusCode;
```

新增回归测试：
```dart
test('真实链路：HTTP 200 + body.code 仍按 code 映射（回归）', () {
  for (final entry in <int, String>{401: '登录状态已失效，请重新登录', ...}.entries) {
    final error = ApiException('服务端原始文案', code: entry.key, statusCode: 200);
    expect(errorReason(error), entry.value);
  }
});
```

### 5.3 独立验证发现的问题 2：仍泄露网络原始报文

**验证者的实测**：

| 输入 | 输出 | 判定 |
|---|---|---|
| `无法连接服务器：Connection refused` | 原样 | ❌ **泄露** |
| `无法连接服务器：Connection closed before full header...` | 原样 | ❌ **泄露** |
| `无法连接服务器：Connection reset by peer` | 原样 | ❌ **泄露** |
| `无法连接服务器：…errno = 61` | `请稍后重试` | ✅（靠 `errno`） |

**原因**：`_looksTechnical` 关键词表**不含** `Connection refused/closed/reset`，
而 `ApiException.message` 来自 `_send` 的 `'无法连接服务器：${error.message}'`。

**同时验证者指出误伤**：

| 输入 | 输出 | 判定 |
|---|---|---|
| `No Error, 提交成功` | `请稍后重试` | ❌ 误伤 |
| `参数不能为null，请检查` | `请稍后重试` | ❌ 误伤 |

原因：`'Error'` 大小写不敏感匹配会命中正常英文；`null` 这个 needle 过于宽松。

**已修**：补充 6 个网络关键词，移除过宽的 `null`：
```dart
'Connection refused',
'Connection closed',
'Connection reset',
'Failed host lookup',
'No route to host',
'Broken pipe',
```

新增回归测试断言三种网络报文均不透出。

### 5.4 新增测试（28 项）

覆盖：业务提示透传、技术提示替换、URL/package 识别、HTTP 状态码映射（7 项）、
**真实链路 HTTP 200 + body.code（新增回归）**、网络异常识别（7 项）、
**网络原始报文不透出（新增回归）**、兜底不泄露、`userMessage` 拼接（4 项）。

---

## 六、P2-15 学习中心 `_loadingMore` 按分区 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `Set<int> _loadingSections` | 是 | `:34`，全文件无 `_loadingMore` | ✅ |
| `_loadMore` 入口按分区守卫 | 是 | `:62` | ✅ |
| **代次失配分支也复位** | 必须 | `:83-87`（吸取 P1-2 教训） | ✅ |
| 按钮 onPressed/icon/label 按分区 | 三者 | `:217`/`:220`/`:228` | ✅ |
| `_load()` 重置时清空 | 是 | `:49` | ✅ |

### 独立验证发现的问题 3：成功分支用 `clear()` 越权（已修）

验证者指出的序列：
```
1. 分区 A 点"加载更多" → {A}
2. 请求在途时切到分区 B（守卫只查 B，放行）
3. B 点"加载更多" → {A,B}，两个请求同时在途
4. A 先返回 → clear() 把 B 的 loading 标记也抹掉
5. B 按钮提前恢复可点，用户再点 → 同一 pageNo 二次请求
   → _extraItems 重复追加 + _nextPage 被推两次（跳过一页）
```

**已修**：成功分支 `clear()` → `remove(section)`。

---

## 七、P2-16 家长"待完成"区分逾期 ✅（含口径统一）

### 7.1 实施内容

原先 `pending = _homeworks.length - submitted`，把已逾期未交也算"待完成"。
改为分别统计 `pending` 与 `overdue`，并考虑 `allowLate`。

UI：指标卡显示"待完成/逾期"双值，摘要文案追加"· 已逾期 N 份"。

### 7.2 独立验证发现的问题 5：与作业列表页口径不一致（已修）

**验证者指出**：
```dart
// homework_list_screen.dart:199-205 —— 完全不看 allowLate
int _homeworkState(Map<String, dynamic> item) {
  final submission = item['submission'];
  if (submission is Map) return (submission['status'] as num?)?.toInt() == 2 ? 2 : 1;
  final deadline = parseServerDateTime(item['deadline']);
  return deadline != null && deadline.isBefore(DateTime.now()) ? 3 : 0;
}
```

> 同一份"已过期但允许迟交"的作业：列表页显示 **已逾期**，家长首页却计入 **待完成**。
> 家长与孩子在两个页面看到的数字互相矛盾。

**验证者补充的小瑕疵**：
> `parent_dashboard_screen.dart:224` 的 `pendingHomework` 仍取"任意未提交的第一条"，
> 未按新的 pending 集合过滤，因此"待完成：<标题>"可能展示一条**已逾期**作业。

**已修**：
1. `_homeworkState` 统一考虑 `allowLate`（过期但可迟交 → 待完成）
2. `pendingHomework` 也过滤掉已逾期作业
3. 新增 `test/homework_state_consistency_test.dart`（**9 项**）锁定口径

**新增测试的关键断言**：
```dart
test('全部逾期时待完成为 0', () {
  ...
  expect(counts.pending, 0, reason: '修复前这里会是 3（把逾期也算待完成）');
  expect(counts.overdue, 3);
});
```

---

## 八、自动化测试详情

### 8.1 静态分析

```
$ flutter analyze lib
No issues found! (ran in 0.9s)

$ flutter analyze test
No issues found! (ran in 1.1s)
```

验证者额外跑了 `flutter analyze integration_test` → 也是 `No issues found!`。

### 8.2 单元测试

```
$ flutter test
00:09 +236: All tests passed!
```

**236 项全部通过**。

### 8.3 定向测试

```
$ flutter test test/error_messages_test.dart          → 28/28
$ flutter test test/homework_state_consistency_test.dart → 9/9
```

---

## 九、改动清单

| 文件 | 改动 | 关联 |
|---|---|---|
| `lib/core/network/api_client.dart` | 新增 `shared`、`dispose()`、`_ensureUsable()` | P2-1 |
| `lib/core/services/student_wellbeing_service.dart` 等 5 处 | 默认参数改 `ApiClient.shared` | P2-1 |
| `lib/features/leave/leave_service.dart`、`agent_v2_service.dart` | `storage == null` 时用 shared | P2-1（验证后补） |
| `lib/features/homework/screens/homework_list_screen.dart` | `bytesFuture` 前置；`_homeworkState` 考虑 `allowLate` | P2-2、P2-16 |
| `lib/features/teacher/screens/teacher_mobile_work_screens.dart` | `bytesFuture` 前置 | P2-2 |
| `lib/core/utils/error_messages.dart` | **新增**（约 140 行） | P2-3 |
| 18 个业务文件 | 42 处 `$error` → `userMessage(...)` | P2-3 |
| `lib/features/learning/screens/learning_hub_screen.dart` | `_loadingSections` 集合；`remove(section)` | P2-15 |
| `lib/features/parent/screens/parent_dashboard_screen.dart` | pending/overdue 分离；`pendingHomework` 过滤 | P2-16 |
| `test/error_messages_test.dart` | **新增**（28 项） | P2-3 |
| `test/homework_state_consistency_test.dart` | **新增**（9 项） | P2-16 |

---

## 十、遗留项与后续建议

### 🟡 验证者提出的后续建议（已记录，未处理）

| # | 项 | 说明 |
|---|---|---|
| R1 | `SessionStorage._read` 不 catch `MissingPluginException` | 单例化把这个坑的爆炸半径从"单个 Service"扩大到"全局" |
| R2 | `userMessage` 无条件拼 `'$action失败，'` | 会产出"提交失败，登录状态已失效"这类双重否定感文案 |
| R3 | `agent_v2_service` 自建 `http.Client()` 且无 `dispose()` | 资源所有权未闭环 |
| R4 | 剩余 5 处 `$error` 直展示 | 存量（`treehole:871`、`mobile_timetable:465`、`exam_schedule:475`、`daily_quiz:456`、`teacher_homework_editor:329`），本轮未新增 |
| R5 | P2-2 两处仍 `new` Service | 配合 shared 后代价已很小，属整洁性问题 |
| R6 | teacher/homework 附件错误文案不统一 | 一处硬编码、一处用 `userMessage` |

### 📋 P2 剩余 11 项

P2-4（流式拼接 O(n²)）、P2-5（Markdown 样式表）、P2-6（`_extraItems` 上限）、
P2-7（录分页 builder）、P2-8（搜索 debounce）、P2-9（localizations）、
P2-10（反馈语义分层）、P2-11（死依赖）、P2-12（移除 provider）、
P2-13（树洞分类服务端）、P2-14（批改校验时机）

---

## 十一、测试基线

```
flutter analyze lib   → No issues found!
flutter analyze test  → No issues found!
flutter test          → 236 项全部通过
```

**演进**：122 → 128 → 138 → 154 → 199 → **236**

---

## 十二、方法论沉淀

1. **测试可能给出虚假信心**：P2-3 的状态码测试构造了 `statusCode: 401`，但真实链路是 `statusCode: 200 + code: 401`。验证者通过读后端 `GlobalExceptionHandler` 才发现映射是死代码
2. **"提供了能力"≠"能力安全"**：`dispose()` 实现正确，但它是不可逆的全局开关，零调用点不等于没风险——需要文档约束 + 误用防护
3. **跨页面口径必须用测试锁定**：`allowLate` 在三个地方（列表页状态机、详情页 `canSubmit`、家长统计）含义应一致，只有测试能防止再次漂移
4. **修复一个串台可能引入另一个**：P2-15 把 `bool` 改成 `Set` 解决了跨分区串台，但成功分支的 `clear()` 又制造了新的越权问题
