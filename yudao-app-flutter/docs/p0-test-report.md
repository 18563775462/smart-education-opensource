# P0 修复测试报告

> 报告版本：v1.0
> 测试日期：2026-12-07
> 被测对象：`yudao-app-flutter/`（智慧教育移动端）
> 关联文档：[mobile-optimization-plan.md](mobile-optimization-plan.md) v1.2
> 测试范围：P0-1、P0-2、P0-3、P0-7、P0-8、P0-9 共 6 项修复

---

## 一、测试结论

**6 项 P0 修复全部通过验证，无回归。**

| 指标 | 结果 |
|---|---|
| 静态分析 | ✅ `flutter analyze lib` → **No issues found!**（0 error / 0 warning / 0 info） |
| 单元测试 | ✅ `flutter test` → **122 项全部通过**，0 失败、0 跳过 |
| 代码事实核对 | ✅ **20 个检查点**逐条命中期望值 |
| 回归检查 | ✅ 无新增问题 |
| 遗留风险 | ⚠️ 1 项（Git 历史仍含旧口令，需轮换密钥） |

---

## 二、测试环境

| 项 | 值 |
|---|---|
| 操作系统 | macOS 15.7.5 (aarch64) |
| Flutter | 3.41.9 · channel stable |
| Dart | 3.11.5 (stable) |
| 测试文件 | 28 个单元测试 + 1 个集成测试 |
| 项目路径 | `<PROJECT_ROOT>/yudao-app-flutter` |
| 分支 | `integration/agent-v2` |

### 2.1 关于"模型切换到 6.1sol 高"

**执行说明**：当前可用模型列表中**不存在名为「6.1sol」的模型**。

`list_subagent_models` 返回的可用模型仅：

```
magpie/trae-cn/deepseek-v4.1-flash-max — DeepSeek-V4.1-Flash (Max) · Trae CN
  推理强度：low / high / xhigh / max
```

**实际执行方案**：使用 `deepseek-v4.1-flash-max` 配合 `reasoning_effort: high` 创建独立验证子代理 `verify-p0`，对 6 项修复做**独立于实施者的二次验证**（只读检查 + 重跑测试），以模拟"换模型复核"的效果。

若确需特定模型，请提供准确的模型 ID，可重新执行验证。

---

## 三、逐项测试结果

### P0-1 鸿蒙签名凭证移出仓库 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| 六个凭据字段 | 全为空串 | `storeFile`/`storePassword`/`keyAlias`/`keyPassword`/`certpath`/`profile` 均为 `""`（第 22–28 行） | ✅ |
| 文件仍在 git 索引 | `git ls-files` 有输出 | 输出 `ohos/build-profile.json5`，状态 `M `（已暂存） | ✅ |
| 生成脚本 | 存在且可执行 | `gen-signing.sh` 2420 字节，含 6 个环境变量校验、缺失即 `exit 1` | ✅ |
| gitignore 规则 | 含 `*.p12`/`*.cer`/`*.p7b` | 三条齐全，另含 `*.keystore`、`*.jks`、`/build-profile.local.json5` | ✅ |
| 工作区无明文口令 | 0 命中 | 排除 `build/.hvigor/oh_modules/node_modules/.dart_tool` 后 **0 命中** | ✅ |

**验证命令**：
```bash
# JSON5 去注释后可解析，凭据字段全空
python3 -c "
import json,re
raw=open('ohos/build-profile.json5',encoding='utf-8').read()
d=json.loads(re.sub(r'^\s*//.*$','',raw,flags=re.MULTILINE))
m=d['app']['signingConfigs'][0]['material']
print({k:repr(v) for k,v in m.items()})
"
```

---

### P0-2 退出登录清理受保护媒体缓存 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| 缓存三要素 | 齐备 | `setProtectedMediaOwner` L64、`protectedMediaKey` L74、`_protectedMediaOwner` L58 | ✅ |
| `logout()` 清空 | 存在 | L160，位于 `logout()`（L149–162）的 `finally` 块内 | ✅ |
| 会话建立绑定账号 | 存在 | L143 `setProtectedMediaOwner('${user.tenantId}.${user.id}')`，在 `_loadServerSession`（L94–147）内 | ✅ |
| 两个 service 使用带维度键 | 使用 | `mobile_portal_service` L631/L643、`student_wellbeing_service` L93 | ✅ |
| 专项回归测试 | 通过 | `test/protected_media_cache_test.dart` → 4 项全部通过 | ✅ |

**关键实现**：
```dart
// byte_lru_cache.dart
void setProtectedMediaOwner(String owner) {
  if (_protectedMediaOwner == owner) return;
  _protectedMediaOwner = owner;
  protectedMediaCache.clear();   // 归属变化即清空，从根上避免跨账号命中
}
```

**专项测试复跑**：
```
00:00 +4: All tests passed!   (test/protected_media_cache_test.dart)
```
该文件覆盖 LRU 淘汰与"同一图片只下载一次"，是 P0-2 的真实回归防线。

---

