# 桌面端产品化评估：从「能跑」到「能交付」

日期：2026-12-07
范围：`desktop/`（Electron 45.2.3 / TypeScript，主进程 2249 行，22 个源文件）
方法：逐文件通读 + 打包产物实测（`electron-builder --mac dir`）+ 与 Web 侧 `apps/web-ele/src/desktop` 对照

---

## 零、总体结论

功能面已经相当完整：窗口/托盘/快捷键/深链接/单实例、扫描-串口-打印、白板直播签名、端侧工具宿主（授权+审计+超时+取消）、原生 N-API 模块、启动与内存优化、内置 Web 前端。**能力不缺，缺的是「可交付性」**。

把它卡在「项目」而不是「产品」的，是四件事：

| 维度 | 现状 | 产品要求 |
|---|---|---|
| **分发** | macOS adhoc 签名、Windows 无签名、无自动更新 | 签名+公证、应用内增量更新 |
| **可观测** | 无日志、无崩溃上报、无版本上报（恒为 `dev`） | 结构化日志 + 崩溃上报 + 版本可查 |
| **质量门禁** | CI 完全不含 desktop，0 个测试，无 lint | typecheck + 冒烟 + 打包校验进 CI |
| **首次体验** | 中文输入法回车即误发、macOS 标题栏错位、设置项靠手打 | 无阻塞级交互缺陷 |

下面按「是否阻断发布」分级，每条都给证据位置与修法。

---

## 一、P0：阻断发布（不修就不该对外发版）

### 1.1 代码签名与公证缺失 —— 最大的产品化缺口

**证据**

```
codesign -dv "release/mac-arm64/智慧教育 Agent.app"
  CodeDirectory flags=0x20002(adhoc,linker-signed)
  Signature=adhoc
  TeamIdentifier=not set
  Sealed Resources=none

spctl -a -vv "…/智慧教育 Agent.app"
  code has no resources but signature indicates they must be present
```

- `desktop/electron-builder.yml`：`mac.hardenedRuntime: true`，但全文**没有** `identity` / `notarize` / `entitlements` / `publish` 任何字段。
- `docs/desktop-download-build-spec.md:162` 明确写着：「macOS 包未签名/公证…Windows 包未签名…**保持现状，不额外引入证书**」。

**影响**

1. macOS 用户下载 135MB DMG 后双击 → Gatekeeper 拒绝，必须右键「打开」并二次确认，杀毒/IT 部门会直接判为「来源不明的软件」。
2. Windows 185MB EXE 触发 SmartScreen「已保护你的电脑」，教师端场景基本等于装不上。
3. **自动更新在未签名状态下不可能安全落地**（见 1.2），所以 1.1 是 1.2 的前置条件。
4. 这是 B 端教育产品进入学校采购流程的硬门槛，不是「优化项」。

**修法**

- macOS：Apple Developer ID Application 证书 → `CSC_LINK`/`CSC_KEY_PASSWORD` → `mac.identity` + `mac.notarize`（`@electron/notarize`）。
- **注意一个隐藏地雷**：现在 `hardenedRuntime: true` 但**没有任何 entitlements 文件**。一旦真正签名+公证，硬化运行时会把以下能力直接掐死，必须同步提供 `build/entitlements.mac.plist`：

  | entitlement | 用途 | 不加的后果 |
  |---|---|---|
  | `com.apple.security.device.audio-input` | 白板直播麦克风 | 直播无声音 |
  | `com.apple.security.cs.allow-jit` | V8 JIT | 启动即崩 |
  | `com.apple.security.cs.allow-unsigned-executable-memory` | Electron 常规需要 | 崩溃 |
  | `com.apple.security.cs.disable-library-validation` | 加载 `edu_memory.node` / serialport | 原生模块加载失败 → 静默降级 |
  | `com.apple.security.network.client` | 出站请求 | 全站不可用 |

  屏幕录制不需要 entitlement，但需要 `NSScreenCaptureUsageDescription`（当前 `extendInfo` 只加了麦克风）。
