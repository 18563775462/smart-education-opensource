# P1 修复测试报告（第二轮：P1-8 / P1-9 构建与包体积）

> 报告版本：v1.0
> 测试日期：2026-12-07
> 被测对象：`yudao-app-flutter/`（智慧教育移动端）
> 关联文档：[mobile-optimization-plan.md](mobile-optimization-plan.md) v1.8
> 测试范围：P1-8（R8 混淆与资源压缩）、P1-9（ABI 拆分）
> 前置报告：[p1-test-report.md](p1-test-report.md)、[p0-test-report-round2.md](p0-test-report-round2.md)

---

## 一、测试结论

**P1-8、P1-9 已完成，包体积 73MB → 22.9MB（-69%）。**

但本轮经历了一次**严重回退**：首轮 ABI 配置产出"能安装但启动崩溃"的包，由独立验证捕获并修复。

| 指标 | 结果 |
|---|---|
| 静态分析（lib/test） | ✅ 均为 **No issues found!** |
| 单元测试 | ✅ **138 项全部通过** |
| dex 收敛 | ✅ 15 个 / 22.9MB → **1 个 / 3.5MB**（-85%） |
| APK 体积 | ✅ 73MB → **22.9MB**（**-69%**） |
| Dart 混淆 | ✅ 明文路径 **77 → 0** 条 |
| ABI 自洽性 | ✅ 仅 arm64，三个 `.so` 齐全 |
| release 可构建 | ✅ 修复了一个**长期潜伏的构建缺陷** |

---

## 二、测试环境

| 项 | 值 |
|---|---|
| 操作系统 | macOS 15.7.5 (aarch64) |
| Flutter | 3.41.9 · channel stable |
| Dart | 3.11.5 |
| AGP | 8.9.1 |
| Gradle | 9.7.1 |
| JDK | OpenJDK 25 |
| 测试文件 | 31 个单元测试 + 1 个集成测试 |

### 2.1 关于"模型切换到 6.1sol 高"

**执行说明**：可用模型列表中**仍不存在「6.1sol」**。

可用模型仅 `magpie/trae-cn/deepseek-v4.1-flash-max`（推理强度 `low/high/xhigh/max`）。

**实际执行**：使用 `deepseek-v4.1-flash-max` + `reasoning_effort: high` 创建 `verify-p1-build` 子代理做独立验证。

**本轮验证价值极高**：它用一个 Gradle init script 探针**实测出配置解析后的真实值**，证明我的 ABI 配置完全失效，并发现产出的包会导致启动崩溃。

---

## 三、P1-8 R8 混淆与资源压缩 ✅

### 3.1 配置核对

| 检查点 | 期望 | 实际 | 结论 |
|---|---|---|---|
| `proguard-rules.pro` 存在 | 存在 | 90 行 | ✅ |
| keep `io.flutter.**` | 有 | 4 处（含 embedding/plugins/plugin.common） | ✅ |
| keep `cn.iocoder.yudao.education.**` | 有 | 1 处（MainActivity + MethodChannel） | ✅ |
| keep `org.apache.tika.**` | 有 | 1 处 + `-dontwarn`（file_picker 传递依赖） | ✅ |
| keep `com.it_nomads.fluttersecurestorage.**` | 有 | 1 处（JNI 访问 AndroidKeyStore） | ✅ |
| `-keepattributes` | 含 Annotation/Signature | 6 条（含 InnerClasses/EnclosingMethod/Exceptions） | ✅ |
| release `isMinifyEnabled = true` | 有 | `build.gradle.kts:96` | ✅ |
| release `isShrinkResources = true` | 有 | `:97` | ✅ |
| release `proguardFiles(...)` | 两个文件 | `proguard-android-optimize.txt` + `proguard-rules.pro` | ✅ |
| debug 显式关闭 | 有 | `:105-106` | ✅ |

**R8 实际生效的三方交叉证据**：

1. `build/app/outputs/mapping/release/mapping.txt` 存在（25MB）
2. `configuration.txt` 显示三份规则文件全部被加载（`proguard-android-optimize.txt-8.9.1`、`flutter_proguard_rules.pro`、项目 `proguard-rules.pro`）
3. `seeds.txt` 中 keep 规则实际命中：`MainActivity` 20 条、`FlutterActivity` 250 条、`fluttersecurestorage` 161 条、`org.apache.tika` **5003 条**

