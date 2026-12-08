# P2 测试报告（第二轮：第二批 9 项）

> 报告版本：v1.0
> 测试日期：2026-12-08
> 被测对象：`yudao-app-flutter/`（智慧教育移动端）
> 关联文档：[mobile-optimization-plan.md](mobile-optimization-plan.md) v2.5
> 测试范围：P2-4、P2-5、P2-6、P2-7、P2-8、P2-9、P2-10、P2-11、P2-13
> 前置报告：[p2-test-report-round1.md](p2-test-report-round1.md)

---

## 一、测试结论

**P2 第二批 9 项完成，P2 整体 13/16（P2-12 不适用，剩 P2-14）。独立验证发现 3 处问题，已全部修复。**

| 指标 | 结果 |
|---|---|
| 静态分析（lib/test） | ✅ 均为 **No issues found!** |
| 单元测试 | ✅ **243 项全部通过** |
| P2 进度 | **13/16**（1 项不适用） |
| 独立验证发现 | 3 处 → **全部已修复** |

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
| **P2 二轮** | **243** | **+7 流式缓冲区同步** |

---

## 二、测试环境

| 项 | 值 |
|---|---|
| 操作系统 | macOS 15.7.5 (aarch64) |
| Flutter | 3.41.9 · stable |
| Dart | 3.11.5 |
| 测试文件 | 40 个单元测试（新增 1 个） |

### 2.1 关于"模型切换到 6.1sol 高"

可用模型列表中**仍不存在「6.1sol」**，仅 `magpie/trae-cn/deepseek-v4.1-flash-max`（`low/high/xhigh/max`）。

**实际执行**：`deepseek-v4.1-flash-max` + `reasoning_effort: high`，创建 `verify-p2-batch2` 子代理独立验证。

**本轮验证价值**：grep 出全部 15 处 content 写入点逐一比对，发现 P2-4 漏了 3 条整体替换路径。

---

## 三、P2-4 流式拼接改 StringBuffer ✅（含 3 处失同步修复）

### 3.1 实施内容

**问题**：`_flushTokens` 每 60ms 执行 `'${messages[index].content}$_tokenQueue'`，即每次把已累积的全部内容重新拼成新字符串。回答长度 n、flush 次数 m 时总开销 **O(n·m)**，长回答（上万字）下卡顿可观测。

**修复**：新增 `_answerBuffer`（只追加）+ `_answerBufferIndex`（对应消息下标），flush 时只做一次 `toString()`，拼接成本降为 **O(n)**。

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `_answerBuffer` / `_answerBufferIndex` | 存在 | `:186`、`:189` | ✅ |
| `_appendToAnswer` 仅 index 变化时重建 | 是 | `:1007-1017` | ✅ |
| `_flushTokens` 改用 buffer | 是 | `:1000` | ✅ |
| `_resetAnswerBuffer` 调用点覆盖 | 全部整体替换路径 | **仅 3 处，漏了 3 处** | ❌ → 已修 |

### 3.2 独立验证发现的问题 1：缓冲区漏了 3 条整体替换路径

**验证者的方法**：grep 出全部 **15 处** content 写入点，逐一比对。

**遗漏的 3 处**：

| 位置 | 场景 | 失同步后果 |
|---|---|---|
| `_syncHistoryMetadata` | 服务端返回已保存答案，整体覆盖本地 content | 🔴 **最危险**：`_answerBufferIndex` 仍 == index，下次追加判定 index 相同 → **不重建，直接在旧缓冲上写** → content = 旧全文 + 新 delta，**内容重复** |
| `recoverTurn` 清空错误占位 | `_replaceAssistant(i, '')` | 🟡 buffer 保留旧值 → 重放时旧错误文本"复活" |
| `stop()` 合并队列 | `_replaceAssistant(i, content+queue)` | 🟡 此后再 `recoverTurn` 重放，内容重复 |

**验证者的可达性判定**：
> `_syncHistoryMetadata` 的覆盖分支要求 `generation == _streamGeneration && !sending`。
> `_finishStream` 中 `_finishDisplay()` 已把 `sending=false`，随后 `await _syncHistoryMetadata()`
> —— **该分支在正常收尾流程中真实可达**。不过此时代码通常会走
> `partial.startsWith(assistant.content)` 分支，仅当**本地内容不以服务端内容开头**时
> 才整体替换。因此是**条件触发**的真实缺陷，而非必然触发。