- Windows：EV/OV 代码签名证书 + `win.signtoolOptions`；NSIS 建议开 `differentialPackage`。
- 附带：`mac.extendInfo` 现在被 Electron 默认注入了 `NSCameraUsageDescription`/`NSBluetoothAlwaysUsageDescription` 等英文占位文案（实测 Info.plist 里是 "This app needs access to the camera"），公证审核会问询。应当显式覆盖或删除用不到的项。

### 1.2 没有自动更新，只有「检查更新 + 打开浏览器」

**证据**

- `desktop/package.json` 依赖里**没有** `electron-updater`。
- `src/main/update.ts` 全文只做「拉 `/desktop/update.json` → 比版本 → 返回 `downloadUrl`」。
- `src/main/index.ts:875` `showUpdateDialog()`：按钮是 `['立即下载', '稍后']`，点击走 `shell.openExternal` 打开下载页。
- `desktop/docs/roadmap.md:41` 自认缺口：「只有检查更新 + 跳转下载页，没有 `electron-updater`」。

**影响**

- 每次升级，全国教师各自手动下载 135–185MB 安装包并重新安装；无法做灰度、无法做强制最低版本、无法回滚。
- 端侧工具协议、白板签名协议都会随版本演进，服务端**无法知道对端版本**（见 2.1），旧客户端长期滞留会把后端兼容性拖死。
- 发布产物里已有 `.blockmap`（`release/*.dmg.blockmap`、`*.exe.blockmap`），说明增量更新的地基已经打好了，只差接入。

**修法**

1. `pnpm add electron-updater`，主进程 `autoUpdater` + `autoDownload: false`，走 `desktop:update:*` IPC 暴露进度给渲染层。
2. 更新源沿用现有 `/desktop/update.json` 目录，改为 `electron-builder` 的 `latest-mac.yml` / `latest.yml` 格式（`publish` 字段），或自建 `generic` provider 指向 `https://edu.example.com/downloads/`。
3. 保留现有「检查」语义作为降级路径：更新失败时仍可跳浏览器下载页。
4. 前置：必须先完成 1.1，否则签名不一致的更新包会被系统拒绝安装。

### 1.3 发布产物与源码脱节，且没有发布流水线

**证据**

- `package.json`：`"dist:mac": "npm run build && electron-builder --mac dmg"`、`"dist:win": "npm run fetch:naps2 && npm run build && electron-builder --win nsis --x64"` —— **两条命令都不含 `build:web`**。而 `build:web`（把 `apps/web-ele/dist` 复制进 `desktop/dist/web`）是独立步骤。
- 实测时间戳：`dist/web` = Dec 6 23:42，`dist/main` = Dec 6 22:39，`dist/renderer` = **Nov 8**（近一个月未更新）。
- 实测：现存 `release/education-agent-0.3.9-arm64.dmg`（Nov 25）里 **`native/memory` 完全不存在**（`asar list | grep native` = 0 命中）；而我用当前源码重新执行 `electron-builder --mac dir` 后，`app.asar.unpacked/native/memory/build/Release/edu_memory.node` 正确出现。
  → 结论：**打包配置本身是对的，问题是「最新代码从未被打包发布」**。0.3.9 早于原生模块（Dec 6 引入），`docs/native-and-performance.md` 里「原生模块可用」的结论在当前对外安装包上并不成立，`getMemoryInfo().native` 在用户机器上恒为 `false`。

**影响**：README/文档描述的优化（原生哈希、页归还、内存指标）在真实用户端不存在；任何「按文档验收」都会失败。

**修法**

- 把 `build:web` 并入 `dist:mac`/`dist:win`（或新增 `release:mac`/`release:win`），让「一条命令 = 一个可发布产物」。
- 打包前加产物自检：`asar list` 必须命中 `native/memory/build/Release/edu_memory.node`、`dist/web/index.html` 存在且 mtime 新于源码、版本号与 `update.json` 一致。不通过就 fail。
- 用 GitHub Actions 的 `macos-latest` + `windows-latest` 出包（见 1.4），彻底消除「本地手工出包」。

### 1.4 CI 完全不含 desktop，且 0 测试、0 lint

**证据**