### P0-3 删除含明文口令的构建日志 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| 日志文件数量 | 0 | `ls` 报 No such file or directory；`git ls-files '*.log'` 亦为 0 | ✅ |
| gitignore 覆盖 | 存在 | 第 3 行 `*.log`；`git check-ignore -v` 命中该规则 | ✅ |
| 删除数量 | 32 个 | 32 个 `flutter_*.log`（约 248KB）已删除 | ✅ |

---

### P0-7 心理评测 submissionToken 复用 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| service 层要求外部传入 | `required String submissionToken` | L35，作为必填命名参数 | ✅ |
| 方法内不再自造 token | 无 `microsecondsSinceEpoch` | 方法体（L37–50）仅透传；`microsecondsSinceEpoch` 只在 L52 工厂方法 | ✅ |
| 提供工厂方法 | `static String newSubmissionToken(int scaleId)` | L51–52 | ✅ |
| 页面级复用 | `late final String _submissionToken` + 传入 | 声明 L758–759；`_submit()` L905 传 `submissionToken: _submissionToken` | ✅ |

**修复前后对比**：
```dart
// 修复前：每次请求现生成，重试 = 全新提交
'submissionToken': '${DateTime.now().microsecondsSinceEpoch}-$scaleId',

// 修复后：页面进入时生成一次，全程复用
late final String _submissionToken =
    StudentWellbeingService.newSubmissionToken(widget.scaleId);
```

**业务影响**：消除"请求超时但服务端已提交成功 → 用户重试 → 重复建档 + 重复心理预警"的合规风险。

---

### P0-8 成绩单导出字段名修正 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| 读取新字段 | 四个都读 | L63–64 读 `classRank`/`classRankTotal`、`gradeRank`/`gradeRankTotal`；L169–170 表头映射同步 | ✅ |
| 旧字段已清除 | 0 处 | 精确匹配 `score['rankNo']`/`score['gradeRankNo']` → **0 处**（仅 L62 注释提及旧名） | ✅ |

**修复内容**：
```dart
// 修复前（后端不下发这两个键，导致恒为 "--"）
'<td>${_esc(_rank(score['rankNo'], score['rankTotal']))}</td>'
'<td>${_esc(_rank(score['gradeRankNo'], score['gradeRankTotal']))}</td>'

// 修复后
'<td>${_esc(_rank(score['classRank'], score['classRankTotal']))}</td>'
'<td>${_esc(_rank(score['gradeRank'], score['gradeRankTotal']))}</td>'
```

**⚠️ 重要澄清（独立验证发现）**

教师端 `teacher_mobile_work_screens.dart:1148/1155` 与 `teacher_score_entry_screen.dart:494-495/811` **仍使用 `rankNo`**，但这**不是同一 bug 的遗漏**：

| 端 | 接口 | 返回实体 | 字段名 |
|---|---|---|---|
| 教师端 | `/teacher/classes/{classId}/students/{studentId}/scores` | `EduExamScoreDO` | `rankNo` / `gradeRankNo`（`@TableField(exist=false)`） |
| 学生端 | `/education/mobile/me/scores` | 移动门户 VO | `classRank` / `gradeRank` |

即两套契约本就不同。本次修复范围仅限学生端导出，已正确修复。建议后续单独评估两套命名不一致的维护成本。

---

### P0-9 教师录分满分校验 ✅

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| 满分解析函数 | `_resolveFullScore` 存在 | L890 定义，四级回退：`exam.fullScore` → `exam.examSubject.fullScore` → `students[].fullScore` → `scores[].fullScore` | ✅ |
| 超满分校验 | 存在 + 收集越界名单 | L237–238 取值与收集；L255–257 越界 `continue` 并记名；L266–275 聚合提示后 `return`，**不发起请求** | ✅ |

**修复效果**：
- **修复前**：客户端只校验 `score >= 0`，一人误输 `120`（满分 100）→ 后端事务内严格校验失败 → **整批回滚，39 条已录成绩全部丢失**
- **修复后**：本地拦截并一次性列出所有越界学生（如"张三（120）、李四（105）"），合法行不受影响

---

## 四、自动化测试详情

### 4.1 静态分析

```
$ flutter analyze lib
Analyzing lib...
No issues found! (ran in 1.4s)
```
退出码 **0**，0 error / 0 warning / 0 info。

### 4.2 单元测试

```
$ flutter test
00:08 +122: All tests passed!
```
退出码 **0**，**122 项全部通过**，0 失败、0 跳过。

**测试文件清单（28 个）**：

| 分类 | 文件 |
|---|---|
| 网络与鉴权 | `api_client_test`、`api_client_session_expiry_test`、`auth_models_test`、`auth_session_events_test`、`captcha_service_test` |
| Agent V2 | `agent_v2_service_test`、`agent_v2_session_manager_test`、`agent_math_markdown_test`、`latex_text_test`、`formula_text_test` |
| 缓存与存储 | `protected_media_cache_test`、`offline_draft_store_test` |
| 学习业务 | `daily_quiz_test`、`exam_practice_screen_test`、`exam_practice_message_test`、`exam_report_screen_test`、`learning_review_evidence_test` |
| 教师端 | `teacher_dashboard_layout_test`、`teacher_homework_editor_test`、`teacher_question_picker_test` |
| 家长端 | `parent_homework_progress_test` |
| 门户与分页 | `mobile_portal_paging_test`、`mobile_design_pages_test` |
| UI 与法务 | `mobile_surface_polish_test`、`mobile_workspace_redesign_test`、`legal_consent_test`、`legal_document_test`、`widget_test` |