**已修**：
1. `_syncHistoryMetadata` 整体覆盖前补 `_resetAnswerBuffer()`
2. `recoverTurn` 清空错误占位前补
3. `stop()` 改用 `_appendToAnswer` 合并队列 + 补 `_resetAnswerBuffer()`

**新增测试** `test/answer_buffer_sync_test.dart`（**7 项**）：

| 测试 | 验证点 |
|---|---|
| 连续追加得到完整文本 | 正常路径 |
| 切换回答下标会重建缓冲 | index 变化 |
| 路径 1：sync 整体覆盖后追加不重复 | 最危险路径 |
| 路径 2：recoverTurn 清空后追加不复活旧错误 | 错误文本复活 |
| 路径 3：stop() 合并后重置，再追加不重复 | 停止后重放 |
| **反例：不重置会产生重复** | **证明该不变量必要（缺陷形态）** |
| 重置后追加按当前 content 重建 | 不影响其他回答 |

---

## 四、P2-5 Markdown 样式表 static 缓存 ✅（含 2 处修复）

### 4.1 实施内容

`_AgentMarkdown` 的 `MarkdownStyleSheet` 从 `build` 内每次重建改为 `static final` 缓存。

### 4.2 实施中踩的坑（被测试捕获）

**首版用 `Typography.material2021().black` 构造 theme**，导致：
```
'theme.textTheme.bodyMedium?.fontSize != null': is not true.
```

**根因**：`Typography.material2021().black` 是"待应用字体"的裸样式，**`bodyMedium` 没有 `fontSize`**；而 `MarkdownStyleSheet.fromTheme` 内部断言 `theme.textTheme.bodyMedium?.fontSize != null`，一旦为 null 直接抛断言失败、**整段 Markdown 不渲染**。

**修复**：改用 `base.englishLike.merge(base.dense)` 合并出带字号的完整 TextTheme + `TextStyle(fontSize: 14)` 兜底。

**验证者从 SDK 源码确认**：
> `_M3Typography.englishLike.bodyMedium` 含 `fontSize: 14.0`，
> 且 `MarkdownStyleSheet.fromTheme` 的 `assert(theme.textTheme.bodyMedium?.fontSize != null)`
> （style_sheet.dart L102）不会触发。若用裸 `black` 会因 `blackMountainView.bodyMedium`
> **无 fontSize** 而断言失败——该修复规避了一个真实崩溃点。

### 4.3 独立验证发现的问题 2：字体回归

**问题**：原实现用 `Theme.of(context).textTheme`（继承 app 的 `fontFamily: 'Outfit'`），新实现用 `Typography.material2021()` 的裸样式——SDK 的 `_M3Typography` 全部 `inherit: false` **且不带 fontFamily**。

**后果**：Markdown 正文回落到系统默认字体（iOS 上为 SF UI），与全站 Outfit 不一致。

**已修**：`.apply()` 补 `fontFamily: 'Outfit'`。

### 4.4 验证者确认无深色串色问题

> 该页面**本就硬编码浅色**——`backgroundColor: 0xFFF4F7FE`、气泡 `Colors.white`，
> 全文件 `Brightness`/`isDark`/`MobilePalette` **0 引用**。
> 因此浅底深字**可读性正常**，不存在"深色模式下不可读"。

**但需记录**：若未来给该页加深色支持，这个 static 缓存**会成为障碍**（需改为按 brightness 缓存两份）。

---

## 五、P2-6 / P2-7 / P2-8 / P2-9 ✅

| 编号 | 检查点 | 实际 | 结论 |
|---|---|---|---|
| **P2-6** | `_extraItemsLimit` + `removeRange` | `:32` 上限 200，`:101-103` 裁剪 | ✅ |
| **P2-7** | `ListView.builder` 替代 `ListView(children:)`+for | `:367-370`，`itemCount = hasStudents ? n+2 : 2` | ✅ |
| **P2-8** | `_searchDebounce` 250ms + `dispose` 取消 | `:385`、`:390-392`、`onChanged: _onSearchChanged` | ✅ |
| **P2-9** | `flutter_localizations` + delegates + locale | pubspec `:35-36`；main.dart `:71/76-79/80` | ✅ |