- `script/check-education.sh` 的 case 分支只有 `java | frontend | agent | agent-live | reranker | tools | mobile | all`，**没有 desktop**。
- `.github/workflows/education.yml` 的 job 只有 `java / pc / agent / reranker / release-tools / mobile`，**没有 desktop**。
- `find desktop -name "*.test.*" -o -name "*.spec.*"` → 空。`package.json` 无 `test`、无 `lint`。
- 无 `.eslintrc*` / `prettier` / `editorconfig`；`tsconfig.json` 未开 `noUnusedLocals`（旁证：`src/main/index.ts:84` import 了 `nativeHashFile` 但全文 0 次调用）。

**影响**：`src/main/index.ts` 单文件 2249 行、44 个 IPC handler，任何改动零回归保护；改动只能靠人肉 `npm run dev` 点一遍。

**修法**

- `script/check-education.sh` 增加 `desktop)` 分支：`npm run typecheck` + `node scripts/verify-native.mjs` + `node scripts/verify-lazy.mjs` + 打包产物自检。
- CI 加 `desktop` job（ubuntu 跑 typecheck + 冒烟；macos/windows 跑打包校验）。现有 `smoke.mjs`/`verify-native.mjs`/`verify-lazy.mjs`/`bench-startup.mjs` 已经写好，只差接线。
- 补最小单测（用 node:test，零新依赖）覆盖纯函数：`update.ts` 的 `compareVersions`/`pickDownloadUrl`/`parseUpdateManifest`、`permissions.ts` 的 `resolveWhitelistedPath`（穿越/符号链接）、`whiteboard-video.ts` 的 `whiteboardVideoPage`/`parseWhiteboardVideoChallenge`、`serial.ts` 的 `findSerialPort`。这四个模块是纯逻辑、安全敏感、极易测，投入产出比最高。

### 1.5 生产环境无日志、无崩溃兜底

**证据**

- `grep "process.on(" src/` → 空。**没有** `uncaughtException` / `unhandledRejection`。
- `grep "render-process-gone|child-process-gone|unresponsive"` → 空。渲染进程崩溃、GPU 崩溃、页面卡死全部无感知。
- `grep "crashReporter"` → 空。
- 主进程 13 处 `console.warn`（如 `[desktop] 原生内存模块不可用`、`[desktop] 主窗口快捷键注册失败`）在打包后**无 stdout 可看**，等于丢弃。
- 唯一落盘的是 `src/main/tools/audit.ts` 的 `tool-audit.jsonl`（工具审计），且**无轮转、无大小上限**，长期使用会无限增长。

**影响**：用户报「打不开 / 白屏 / 快捷键失灵 / 扫描失败」，开发侧零信息，只能猜。

**修法**

- 加一个 `src/main/logger.ts`：`app.getPath('logs')` 下按天滚动的 `main.log`，保留 N 份；`console.*` 统一改为 `logger.*`。
- `app.on('child-process-gone')` / `webContents.on('render-process-gone')` → 记录 + 自动 reload（限次）+ 上报。
- `process.on('uncaughtException')` 记录后优雅退出，避免半死状态。
- 可选：`crashReporter.start()`（minidump 本地留存，先不上传）。
- `tool-audit.jsonl` 加 10MB 轮转。

---

## 二、P1：安全与稳定性（对外发版前应处理）

### 2.1 `AGENT_DESKTOP_VERSION` 从未被设置，云端永远收到 `dev`

**证据**：`src/main/agent-link.ts:165`

```ts
client: { name: 'education-agent-desktop', version: process.env.AGENT_DESKTOP_VERSION || 'dev' },
```

全仓库对 `AGENT_DESKTOP_VERSION` 的引用**只有这一处读取，无任何赋值**（`package.json`、`electron-builder.yml`、构建脚本都没有）。

**影响**：云端编排器无法做版本闸门（「旧版客户端不支持 `fs.write` v2 参数」这类演进完全没法做）；排查线上问题时也无法区分版本。应改为 `app.getVersion()`。

### 2.2 `readFileForUpload` 可读取磁盘任意位置的常见文档（无白名单）

**证据**：`src/main/index.ts:1579`

```ts
ipcMain.handle(IPC_CHANNELS.readFileForUpload, (_event, value: unknown) =>
  readFileForUpload(String((value as { path?: unknown })?.path ?? '')),
);
```