**dex 收敛实测**：

| 项 | 改动前 | 改动后 |
|---|---|---|
| dex 数量 | 15 个 | **1 个** |
| dex 总体积 | 22.9MB | **3.5MB**（3,704,488 B） |
| 版本 | 多 dex | dex.037 |

### 3.2 独立验证指出的两个必须补齐项

#### (1) Dart 侧此前零混淆 — 已修复

**问题**：R8 只混淆 Java/Kotlin。从 `libapp.so` 提取字符串可见：
- `package:yudao_smart_education_app/...` **77 条**，全部明文（含完整文件路径）
- 全量 `package:` 字符串 **1088 条**
- `ApiClient`、`MobilePlatformAdapter` 等类名明文可读

**修复**：把 Dart 混淆纳入发布命令：
```bash
flutter build apk --release --target-platform=android-arm64 \
  --obfuscate --split-debug-info=build/symbols
```

**修复后实测**：

| 项 | 混淆前 | 混淆后 |
|---|---|---|
| 应用内 Dart 路径 | 77 条 | **0 条** |
| 全量 `package:` 字符串 | 1088 条 | **5 条** |
| APK 体积 | 24.5MB | **22.9MB** |
| symbols 文件 | 无 | `app.android-arm64.symbols` 4.4MB |

#### (2) `mapping.txt` 未归档 — 已修复

**问题**：`mapping.txt`（25MB）位于 `build/` 下，而 `.gitignore:33` 忽略 `/build/`。等于"开了混淆却没有还原凭据"——线上崩溃将**永久无法 deobfuscate**。

**修复**：
1. 新增 `scripts/build-release.sh`：一条命令完成「构建 + 归档 APK/mapping/symbols + 写 BUILD_INFO」
2. 归档到 `outputs/release/<版本>/`，含版本号、构建时间、git commit、APK SHA-256
3. `.gitignore` 增加 `/outputs/`（符号文件体积大且含内部类名，不入库但需随版本长期保存）
4. 脚本对 5 个必需环境变量做前置校验，缺一即退出

**脚本验证**：
```
$ ./scripts/build-release.sh
用法: ./scripts/build-release.sh <版本号，例如 1.2.3>

$ ./scripts/build-release.sh 1.0.0
缺少必需的环境变量：
  EDUCATION_ANDROID_KEYSTORE_FILE
  EDUCATION_ANDROID_KEYSTORE_PASSWORD
  EDUCATION_ANDROID_KEY_ALIAS
  EDUCATION_ANDROID_KEY_PASSWORD
  API_BASE_URL
```

---

## 四、P1-9 ABI 拆分 ✅（含严重回退修复）

### 4.1 首轮尝试（错误）

**做法**：在 `defaultConfig` 加 `ndk { abiFilters += listOf("armeabi-v7a","arm64-v8a") }`。

**独立验证用 Gradle init script 探针实测配置解析后的真实值**：

```
===PROBE :app defaultConfig.ndk.abiFilters = [armeabi-v7a, arm64-v8a]      ← 期望
===PROBE :app buildType[debug].ndk.abiFilters   = [armeabi-v7a, arm64-v8a, x86_64]
===PROBE :app buildType[profile].ndk.abiFilters = [armeabi-v7a, arm64-v8a, x86_64]
===PROBE :app buildType[release].ndk.abiFilters = [armeabi-v7a, arm64-v8a, x86_64]  ← 实际生效
```

**根因**：AGP 语义中 buildType 级 `abiFilters` **整体覆盖** defaultConfig 级；而 Flutter 的 Gradle 插件（`FlutterPlugin.kt:167-178`）会遍历所有 buildType 执行 `abiFilters.clear()` 后填入 DEFAULT_PLATFORMS。因此写在 defaultConfig 是 **100% 死代码**。

### 4.2 更严重的后果：混合 ABI 包

首轮产出的 APK 内：

| ABI 目录 | 内容 |
|---|---|
| `lib/arm64-v8a/` | `libapp.so` 10.3MB + `libflutter.so` 11.3MB + 插件库 7KB ✅ |
| `lib/armeabi-v7a/` | **仅** `libdatastore_shared_counter.so` 4.4KB ❌ |
| `lib/x86_64/` | **仅** `libdatastore_shared_counter.so` 6.2KB ❌ |