**验证者专项确认**：

**P2-7 的 `itemCount` 边界（穷举验证无越界）**：
> `students.isEmpty` → `itemCount=2`；index 0 渲染 header+空态，index 1 命中
> `index == itemCount-1` 走 footer，**student 分支不可达** → **无 RangeError**。
> `students` 非空 → `itemCount=n+2`，student 分支 index ∈ [1,n] → 安全。

**P2-8 的 debounce 安全性**：
> `dispose()` 已 cancel，且回调内 `if (!mounted) return;` 双重防护。
> 页面快速进出**不会**崩。

**P2-9 的 locale 副作用（无）**：
> `Intl.defaultLocale` 在 lib 与 `flutter_localizations` 中**均未设置**，
> 故 20+ 处 `DateFormat('MM-dd HH:mm')` 等**显式模式**不受影响。
> 字体由 app 的 `Outfit` 显式指定，不受 `scriptCategory` 影响。
> 唯一变化：zh 的 `scriptCategory` 为 `dense`，全局文字几何从 `englishLike`
> 切到 `dense`（`textBaseline` 由 alphabetic 变 ideographic），属预期内微调。

**P2-8 的范围说明**：同文件另有 2 处搜索未防抖（`TeacherHomeworkScreen` L2163、`HomeworkSubmissionsScreen` L2724），本次只改 `_TeacherClassDetailScreenState`，与期望一致。

---

## 六、P2-10 MobileFeedback 语义分层 ✅（含补齐）

### 6.1 实施内容

新增 `MobileFeedbackTone`（info/success/failure）+ 三个便捷方法。图标按 tone 区分：
- `success` → `check_circle_outline_rounded`（绿）
- `failure` → `error_outline_rounded`（红）
- `info` → `info_outline_rounded`（蓝）

底色与前景色同步三档区分。

**36 处**错误提示改用 `MobileFeedback.failure(...)`。

### 6.2 独立验证发现的问题 3：只落地了"失败"一侧

**验证者实测**：
> `MobileFeedback.failure(` 36 处，但 `success(`/`info(` **各 0 处**；
> 另有 20 处成功语义文案仍走默认 info tone（显示蓝色 info 图标）。
> **无一处"成功被标成失败"**（36 处均经 catch 校验），故无错误语义，
> 但**成功/中性仍不可区分**，P2-10 目标仅完成一半。

**已修**：**13 处**成功语义提示转为 `MobileFeedback.success(...)`（"已保存""已提交""已删除""已修改""已发布"等）。

**验证者的安全校验**：36 处 failure **全部**位于 `catch` 上下文，脚本 100% 校验通过，**0 处误标**。

---

## 七、P2-11 / P2-13 ✅

| 编号 | 检查点 | 实际 | 结论 |
|---|---|---|---|
| **P2-11** | `table_calendar`、`cupertino_icons` 移除 | pubspec 与 pubspec.lock **均 0 匹配**；lib 内 **全部 0 引用** | ✅ |
| **P2-13** | `treeholePage` 有 category；页面无本地过滤 | `:64`、`:75`；页面仅 `_categoryParam` 传 null | ✅ |

**验证者的隐式依赖确认**：
> 全库 `CupertinoIcons`/`CupertinoActivityIndicator`/`CupertinoButton`/
> `CupertinoPageRoute`/`import 'package:flutter/cupertino.dart'` **全部 0 引用**。
> `GlobalCupertinoLocalizations` 来自 `flutter_localizations`（非 `cupertino_icons`），
> 不受影响。移除安全。

**P2-13 补充说明**：此项已在 P1-2 中顺带完成，本轮仅核实并补标记。

---

## 八、P2-12 不适用（前提有误）

**计划文档原文**："移除 `provider` 依赖 —— 仅 1 处使用，`toggleTheme()` 无调用者"

**实际核查**：
- `main.dart:61` 使用 `ChangeNotifierProvider`
- `mobile_profile_screen.dart:550/553` 使用 `Provider.of<ThemeManager>(context)`
- `toggleTheme()` 已被 P0-4 的「外观」菜单项调用

**结论**：`provider` 是活跃依赖，移除会破坏主题切换。已在文档中标记为 ❌ 不适用。