`src/main/local-store.ts:302` 的实现只校验「扩展名在 MIME 表内 + 存在 + 是文件 + ≤20MB」，**完全没有路径白名单**，然后把整份内容 base64 返回渲染层。MIME 表包含 `txt/md/csv/pdf/doc/docx/xls/xlsx/ppt/pptx/png/jpg/gif/webp`。

对比：同一项目里 `tools/permissions.ts:resolveWhitelistedPath()` 已经实现了完整的白名单 + `realpath` 符号链接逃逸防护（写得很扎实），但**这个 IPC 通道绕过了它**。

**影响**：渲染层一旦出现 XSS 或被注入的第三方脚本，即可静默读取用户磁盘上任意位置的 `.txt/.md/.pdf/.csv`（如 `~/Desktop/*.txt`、`~/Documents/**`、各类配置文件）。Electron 里 preload 桥 = 本地任意文件读，属于典型提权面。

**修法**：复用 `resolveWhitelistedPath([storageRoot, documents, downloads], path)`；或改为「只能传 `selectFile` 返回的 token」。同时补 `event.sender` 校验（见 2.3）。

### 2.3 44 个 IPC handler 中 22 个未校验 `event.sender`

**证据**：脚本扫描 `src/main/index.ts` 的 `ipcMain.handle/on`，22 个 handler 函数体内既无 `assertDeviceSender` 也无 `event.sender ===` 判断。集中在设置与本地数据面：

```
getRuntimeConfig, getInfo, checkUpdate, getConfig, getSettings, updateSettings,
setServer, readConversationCache, writeConversationCache, clearConversationCache,
storageInfo, memoryInfo, chooseStorageDir, openStorageDir, readFileForUpload,
saveLocalAttachment, deleteLocalAttachment, revealLocalAttachment, notify,
selectFile, saveFile, agentLinkGetStatus
```

设备/工具类通道（`scannerScan`、`printerTest`、`toolInvoke`、`agentLinkSetCredentials`…）**有** `assertDeviceSender`，说明这个模式团队已经掌握，只是没有统一铺开。

**影响**：`setServer` 未校验 sender → 任意子帧可改服务器地址（配合 `mainWindow.loadURL` 直接整站跳转）；`updateSettings` 可改快捷键/开机启动；`writeConversationCache` 可写本地缓存。多窗口（主窗口 / 快速提问 / 设置）并存时，通道归属本应明确。

**修法**：抽一个 `assertMainSender(event)` / `assertKnownSender(event)`，在 `registerIpcHandlers()` 顶部统一包装，而不是逐个手写。

### 2.4 本地 `app://` 响应无 CSP

**证据**：`src/main/index.ts:325 handleLocalRendererRequest()` 返回的 headers 只有 `content-type` 和 `cache-control`，**无 `Content-Security-Policy`**；`dist/web/index.html` 也无 CSP meta。

**影响**：Electron 安全清单的基线项。内置前端 + preload 桥的组合下，缺 CSP 意味着一旦有注入点，脚本可以自由外连、内联执行。

**修法**：在 `handleLocalRendererRequest` 里对 `text/html` 响应加：

```
default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline';
img-src 'self' data: blob:; media-src 'self' blob: https://edu.example.com;
connect-src 'self' https://edu.example.com wss://edu.example.com;
frame-ancestors 'none'; object-src 'none'; base-uri 'self'
```

注意需为白板直播的 `blob:` media、Canvas 导出 `data:` 图片放行，建议先在 `AGENT_DESKTOP_LOCAL=1` 下灰度验证再默认开启。

### 2.5 主窗口 `will-navigate` 放行所有 `data:` 导航

**证据**：`src/main/index.ts:456`

```ts
if (url.startsWith('data:') || url.startsWith('devtools://')) {
  return;  // 不拦截
}
```

**影响**：`data:` 文档继承了 webContents 的 preload 桥与（宽松的）权限处理器。这段逻辑本意是让 `showLoadError()` 的错误页能加载，但把口子开成了「任何 `data:` 都放行」。

**修法**：改为「仅当 URL 等于内部生成的错误页标记时放行」，例如加一个 `errorPageActive` 标志位，或改用 `app://edu-agent/error.html` 静态页（顺带让错误页也受 CSP 保护）。

### 2.6 `second-instance` 忽略 `--quick-input` / `--settings`

