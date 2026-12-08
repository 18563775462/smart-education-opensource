# P0 修复测试报告（第二轮：P0-4 / P0-5 / P0-6）

> 报告版本：v1.0
> 测试日期：2026-12-07
> 被测对象：`yudao-app-flutter/`（智慧教育移动端）
> 关联文档：[mobile-optimization-plan.md](mobile-optimization-plan.md) v1.4
> 测试范围：P0-4（深色模式）、P0-5（错误态重试）、P0-6（会话过期检测）
> 前置报告：[p0-test-report.md](p0-test-report.md)（第一轮：P0-1/2/3/7/8/9）

---

## 一、测试结论

**3 项 P0 修复全部通过，且修复了独立验证发现的 1 处严重回归。**

| 指标 | 结果 |
|---|---|
| 静态分析 | ✅ `flutter analyze lib` → **No issues found!** |
| 单元测试 | ✅ `flutter test` → **128 项全部通过**（原 122 + 新增 6） |
| 代码事实核对 | ✅ 14 个检查点全部命中 |
| 回归检查 | ⚠️ **发现 1 处新回归 → 已修复并补测试** |
| P0 整体进度 | ✅ **9/9 全部完成** |

### ⚠️ 本轮最重要的发现

**首轮 P0-4 修复引入了比原缺陷更严重的回归**，由独立验证子代理发现：

| 阶段 | 深色模式卡片标题对比度 | 判定 |
|---|---|---|
| 修复前（原始缺陷） | 1.18:1 | ❌ 不可读 |
| 首轮修复后（**引入回归**） | **1.02:1** | ❌❌ 更差，且从"局部文字不可读"扩散为"整页标题不可见" |
| 回归修复后（最终） | **16.75:1** | ✅ AAA |

**根因**：只改了"组件文字色"（`ink` → `inkOf`），未同步"宿主页面画布色"（45 处 `MobilePalette.canvas` 仍写死浅色）。深色下文字变浅、背景却仍是浅色 → 浅色文字落浅色背景。

**教训**：涉及主题/配色的改动**必须同时改前景与背景**，且需要对比度断言兜底。

---

## 二、测试环境

| 项 | 值 |
|---|---|
| 操作系统 | macOS 15.7.5 (aarch64) |
| Flutter | 3.41.9 · channel stable |
| Dart | 3.11.5 (stable) |
| 测试文件 | 29 个单元测试（新增 1 个）+ 1 个集成测试 |
| 分支 | `integration/agent-v2` |

### 2.1 关于"模型切换到 6.1sol 高"

**执行说明**：当前可用模型列表中**仍不存在名为「6.1sol」的模型**。

`list_subagent_models` 返回的可用模型仅：

```
magpie/trae-cn/deepseek-v4.1-flash-max — DeepSeek-V4.1-Flash (Max) · Trae CN
  推理强度：low / high / xhigh / max
```

**实际执行方案**：使用 `deepseek-v4.1-flash-max` + `reasoning_effort: high` 创建独立验证子代理 `verify-p0-round2`，在**不参考实施过程**的前提下重新核对代码并重跑测试。

**本轮验证的价值得到证明**：该子代理发现了实施者遗漏的严重回归（1.02:1 对比度），并给出了精确的 45 处待改位置清单与排期建议。

---

## 三、逐项测试结果

### P0-4 深色模式修复 ✅（含回归修复）

#### 3.1 首轮实施内容

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `MobilePalette` 的 `*Of` 方法 | 6 个 | `inkOf`:86 / `mutedOf`:90 / `canvasOf`:94 / `borderOf`:98 / `skyOf`:102 / `blueOf`:106 | ✅ |
| `MobileSectionCard` 边框 | `borderOf(context)` | L233 | ✅ |
| `MobileSectionTitle` 标题/操作 | `inkOf` / `mutedOf` | L270 / L284 / L289 | ✅ |
| `WorkspaceHeader` | `inkOf`/`mutedOf` | eyebrow L27、返回按钮 L45、标题 L53、副标题 L67 | ✅ |
| `WorkspaceEmpty` | `skyOf`/`blueOf`/`inkOf`/`mutedOf` | L248 / L251 / L258 / L268 | ✅ |
| `dividerTheme` 深色分支 | `dark ?` → `#1F1F1F` | L272-276 | ✅ |
| `circularTrackColor` 深色分支 | `dark ?` → `#282828` | L297-299 | ✅ |
| profile「外观」入口 | 调 `toggleTheme()`，别名 `legacy_provider` | L8 import、L540-549 菜单项 | ✅ |