---

## 九、自动化测试详情

### 9.1 静态分析

```
$ flutter analyze lib
No issues found! (ran in 1.0s)

$ flutter analyze test
No issues found! (ran in 1.0s)
```

### 9.2 单元测试

```
$ flutter test
00:09 +243: All tests passed!
```

**243 项全部通过**。

### 9.3 依赖检查（验证者额外执行）

```
$ flutter pub get           → Got dependencies!
$ flutter pub deps --style=compact → 正常
```
`flutter_localizations` 正确解析为 `[flutter intl path]`，无缺失。移除 2 个死依赖后 `analyze` 与 `test` 双通过。

---

## 十、改动清单

| 文件 | 改动 | 关联 |
|---|---|---|
| `lib/core/services/agent_v2_session_manager.dart` | `_answerBuffer` + `_appendToAnswer` + 3 处 reset | P2-4 |
| `lib/features/agent/screens/agent_v2_chat_screen.dart` | static 样式表 + `englishLike.merge(dense)` + Outfit 字体 | P2-5 |
| `lib/features/learning/screens/learning_hub_screen.dart` | `_extraItemsLimit = 200` | P2-6 |
| `lib/features/teacher/screens/teacher_score_entry_screen.dart` | `ListView.builder` | P2-7 |
| `lib/features/teacher/screens/teacher_mobile_work_screens.dart` | 搜索 250ms 防抖 + dispose | P2-8 |
| `pubspec.yaml` / `lib/main.dart` | `flutter_localizations` + delegates + locale | P2-9 |
| `lib/core/widgets/mobile_feedback.dart` | `MobileFeedbackTone` + 3 个方法 | P2-10 |
| 10 个业务文件 | 13 处成功提示改 `success` | P2-10（验证后补） |
| `pubspec.yaml` | 移除 `table_calendar`、`cupertino_icons` | P2-11 |
| `test/answer_buffer_sync_test.dart` | **新增**（7 项） | P2-4 |

---

## 十一、遗留项与建议

### 🟡 验证者提出的后续建议

| # | 项 | 说明 |
|---|---|---|
| R1 | P2-5 的 static 缓存是深色支持的障碍 | 若未来给 Agent 页加深色，需改为按 brightness 缓存两份 |
| R2 | P2-10 还有约 7 处成功文案未改 | 本轮改了 13 处，剩余可在后续批次收敛 |
| R3 | P2-8 同文件另有 2 处搜索未防抖 | `TeacherHomeworkScreen`、`HomeworkSubmissionsScreen` |
| R4 | Agent 页整页硬编码浅色 | `backgroundColor: 0xFFF4F7FE`、气泡 `Colors.white`，未适配深色（既有设计） |

### 📋 P2 剩余 1 项

**P2-14**：教师批改校验移入对话框 —— 对话框关闭后才校验，输错则分数评语全丢

---

## 十二、测试基线

```
flutter analyze lib   → No issues found!
flutter analyze test  → No issues found!
flutter test          → 243 项全部通过
```

**演进**：122 → 128 → 138 → 154 → 199 → 236 → **243**

---

## 十三、方法论沉淀

1. **"实现正确"≠"调用点覆盖完整"**：P2-4 的 `_appendToAnswer` 逻辑完全正确，但 `_resetAnswerBuffer` 漏了 3 条路径。验证者用"grep 出全部 15 处写入点逐一比对"的方法才发现
2. **SDK 的内部断言要读源码**：`Typography.material2021().black` 的 bodyMedium 没有 fontSize 这件事，只能通过读 `MarkdownStyleSheet.fromTheme` 的断言或看探针输出才能发现
3. **缓存要连带检查隐式依赖**：`Theme.of(context).textTheme` 隐含继承了 `fontFamily: 'Outfit'`，改成 `Typography` 后这个继承断了——视觉回归不报错，只能靠人眼或验证者比对
4. **新 API 要真正接线**：`MobileFeedback.success` 定义了但 0 调用，等于功能没做。验收要看**调用点数**而非"方法是否存在"
5. **反例测试有价值**：`answer_buffer_sync_test.dart` 里那条"不重置会产生重复"的反例，直接展示了缺陷形态，比正向断言更能说明为什么要加 reset