**证据**：`src/main/index.ts:2149`

```ts
app.on('second-instance', (_event, argv) => {
  const link = extractDeepLink(argv);
  if (link) handleDeepLink(link);
  showMainWindow();   // 无条件
});
```

首次启动路径（`index.ts:2181`）会识别 `--quick-input` / `--settings`，二次启动路径不会。

**影响**：用户给「快速提问」建了桌面快捷方式或第三方工具唤起时，得到的是主窗口。属于行为不一致的小 bug。

**修法**：`second-instance` 复用同一套 argv 解析。

### 2.7 macOS 开机启动实际会弹窗（`args: ['--hidden']` 在 macOS 无效）

**证据**：`src/main/index.ts:1112`

```ts
app.setLoginItemSettings({ args: ['--hidden'], openAtLogin: config.launchAtLogin });
```

`startHidden` 依赖 `process.argv.includes('--hidden')`（`index.ts:2189`）。但 `setLoginItemSettings` 的 `args` 只对 Windows 生效；macOS 走的是 Login Items，不会注入 argv。

**影响**：勾选「开机启动」后，macOS 用户每次登录都被主窗口弹到脸上——与「驻留托盘」的产品承诺矛盾。

**修法**：macOS 分支改用 `app.setLoginItemSettings({ openAtLogin, openAsHidden: true })`（旧版）或读取 `app.getLoginItemSettings().wasOpenedAsHidden` 自行判断；更稳的做法是用 `app.isPackaged && process.argv.includes('--hidden')` 之外，额外检测「启动后 30 秒内无用户交互」再决定是否显示。

---

## 三、P2：体验打磨（决定「像不像产品」）

### 3.1 快速提问浮窗：中文输入法回车会误发 —— 最高优先级的 UX 缺陷

**证据**：`src/renderer/quick-input.html` 全文无 `isComposing` / `compositionstart` / `compositionend`。

```js
promptInput.addEventListener('keydown', (event) => {
  if (event.key === 'Enter' && !event.shiftKey) { event.preventDefault(); void submit(); }
```

**影响**：教师用拼音输入「这节课的学情分析」，候选词上屏按 Enter → **直接发出半句话**。这是中文产品里最常见的硬伤，且发生在全局快捷键唤起的最高频入口上。同理 `settings.html` 的服务器地址/快捷键输入框也存在，但危害小。

**修法**：

```js
if (event.isComposing || event.keyCode === 229) return;
```

### 3.2 `data-platform` 从未被赋值，macOS 标题栏适配 CSS 全部失效

**证据**

- `apps/web-ele/src/desktop/styles.css:109/114/125` 定义了三段 macOS 专属规则，选择器是 `html[data-desktop='true'][data-platform='macOs']`，用于：给会话面板加 24px 上内边距、在顶部铺 34px 高的拖拽热区、折叠态下给聊天头补 92px 左内边距（避让红绿灯按钮）。
- 全前端对 `data-platform` 的引用**只出现在这三处 CSS**；唯一的 dataset 赋值是 `main.ts:57` 的 `document.documentElement.dataset.desktop = 'true'`。
- 主进程 `getInfo` 返回的是 `process.platform`（即 `'darwin'`），与 CSS 期望的 `'macOs'` 字面量也不一致。

**影响**：macOS 上会话面板顶部被红绿灯压住、顶部缺少拖拽区（用户拖不动窗口）、折叠态聊天头与红绿灯重叠。Windows 走 `frame: false` 自绘，不受影响——所以这是「Windows 首发、macOS 兼容」策略下被漏掉的平台分支。

**修法**：`main.ts` 里补 `document.documentElement.dataset.platform = isMacOs ? 'macOs' : …`，并统一 `'macOs'` 拼写（建议 CSS 侧改成 `darwin` 与 `process.platform` 对齐，避免两套词汇）。

### 3.3 设置窗口是手写 HTML，与产品设计系统脱节且能力未暴露

**证据**：`src/renderer/settings.html` 796 行独立 CSS/JS，与 Vben/Element Plus 设计系统无关。已暴露的区块只有：启动与窗口 / 快捷提问 / 设备与打印 / 服务器 / 软件更新 / 本地数据。

**问题清单**