**危害**：Android 依据 APK 内是否存在 `lib/<abi>/` 目录判定 ABI 兼容性。该包会在 32 位 ARM / x86_64 设备上被判定"兼容"、**能安装，但启动即崩溃**（`Failed to load native library libflutter.so`）。

相比改动前 73MB 全 ABI 通用包"到处都能跑"，这是**净回退**。

### 4.3 最终修复（三步）

| 步骤 | 内容 |
|---|---|
| 1 | 删除 `defaultConfig` 中失效的 `abiFilters`，并留注释说明为何不能写在这里 |
| 2 | 在 `buildTypes.release` 内声明 `ndk { abiFilters.clear(); abiFilters += listOf(...) }` —— buildType 级才能覆盖 Flutter 的写入 |
| 3 | `packaging { jniLibs { excludes += setOf("lib/x86/**", "lib/x86_64/**", "lib/armeabi-v7a/**") } }` —— 兜底剔除插件 AAR 带入的残缺目录 |

### 4.4 修复后实测

```
=== ABI 自洽性验证 ===
--- arm64-v8a ---
  10290096 B  lib/arm64-v8a/libapp.so
      7112 B  lib/arm64-v8a/libdatastore_shared_counter.so
  11317744 B  lib/arm64-v8a/libflutter.so
armeabi-v7a: 不存在 ✅
x86_64: 不存在 ✅
x86: 不存在 ✅
```

**APK 内只剩 `lib/arm64-v8a/`，且三个 `.so` 齐全**——ABI 语义正确。

### 4.5 关键认知：两个机制不可互替

| 机制 | 控制层面 |
|---|---|
| `ndk.abiFilters` | AGP 打包时从所有依赖 AAR/JAR 中**筛掉哪些 ABI 的 `.so`** |
| `--target-platform` | Flutter **只产出哪些 ABI 的 `libflutter.so`/`libapp.so`** |

只配一半必然产出混合 APK。**发布命令固定为**：
```bash
flutter build apk --release --target-platform=android-arm64
```
多 ABI 需分别出包时用 `--split-per-abi`，**不要合并**。

**验收口径已修正**：原为"arm64 release APK ≤ 30MB"（只看体积），现补充为
**每个出现的 ABI 目录都必须同时含 `libflutter.so` 和 `libapp.so`**。

---

## 五、附带修复：release 构建长期无法成功

### 5.1 问题

`flutter build apk --release` **此前根本无法构建**，报错：

```
GeneratedPluginRegistrant.java:39: 错误: 程序包dev.flutter.plugins.integration_test不存在
```

### 5.2 根因

Flutter 3.41.9 的工具链缺陷：
- `integration_test` 声明在 `dev_dependencies`（元数据 `dev_dependency: true`）
- Flutter 正确地将它从 release 的 `releaseCompileClasspath` 中排除（已验证该配置下无此依赖）
- **但仍**在 `GeneratedPluginRegistrant` 里生成对
  `dev.flutter.plugins.integration_test.IntegrationTestPlugin` 的引用
- → 编译期找不到该类

**为何长期未暴露**：CI 只跑 `flutter build apk --debug`（`.github/workflows/education.yml:151`），release 构建**从未被 CI 覆盖**。

### 5.3 修复

新增 release 源集占位类：
```
android/app/src/release/java/dev/flutter/plugins/integration_test/IntegrationTestPlugin.java
```

- package 声明 `dev.flutter.plugins.integration_test`（与生成代码引用一致）
- 实现空 `FlutterPlugin`，仅供编译期符号解析
- **仅在 release 源集生效**，debug/profile 变体使用真实插件，集成测试不受影响

**验证**（独立验证三重确认）：
1. **源集隔离**：`src/debug/` 与 `src/profile/` 下无同名类，Gradle 源集互斥
2. **插件依赖规则**：`PluginHandler.kt:133` 判定 `dev_dependency && buildType == release` 时不加依赖 —— 逻辑自洽
3. **profile 可跑测试**：profile 未被排除，拿到真实插件

**清理确认**：
- `GeneratedPluginRegistrant.java` 无任何临时注释（`grep verify-only/TEMP/TODO-REVERT` 零命中）
- `settings.gradle.kts` 无残留的 namespace 覆盖逻辑（git diff 为空）