#### 3.2 独立验证发现的回归

| 问题 | 证据 | 影响 |
|---|---|---|
| **回归 1**：`inkOf` 深色 `#F5F5F5` 落在写死画布 `#F4F7FE` 上 | `canvasOf` 定义但**使用 0 次**；45 处 `backgroundColor: MobilePalette.canvas` 未改 | **27 个页面**深色下标题不可见，对比度 **1.02:1** |
| **回归 2**：`MobileBottomBar` 容器仍 `Colors.white` | `mobile_dashboard_widgets.dart:373` 白底 + L403/L412 已改 `mutedOf`/`blueOf` | 四大角色主界面底部导航对比度**反降**（4.11→2.38、5.17→2.69） |
| **遗留 3**：`WorkspaceMetrics` 指标值写死 `ink` | `mobile_workspace_widgets.dart:109` | 深色卡片上 **1.18:1**（与原始缺陷同级） |
| **遗留 4**：`_ProfileMenuTile` 5 处写死 | `mobile_profile_screen.dart:516+` | 个人中心菜单标题 1.18:1 |

#### 3.3 回归修复内容（同日完成）

| # | 修复 | 数量 |
|---|---|---|
| 1 | `backgroundColor: MobilePalette.canvas` → `canvasOf(context)` | **45 处 / 29 个文件** |
| 2 | `MobileBottomBar` 容器 `Colors.white` → `theme.colorScheme.surface`；描边 → `borderOf`；选中底 `#EAF0FF` → `skyOf` | 3 处 |
| 3 | `WorkspaceMetrics` 指标名/值 `muted`/`ink` → `mutedOf`/`inkOf`；`VerticalDivider` → `borderOf` | 3 处 |
| 4 | `WorkspaceFilters` 背景/前景/边框 4 处 → 主题感知 | 4 处 |
| 5 | `WorkspaceSearch` 文本/hint/图标/填充/边框 5 处 → 主题感知 | 5 处 |
| 6 | `_ProfileMenuTile` 图标底/图标/标题/值/箭头 5 处 → 主题感知 | 5 处 |

**结果**：`mobile_workspace_widgets.dart` 内**已无任何写死 `MobilePalette` 常量**。

#### 3.4 修复后对比度实测（WCAG 2.1 公式）

**背景随主题的组件（背景 `colorScheme.surface` = `#151515`）：**

| 文字角色 | 深色取值 | 对比度 | WCAG AA (4.5:1) | 判定 |
|---|---|---|---|---|
| `inkOf` | `#F5F5F5` | **16.75:1** | AAA | ✅ |
| `mutedOf` | `#A8A8A8` | **7.68:1** | AAA | ✅ |
| `blueOf` | `#6E9BFF` | **6.78:1** | AA | ✅ |
| `blueOf` on `skyOf`(`#1E1E1E`) | `#6E9BFF` | **6.19:1** | AA | ✅ |
| `borderOf` | `#2A2A2A` | 1.27:1 | 非文本装饰线 | ✅ 合理 |

**背景已随主题的页面（画布 = `scaffoldBackgroundColor` = `#0A0A0A`）：**

| 场景 | 对比度 | 判定 |
|---|---|---|
| `inkOf` on 深色画布 | **16.75:1** | ✅ AAA |
| `mutedOf` on 深色画布 | **7.68:1** | ✅ AAA |

---

### P0-5 错误态重试入口 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `WorkspaceEmpty.error` 命名构造 | `onRetry` required | L228-233，类型为非空 `VoidCallback` | ✅ |
| 教师端 `WorkspaceEmpty.error` 数量 | 6 处，均带 `onRetry:` | **恰好 6 处**：L59、L444、L792、L1315、L2615、L3266 | ✅ |
| 全项目错误态缺 `onRetry` | 0 处 | 脚本扫描 25 个调用点，错误态 18 处，**缺 onRetry 的 0 处** | ✅ |

**实施要点**：
- 新增 `WorkspaceEmpty.error` 命名构造函数，把 `onRetry` 设为 **required**，从类型层面杜绝"提示重试却不给入口"
- 教师端 6 处错误态分别接 `_refresh` 或 `_load`
- **核查澄清**：计划文档原估算"12 处缺 onRetry"，AST 全量扫描后确认实际只有 **6 处**（教师端），其余为 2 处本就有 + 10 处属空态（按设计不需要重试）