| 问题 | 证据 | 影响 |
|---|---|---|
| 快捷键靠**手打文本** | `settings.html:387` `<input type="text" placeholder="Alt+Space">`，主进程仅校验 `length <= 100`（`index.ts:981`） | 用户输错格式保存后静默失效（`registerShortcuts` 只 `console.warn`）；没有「按下录制」交互 |
| 内存诊断能力**完全没有 UI** | `getMemoryInfo` / `trimMemory` / `onTrimMemory` 已实现并暴露，`settings.html` 中 `grep -i memory` = 0 命中 | 团队花力气做的原生内存指标用户看不到，「清理内存」无从触发 |
| 无「关于/诊断」页 | 只有标题栏 `v${version}` 与菜单里的 `dialog.showMessageBox` | 用户报障时拿不到 平台/架构/是否原生/链路状态 |
| 无日志查看入口 | 见 1.5 | 用户无法自助取证 |
| 无首次运行引导 | `grep firstRun\|onboard\|引导` = 0 | 首次打开不知道快捷键、不知道能扫描/打印 |
| 服务器地址可随意改 | `setServer` 无 sender 校验（2.3），保存后直接 `loadURL` | 误改即白屏（虽有能力回退到错误页，但无「恢复默认」按钮） |

**修法（按性价比排序）**

1. 快捷键改为「点击 → 监听 keydown → 生成 `CommandOrControl+Shift+Space` 字符串」的录制控件，保存前用 `globalShortcut.register` 试注册，冲突立即提示。
2. 新增「诊断」卡片：`getAppInfo()` + `getMemoryInfo()`（含 `native` 是否可用）+ `getAgentLinkStatus()` + 打开日志目录 + 「清理内存」按钮。这些数据已经在 IPC 层就绪，纯前端工作量。
3. 加「恢复默认设置」与「首次运行引导」（3 步：快捷键 → 设备 → 登录）。

### 3.4 更新流程的用户体感断裂

**证据**：`index.ts:875 showUpdateDialog()` 只有「立即下载 / 稍后」；`checkForUpdates('silent')` 在启动 8 秒后跑一次（`index.ts:2213`），仅在 `hasUpdate` 且 `Notification.isSupported()` 时弹通知。

**问题**

- 无下载进度、无「已下载，重启安装」、无「稍后提醒（明天）」。
- 静默检查失败完全无声（catch 里 `mode !== 'menu'` 直接吞掉），用户永远不知道更新检查坏了。
- 没有「忽略此版本」。

**修法**：随 1.2 一起做。`electron-updater` 天然提供 `download-progress` 事件；UI 侧做一个非阻塞的底部提示条（而不是模态 `dialog`，模态在课堂场景很打断）。

### 3.5 托盘/角标未做平台对齐

**证据**

- `index.ts:545` 只有 `app.dock?.setBadge()`（macOS）。
- `index.ts:1098` `tray.on('click')` 只有 `process.platform === 'win32'` 才 `showMainWindow()`。
- 托盘菜单（`index.ts:1021`）无「未读消息数」项，只有 tooltip 变化。

**修法**：Windows 用 `app.setBadgeCount()`（Win 10+ 支持任务栏角标）或 `win.setOverlayIcon()`；托盘菜单加一行 `未读 N 条`（disabled 态）；macOS 托盘单击也 `showMainWindow()`（当前依赖右键菜单，左键无反馈）。

### 3.6 包体与启动体积

**实测**

| 项 | 大小 | 说明 |
|---|---|---|
| DMG（arm64） | 135 MB | `compression: normal` |
| EXE（x64） | 185 MB | 含 156MB `vendor/naps2`（仅 Windows 需要） |
| `app.asar` | 39 MB | 其中 `dist/web` 44MB 压缩后 |
| `dist/web/js` | 34 MB | tinymce 单独 4.4MB |
| `.lproj` 语言包 | **55 个** | 未设 `electronLanguages` |
| `@serialport` prebuilds | 2.0 MB | 含 android-arm/armv7/arm64、linux-arm/arm64/x64/musl、win32-ia32/arm64/x64 —— **macOS 包里塞了全部平台** |
| `.map` sourcemap | 20 个 | 生产包内保留 |
| 仓库 `desktop/release/` | **3.4 GB** | 累积 5 个版本的 dmg/exe |