---

## 六、自动化测试详情

### 6.1 静态分析

```
$ flutter analyze lib
Analyzing lib...
No issues found! (ran in 1.8s)

$ flutter analyze test
Analyzing test...
No issues found! (ran in 0.9s)
```

### 6.2 单元测试

```
$ flutter test
00:06 +138: All tests passed!
```

**138 项全部通过**，0 失败。

### 6.3 构建验证

| 命令 | 结果 |
|---|---|
| `flutter build apk --debug` | ✅ 成功（开发流程未破坏） |
| `flutter build apk --release --target-platform=android-arm64` | ✅ 成功，24.5MB |
| 同上 + `--obfuscate --split-debug-info` | ✅ 成功，**22.9MB** |

> 注：release 构建使用**临时自签证书**（`CN=Verify`）验证链路可通，非生产密钥。
> 验证后已删除临时 keystore，仓库内无残留 `*.jks`。

---

## 七、改动清单

| 文件 | 改动 | 关联 |
|---|---|---|
| `android/app/proguard-rules.pro` | **新增**（90 行）：6 类 keep 规则 | P1-8 |
| `android/app/build.gradle.kts` | release 开 R8/shrink；buildType 级 abiFilters；packaging excludes；debug 显式关闭 | P1-8、P1-9 |
| `android/app/src/release/java/dev/flutter/plugins/integration_test/IntegrationTestPlugin.java` | **新增**（33 行）：release 占位类 | 附带修复 |
| `scripts/build-release.sh` | **新增**（约 110 行）：构建 + 归档 mapping/symbols | P1-8 |
| `.gitignore` | 增加 `/outputs/` | P1-8 |

---

## 八、遗留项与建议

### 🔴 必须跟进

| # | 项 | 说明 |
|---|---|---|
| R1 | **release 构建纳入 CI** | 当前 CI 只跑 debug（`education.yml:151`），这正是本轮发现的构建缺陷能长期潜伏的根因。建议加 release 构建 job（用 CI secret 注入签名，或仅验证 `assembleRelease` 能通过编译） |
| R2 | **生产签名流程文档** | `android/key.properties` 不存在，需文档化 4 个环境变量的配置方式 |
| R3 | **`mapping.txt` 归档纳入发布检查单** | 脚本已提供，但需在流程上确保每次发版都执行 |

### 🟡 建议改进

| # | 项 | 说明 |
|---|---|---|
| R4 | 占位类需锚定 Flutter 版本 | 未来 Flutter 升级若给 `FlutterPlugin` 增加抽象方法，该占位类会编译失败。建议在注释中标注版本（当前 3.41.9） |
| R5 | `-keep class cn.iocoder.yudao.education.**` 保留了 `R$*` | 让 `isShrinkResources` 效果打折（体积优化不彻底，非正确性问题） |
| R6 | `-assumenosideeffects` 移除了 `Log.i` | 若后续用 `Log.i` 做诊断埋点会静默失效 |
| R7 | 文档中"改动前基线"不可复现 | "dex 15 个/22.9MB"、"73MB" 来自此前构建记录，仓库内无对应产物。可复现的只有当前值 |

---

## 九、测试基线

```
flutter analyze lib   → No issues found!
flutter analyze test  → No issues found!
flutter test          → 138 项全部通过

release APK（arm64 + R8 + Dart 混淆）→ 22.9MB
  dex: 1 个 / 3.5MB
  mapping.txt: 25MB
  symbols: 4.4MB
```

---

## 十、方法论沉淀

1. **独立验证本轮避免了真实线上事故**：混合 ABI 包会在 32 位设备上"能装但必崩"，这类问题仅看体积和测试通过率完全发现不了
2. **验证要用"探针"而非"读配置"**：`grep abiFilters` 能看到声明存在，但只有 Gradle init script 探针才能证明它**未生效**
3. **验收标准要检查"语义自洽"而非"单一数字"**：`≤30MB` 达标掩盖了 ABI 破损；应改为"每个 ABI 目录必须含引擎库"
4. **工具链缺陷要通过"从未被覆盖的路径"去找**：release 构建失败潜伏至今，正是因为 CI 只跑 debug
5. **开混淆必须同时归档符号**：否则等于把崩溃排查能力丢掉了