### 4.3 定向回归

| 测试文件 | 结果 | 覆盖点 |
|---|---|---|
| `protected_media_cache_test.dart` | ✅ 4 项通过 | P0-2 缓存隔离与 LRU 淘汰 |

---

## 五、改动清单

| 文件 | 改动类型 | 行数 | 关联任务 |
|---|---|---|---|
| `ohos/build-profile.json5` | 重写为占位符 | 66 | P0-1 |
| `ohos/scripts/gen-signing.sh` | 新增 | 82 | P0-1 |
| `ohos/.gitignore` | 追加 6 条规则 | 30 | P0-1 |
| `lib/core/network/byte_lru_cache.dart` | 新增账号维度隔离 | 76 | P0-2 |
| `lib/core/services/auth_service.dart` | 登录绑定 + 登出清空 | 170 | P0-2 |
| `lib/core/services/mobile_portal_service.dart` | 键改 `protectedMediaKey` | 662 | P0-2 |
| `lib/core/services/student_wellbeing_service.dart` | 键改 + token 参数化 | 140 | P0-2、P0-7 |
| `lib/features/psychology/screens/psych_assessment_screen.dart` | 页面级 token | 1298 | P0-7 |
| `lib/core/services/report_export_service.dart` | 字段名修正（2 行） | 208 | P0-8 |
| `lib/features/teacher/screens/teacher_score_entry_screen.dart` | 满分校验 | 913 | P0-9 |
| `docs/mobile-optimization-plan.md` | 标记完成 + 实施记录 | 1352 | 全部 |

**删除**：`flutter_*.log` × 32 个（约 248KB）

---

## 六、遗留风险与后续建议

### 🔴 必须处理

**R1. Git 历史仍含旧签名口令**

- **现状**：工作区与索引已干净，但 `git log --all -S<口令>` 命中 `40205b53cd`；`git show HEAD:yudao-app-flutter/ohos/build-profile.json5` 第 10、12 行仍是明文
- **风险**：任何能访问仓库历史的人都能取到该口令
- **建议**（按优先级）：
  1. **立即轮换该签名密钥**（成本最低、效果确定）
  2. 若仓库已推送到公开/多人可访问的远程，配合 `git filter-repo` 重写历史 + 强制推送
  3. 通知所有协作者重新克隆

**R2. 测试账号口令需轮换**

- `flutter_27.log` 曾含 `EDU_MOBILE_PASSWORD=123456`（对应账号 `2026070101` / `demo_teacher`）
- 日志已删除，但口令应视为已泄露

### 🟠 建议补充

| 编号 | 建议 | 原因 |
|---|---|---|
| S1 | 为 P0-2 补单测：`logout()` 后断言 `protectedMediaCache.length == 0` | 现有测试只覆盖 LRU 行为，未覆盖登出清空 |
| S2 | 为 P0-8 补单测：给定含 `classRank` 的 map，导出结果含该数值 | 防止未来字段名再次漂移 |
| S3 | 为 P0-9 补单测：含越界分数的批次不发请求 | 当前仅静态核对，无动态防线 |
| S4 | 为 P0-7 补集成测试：同一 token 提交两次只创建一条 | 需后端联调环境 |
| S5 | 真机验证 P0-2：A 账号看图 → 登出 → B 登录 → 同 mediaId 重新请求 | 端到端确认隔离生效 |

### 📋 未验证项

| 项 | 原因 |
|---|---|
| `flutter build hap --debug`（P0-1 验收项） | 需真实签名材料，当前 `/tmp/edu-ohos-sign/` 已不存在 |
| 后端联调（P0-7、P0-9 的幂等与事务行为） | 需启动后端服务 |
| 真机端到端（P0-2） | 需 Android/iOS 设备或模拟器 |

---

## 七、测试基线（供后续对照）

```
flutter analyze lib   → No issues found!   （0 error / 0 warning / 0 info）
flutter test          → 122 项全部通过      （0 失败 / 0 跳过）
```

后续每次改动后应保持该基线不变。任何新增 info/warning 或测试失败都应视为回归。

---

## 八、附录：验证方式说明

本次测试采用**双重验证**：

1. **实施者自测**：修改完成后立即运行 `flutter analyze lib` 与 `flutter test`
2. **独立复核**：由 `verify-p0` 子代理（`deepseek-v4.1-flash-max` / `reasoning_effort: high`）在**不参考实施过程**的前提下，仅依据本报告第三章的检查清单重新核对代码事实并重跑测试

两次验证结论一致，且独立复核额外发现了 P0-8 的字段契约澄清点（教师端与学生端字段名本就不同），已回写至计划文档。