**修法**

- `electronLanguages: [zh_CN, en]` → 省约 50 个 lproj。
- `compression: maximum`（构建慢一点，分发省 20–30%）。
- `files` 加 `!**/*.map`（或 `sourceMap: false` 只在 CI 保留）。
- serialport 用 `files` 排除非目标平台 prebuilds：`!node_modules/@serialport/bindings-cpp/prebuilds/{android-*,linux-*,win32-*}`（按 target 条件化）。
- `release/` 进 `.gitignore`（已 ignore `/release/`，但目录仍在磁盘上 3.4GB，应定期清理）。
- `dist/web` 做一次 chunk 分析：`wx-xingyu.png` 496KB 在根目录、tinymce 4.4MB 是否可懒加载。

### 3.7 首次启动无加载态，弱网下白屏

**证据**：`index.ts:775` 依赖 `ready-to-show` 才 `show()`，`backgroundColor: '#f5f6fa'`。内置前端首屏要等 JS 加载完才渲染（`smoke.mjs` 实测 `did-finish-load` 波动 800–2400ms，受远程接口影响）。

**修法**：`show: true` + 立即加载一个极小的内联骨架页（品牌 + 进度），或 `win.loadURL` 前先 `loadFile` 一个 splash 再切换。当前 `showLoadError()` 只处理「加载失败」，不处理「加载慢」。

---

## 四、P3：工程健康度（决定长期迭代速度）

### 4.1 `src/main/index.ts` 2249 行单文件

包含：窗口管理（主/快速提问/设置）、托盘、菜单、快捷键、深链接、协议处理、CORS、权限、IPC 注册（44 个）、更新、白板、工具宿主、agent-link、窗口状态持久化。

**修法**（与 `roadmap.md:六.4` 的风险提示一致）：

```
src/main/
├── index.ts            # 仅 app 生命周期 + 装配（目标 < 300 行）
├── windows/            # main / quick-input / settings / tray / menu
├── ipc/                # 按域拆分 handler：settings / files / devices / tools / update
├── security/           # 权限、CSP、导航守卫、sender 校验
├── services/           # update / whiteboard / agent-link / native
└── infra/              # logger / config / local-store
```

### 4.2 仓库卫生

| 问题 | 证据 |
|---|---|
| 53KB 遗留构建产物被跟踪 | `desktop/agent-CLwOQBUd.js`（`git ls-files` 确认在版本控制内） |
| 5 个临时脚本被跟踪 | `scripts/tmp-icons.mjs`、`tmp-inspect.mjs`、`tmp-local-store.mjs`、`tmp-verify-popover.mjs`、`tmp-verify-storage.mjs` |
| 死代码 | `local-store.ts:289 openLocalAttachment()` 仅定义无调用；`index.ts:84 nativeHashFile` import 后未使用 |
| 无 lint/format | 无 eslint/prettier/editorconfig，无 `lint` 脚本 |
| tsconfig 偏松 | 未开 `noUnusedLocals` / `noUnusedParameters` / `noFallthroughCasesInSwitch` |
| 双包管理 | 同时存在 `pnpm-lock.yaml` 与 `pnpm-workspace.yaml`，但脚本用 `npm run`（`dist:win` 里 `npm run fetch:naps2`）——混用易产生锁文件漂移 |

### 4.3 `tool-audit.jsonl` 无轮转

见 1.5。审计是安全特性，但无上限会变成磁盘炸弹（尤其 `fs.write` 高频调用场景）。

### 4.4 端侧工具面偏窄（roadmap 已列，此处只标排序建议）

现状 8 个：`fs.read` / `fs.write` / `fs.list` / `clipboard.write` / `screen.capture` / `scan.document` / `print.page` / `device.serial_list`。

按「产品可感知度」排序建议补：`clipboard.read`（教师复制题目）→ `printToPdf`（学情报告导出）→ 离线任务队列（`agent-link.ts` 断线即丢结果，这是**可靠性**问题不是新功能）→ `native/image` 缩放压缩（扫描件 300–600 DPI，A4@600DPI ≈ 3480 万像素，渲染进程 Canvas 处理会爆堆）。