---

### P0-6 会话过期检测 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `_request` 中 `_headers(` 位置 | 在 `try {` 之后 | `try {` = L252，`_headers(` = L253 → **try 内** | ✅ |
| `_uploadMultipart` 中 `_headers(` 位置 | 在 `try {` 之后 | `try {` = L124，`_headers(` = L126 → **try 内** | ✅ |
| 三处 401 语义一致 | 一致 | 三处均为 `refresh → 递归重试(retryAfterRefresh:false) → 失败则 _markSessionExpired() → rethrow` | ✅ |

**关键逻辑验证**：`_headers()` 在 token 为空时 `throw const ApiException('登录状态已失效，请重新登录', statusCode: 401)`（L314-319）。修复前该异常在 `try` 外抛出，绕过 `on ApiException` 分支 → 既不刷新也不跳登录页。修复后正确进入统一处理路径。

**一处可接受差异**：`_uploadMultipart` 的 401 条件缺 `authenticated` 判断，但该方法签名本就无此参数、且 `_headers` 恒传 `authenticated: true`，语义等价，非缺陷。

---

## 四、自动化测试详情

### 4.1 静态分析

```
$ flutter analyze lib
Analyzing lib...
No issues found! (ran in 1.1s)
```
退出码 **0**，0 error / 0 warning / 0 info。

### 4.2 单元测试

```
$ flutter test
00:07 +128: All tests passed!
```
退出码 **0**，**128 项全部通过**，0 失败、0 跳过。

**相比第一轮增加 6 项**（122 → 128），全部来自新增的深色模式对比度测试。

### 4.3 新增测试文件：`test/dark_mode_contrast_test.dart`

**目的**：为 P0-4 建立自动化回归防线，防止"只改前景不改背景"的同类问题再次发生。

**实现**：用真实 `ThemeData(brightness: dark)` 渲染组件，按 **WCAG 2.1 相对亮度公式**计算对比度并断言。

```dart
double _luminance(Color color) {
  double channel(double v) =>
      v <= 0.03928 ? v / 12.92 : math.pow((v + 0.055) / 1.055, 2.4).toDouble();
  return 0.2126 * channel(color.r) +
      0.7152 * channel(color.g) +
      0.0722 * channel(color.b);
}

double _contrast(Color a, Color b) {
  final la = _luminance(a), lb = _luminance(b);
  final lighter = math.max(la, lb), darker = math.min(la, lb);
  return (lighter + 0.05) / (darker + 0.05);
}
```

**6 项测试**：

| # | 测试 | 断言 |
|---|---|---|
| 1 | 卡片标题在深色卡片上达到 WCAG AA | `MobileSectionTitle` 标题 vs `#151515` ≥ 4.5:1 |
| 2 | WorkspaceEmpty 标题在深色画布上达到 WCAG AA | 标题 vs `#0A0A0A` ≥ 4.5:1 |
| 3 | WorkspaceMetrics 指标值在深色卡片上达到 WCAG AA | 指标值 vs `#151515` ≥ 4.5:1（曾 1.18:1） |
| 4 | `inkOf` 在浅色/深色下返回不同值 | 防止被误改回固定常量；深色必须更亮 |
| 5 | `canvasOf` 跟随 `scaffoldBackgroundColor` | 防止画布色脱离主题 |
| 6 | `blueOf` 深色下比浅色更亮 | 深色主色需提亮以保证对比度 |

**运行结果**：
```
00:00 +0: MobilePalette 深色对比度 卡片标题在深色卡片上达到 WCAG AA
00:00 +1: MobilePalette 深色对比度 WorkspaceEmpty 标题在深色画布上达到 WCAG AA
00:00 +2: MobilePalette 深色对比度 WorkspaceMetrics 指标值在深色卡片上达到 WCAG AA
00:00 +3: 主题感知变体不回归为写死常量 inkOf 在浅色/深色下返回不同值
00:00 +4: 主题感知变体不回归为写死常量 canvasOf 跟随 scaffoldBackgroundColor
00:00 +5: 主题感知变体不回归为写死常量 blueOf 深色下比浅色更亮
00:00 +6: All tests passed!
```

---

## 五、改动清单（第二轮）