---

## 五、建议推进顺序

### 里程碑 A：可交付（2–3 周，阻断项清零）

1. 代码签名 + 公证 + entitlements（1.1）
2. 自动更新接入（1.2）
3. `build:web` 并入发布链 + 产物自检（1.3）
4. 日志 + 崩溃兜底（1.5）
5. CI 接入 typecheck + 三个 verify 脚本（1.4）
6. 修 3.1（输入法误发）、3.2（macOS 标题栏）、2.1（版本上报）—— 三个都是小时级改动，但直接影响口碑

**验收**：从零到一台干净 Mac/Windows 上双击安装无警告、能自动升级、出问题能拿到日志。

### 里程碑 B：可信（2 周，安全面收敛）

7. IPC sender 统一校验（2.3）
8. `readFileForUpload` 白名单（2.2）
9. CSP（2.4）+ `data:` 导航收口（2.5）
10. 纯函数单测（`update` / `permissions` / `whiteboard-video` / `serial`）
11. `second-instance` argv 对齐（2.6）、macOS 静默启动（2.7）

### 里程碑 C：像产品（3–4 周，体验与体积）

12. 设置窗口重做：快捷键录制 + 诊断卡片 + 关于页 + 引导（3.3）
13. 更新 UI 非阻塞化（3.4）
14. 包体瘦身（3.6）
15. 托盘/角标平台对齐（3.5）、首屏骨架（3.7）
16. 主进程目录拆分（4.1）+ 仓库卫生（4.2）

### 里程碑 D：差异化（后续）

17. 离线任务队列（可靠性）→ `clipboard.read` → PDF 导出 → `native/image`

---

## 六、一天内可完成的 8 项（高杠杆速赢）

| # | 改动 | 文件 | 收益 |
|---|---|---|---|
| 1 | 输入法回车守卫 `if (event.isComposing) return` | `src/renderer/quick-input.html` | 消除最高频误操作 |
| 2 | `dataset.platform` 赋值 | `apps/web-ele/src/main.ts` | 修复 macOS 标题栏错位 |
| 3 | `version: app.getVersion()` | `src/main/agent-link.ts:165` | 云端可做版本闸门 |
| 4 | `readFileForUpload` 套白名单 | `src/main/index.ts:1579` | 堵住任意文件读 |
| 5 | `electronLanguages: [zh_CN, en]` | `electron-builder.yml` | 包体立减 |
| 6 | `dist:mac`/`dist:win` 加 `build:web` | `package.json` | 杜绝发布旧前端 |
| 7 | 删 `agent-CLwOQBUd.js` + `tmp-*.mjs`，`tsconfig` 开 `noUnusedLocals` | 仓库 | 清掉死代码 |
| 8 | `logger.ts` + `uncaughtException` + `render-process-gone` | 新增 | 生产可观测从 0 到 1 |

---

## 七、已经在做、不要重复建设的事

盘点中确认以下**已落地且质量不错**，规划时不要当成缺口：

- **端侧工具安全管线**：`tools/registry.ts` 的「校验 → 风险分级 → 授权 → 审计 → 超时/取消」设计完整；`tools/permissions.ts` 的 `realpath` 符号链接逃逸防护写得比多数项目都严谨。
- **白板视频签名链**：`whiteboard-video.ts` 的窗口共享二次确认、Ed25519 安装密钥、私钥权限位校验（`mode & 0o077`）、`HIGH_PLAYBACK_QUALITIES` 白名单、媒体票据绑定，边界校验到位。
- **原生模块降级**：`native.ts` 的多路径兜底 + 逐次 try/catch + 自动回退 `crypto`，工程链路成熟；`scripts/build-native.mjs` 对 pnpm 虚拟目录和全局 node-gyp 的三段式查找很务实。
- **启动优化**：`startup.ts` 的注释诚实地写明「收益落在测量噪声内，不要对外宣称提速 X%」——这种克制比虚假宣传有价值。
- **安全默认值**：`contextIsolation: true` + `nodeIntegration: false` + `sandbox: true` 三个窗口全部开启；`setWindowOpenHandler` 全部 deny 并转 `shell.openExternal`；权限处理器有精确的 `display-capture` / `media` 白名单。