| 文件 | 改动 | 关联 |
|---|---|---|
| `lib/core/widgets/mobile_dashboard_widgets.dart` | 新增 6 个 `*Of` 变体；卡片/标题/快捷入口/底部导航主题化 | P0-4 |
| `lib/core/widgets/mobile_workspace_widgets.dart` | `WorkspaceHeader`/`WorkspaceEmpty`/`WorkspaceMetrics`/`WorkspaceFilters`/`WorkspaceSearch` 全部主题化；新增 `WorkspaceEmpty.error` | P0-4、P0-5 |
| `lib/core/widgets/mobile_feedback.dart` | `dividerTheme`、`circularTrackColor` 加深色分支 | P0-4 |
| `lib/features/profile/screens/mobile_profile_screen.dart` | 新增「外观」切换入口；`_ProfileMenuTile` 主题化 | P0-4 |
| `lib/features/teacher/screens/teacher_mobile_work_screens.dart` | 6 处错误态改 `WorkspaceEmpty.error` + `onRetry` | P0-5 |
| `lib/core/network/api_client.dart` | `_headers()` 移入 `try`（`_request` + `_uploadMultipart`） | P0-6 |
| **29 个业务页面文件** | `backgroundColor: MobilePalette.canvas` → `canvasOf(context)`（45 处） | P0-4 回归修复 |
| `test/dark_mode_contrast_test.dart` | **新增**，6 项 WCAG 对比度测试 | P0-4 防线 |

---

## 六、遗留风险与后续建议

### 🟡 已识别但未处理（非本轮范围）

| # | 项 | 数量 | 建议 |
|---|---|---|---|
| R1 | 页面内 `Colors.white` 写死 | **189 处**（lib/） | 需逐页视觉走查甄别；`mobile_feedback.dart` 的 8 处中多数已有 `onDark`/`dark` 守卫，属正确用法 |
| R2 | 页面内其他 `Color(0xFF…)` 浅色 | 核心 3 文件共 30 处 | `feedback` 内多数已有 `dark ?` 守卫 |
| R3 | `RefreshIndicator` 未提到 `FutureBuilder` 外层 | 6 个页面 | 错误态下仍无法下拉刷新，建议作为 P1 独立任务 |
| R4 | 深色模式未做真机视觉验收 | — | 单测只能断言对比度，实际观感需真机确认 |

### 🟢 本轮已闭环

| 项 | 状态 |
|---|---|
| P0-4 深色模式对比度 | ✅ 背景随主题的组件全部 ≥ 4.5:1（AAA/AA） |
| P0-4 主题切换入口 | ✅ 个人中心「外观」可切换并持久化（`ThemeManager` 原有 `SharedPreferences` 存储） |
| P0-5 错误态重试 | ✅ 全项目错误态缺 `onRetry` = 0 处 |
| P0-6 会话过期 | ✅ 三条请求路径语义统一 |
| 回归防线 | ✅ 新增 6 项 WCAG 对比度自动化测试 |

---

## 七、测试基线（供后续对照）

```
flutter analyze lib   → No issues found!   （0 error / 0 warning / 0 info）
flutter test          → 128 项全部通过      （0 失败 / 0 跳过）
```

**第一轮基线为 122 项，本轮增至 128 项**（新增 6 项深色对比度测试）。

后续每次改动后应保持该基线不变。任何新增 info/warning 或测试失败都应视为回归。

---

## 八、P0 阶段总结

| 轮次 | 完成任务 | 测试结果 |
|---|---|---|
| 第一轮 | P0-1、P0-2、P0-3、P0-7、P0-8、P0-9（6 项） | 122 项通过 |
| 第二轮 | P0-4、P0-5、P0-6（3 项）+ 1 处回归修复 | 128 项通过 |
| **合计** | **9/9 全部完成** | **128 项通过** |

### 方法论沉淀

1. **双重验证有效**：实施者自测 + 独立子代理复核，本轮独立验证成功捕获 1 处实施者遗漏的严重回归
2. **测试要覆盖"改动的反面"**：深色模式测试不只断言"文字色变了"，而是断言"文字与背景的对比度达标"——后者才能真正防住回归
3. **改动前景必须同步改动背景**：这是主题化改造的第一原则
4. **AST 脚本优于人工估算**：P0-5 原估算"12 处"，脚本扫描后实际只有 6 处，避免无效改动

### 下一阶段

**P1（14 项）**，建议按此顺序：
1. P1-1 刷新令牌并发竞态（影响用户被无故踢下线）
2. P1-2 树洞分页（首屏 51 请求 → 2）
3. P1-8 / P1-9 R8 + ABI 拆分（159MB → 28MB）
4. P1-3 ~ P1-7 性能项
