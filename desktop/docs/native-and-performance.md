# 桌面端原生模块与性能说明

本文说明桌面端如何加载 Node-API 原生模块、启动与内存优化措施，以及 N-API 与 native addon 的作用。

## 一、结论速览

| 项目 | 结果 | 验证方式 |
|---|---|---|
| 原生模块 | 纯 C + `node_api.h`，无第三方依赖，已随构建自动编译 | `scripts/verify-native.mjs` |
| 原生模块可用性 | 真实 Electron 运行链路中 `native: true` | 经 renderer → preload → IPC → 主进程 |
| 原生 SHA-256 | 与 Node `crypto` 结果一致 | `verify-native.mjs`、`scripts/build-native.mjs` |
| 设备模块延迟加载 | 启动时不再加载 scanner/serial/printer | `scripts/verify-lazy.mjs` |
| 主进程常驻内存 | 约 245MB → 约 221–226MB（本机 3 次采样，波动 ±10MB） | `scripts/verify-native.mjs` |
| 启动耗时 | 窗口出现约 134–270ms，主要来自 Electron 与 Chromium 基线 | `scripts/bench-startup.mjs` |

## 二、原生模块

### 2.1 位置与构建

```
desktop/native/memory/
├── binding.gyp          # 构建描述，定义 NAPI_VERSION=8
├── src/memory.c         # 全部实现（约 400 行 C）
└── build/Release/edu_memory.node   # 构建产物，不提交仓库
```

`npm run build` 会先执行 `scripts/build-native.mjs` 编译原生模块，再编译 TypeScript。

### 2.2 提供的四个能力

| 方法 | 作用 | 业务用途 |
|---|---|---|
| `memoryInfo()` | 返回进程 RSS 与峰值 RSS | 内存诊断面板、异常上报 |
| `releaseFreePages()` | 把分配器空闲页归还操作系统 | 用户主动「清理内存」、长时间使用后回落 |
| `hashFile(path)` | 流式计算文件 SHA-256 | 大文件去重，不占用 JS 堆 |
| `hashBuffer(buffer)` | 对已有 Buffer 计算 SHA-256 | 附件上传前去重与完整性校验 |

### 2.3 加载与降级

`src/main/native.ts` 负责按需加载：

- 依次尝试 `dist` 相对路径、`app.asar.unpacked`、`process.resourcesPath` 兜底路径；
- 任一平台缺少 `.node` 二进制时只关闭原生加速，其余功能照常运行；
- 每次调用都做异常兜底，原生失败自动回退到 Node 内置实现（如 `crypto` 的 SHA-256）。

这种「能加载就加速、加载失败就降级」的模式与项目已有的 `serialport` 处理一致。

### 2.4 为什么不需要 electron-rebuild

N-API 是 ABI 稳定接口，`.node` 二进制只依赖 `node_api.h` 导出的 C 函数，不依赖 V8 内部符号。因此：

- 用本机 Node 头文件编译的模块，可直接在 Electron 中加载；
- 升级 Electron 或 Node 版本通常无需重新编译；
- `electron-builder.yml` 中已设置 `npmRebuild: false`，并保留 `asarUnpack: '**/*.node'`。

## 三、启动优化

### 3.1 已实施的措施

| 措施 | 位置 | 说明 |
|---|---|---|
| V8 编译缓存 | `src/main/startup.ts` | 主进程与 preload 字节码缓存到 userData，二次启动跳过编译 |
| 渲染进程代码缓存 | `RENDERER_WEB_PREFERENCES.v8CacheOptions` | `bypassHeatCheck`，直接复用上次编译结果 |
| 收敛新生代半空间 | `--max-semi-space-size=2` | 桌面端短生命周期对象多，减少堆膨胀 |
| 设备模块延迟加载 | `src/main/index.ts`、`tools/builtin.ts` | scanner/serial/printer 改为首次使用时动态导入 |
| 启动顺序调整 | `app.whenReady()` | 先创建窗口，权限初始化与菜单构建后移 |
| 静态资源长期缓存 | `handleLocalRendererRequest` | 带内容哈希的资源加 `immutable` 缓存头 |

### 3.2 实测结论（重要）

用 `scripts/bench-startup.mjs` 做 A/B 对比后确认：

- 窗口出现时间约 **134–270ms**，其中 Electron 自身启动约 130ms；
- 主进程模块解析 + IPC 注册约 **85ms**；
- `did-finish-load` 波动很大（800–2400ms），主要受远程接口响应影响，不是本地代码问题。

因此**编译缓存与半空间调整的收益落在测量噪声内**，不要对外宣称「启动提速 X%」。真正可复现的收益是设备模块延迟加载带来的启动模块数量下降与内存回落。

### 3.3 基准复现

```sh
cd desktop
npm run build

# 优化开启
EDU_BENCH_RUNS=6 node scripts/bench-startup.mjs

# 优化关闭（A/B 对照）
EDU_DESKTOP_NO_STARTUP_OPT=1 EDU_BENCH_RUNS=6 node scripts/bench-startup.mjs
```

`EDU_DESKTOP_STARTUP_PROFILE=1` 可打印主进程各阶段耗时（`[startup] ...`）。

## 四、内存优化

### 4.1 已实施的措施

| 措施 | 效果 |
|---|---|
| 设备模块延迟加载 | 主进程 RSS 约 245MB → 约 221–226MB（本机 3 次采样） |
| `backgroundThrottling` | 窗口不可见时降低渲染进程 CPU 与内存 |
| 关闭 `spellcheck` | 避免加载拼写检查词典 |
| 收敛新生代半空间 | 降低渲染进程堆峰值 |
| 原生 `releaseFreePages` | 手动清理时归还空闲页 |

### 4.2 未采用的方案及原因

| 方案 | 未采用原因 |
|---|---|
| `--expose-gc` | 会把 `gc` 暴露给页面，实测工作集无下降 |
| `--disable-http-cache` | 会拖慢白板视频与二次启动 |
| 关闭 GPU 加速 | 视频与画布渲染性能明显下降，得不偿失 |

### 4.3 内存诊断接口

主进程注册了 `desktop:memory-info` 与 `desktop:trim-memory`：

```ts
const info = await window.yudaoDesktop.getMemoryInfo();
// { native, residentBytes, peakResidentBytes, heapUsedBytes, totalWorkingSetBytes, processes }
await window.yudaoDesktop.trimMemory();
```

渲染进程通过 `onTrimMemory` 订阅主进程的回收请求。

## 五、N-API 与 native addon 是什么

### 5.1 native addon（原生扩展）

native addon 是用 C/C++ 编写、编译成 `.node` 动态库、可被 Node/Electron `require()` 加载的模块。它让 JavaScript 能调用操作系统能力或高性能计算：

- **操作系统能力**：串口、打印机、扫描仪、系统级内存与进程信息；
- **性能敏感计算**：加密、压缩、图像处理、音视频编解码；
- **复用已有 C/C++ 库**：FFmpeg、OpenCV、SQLite 等。

加载时 Node 会执行模块的初始化函数，把导出的函数注册到 `exports` 上。

### 5.2 N-API（Node-API）

N-API 是 Node.js 提供的 **C 语言稳定 ABI 接口**（头文件 `node_api.h`），用于编写原生扩展。它解决的核心问题是 **ABI 兼容性**：

| 维度 | 直接用 V8 API | 用 N-API |
|---|---|---|
| 依赖 | V8 内部 C++ 接口 | 稳定的 C 函数表 |
| Node 大版本升级 | 通常需要重新编译 | 一般无需重新编译 |
| Electron 版本升级 | 需要 `electron-rebuild` | 一般无需重新编译 |
| 语言 | C++ | C 或 C++ 都可以 |
| 跨运行时 | 仅 Node | Node、Electron、部分其他运行时 |

N-API 有版本号（本机为 `napi: 10`，`binding.gyp` 中声明 `NAPI_VERSION=8` 以保证兼容更多运行时）。高版本运行时可以加载低 N-API 版本的模块。

### 5.3 二者关系

- **native addon** 是「原生扩展」这个大类；
- **N-API** 是编写这类扩展的推荐接口之一；
- 用 N-API 写的 addon，跨 Node/Electron 版本几乎不用重新编译，这正是本项目选择它的原因。

### 5.4 本项目为什么用纯 C 而不是 node-addon-api

- `node-addon-api` 是 C++ 封装，会引入 C++ 运行时与更多构建依赖；
- 本项目只需要内存查询、页归还、SHA-256 三件事，纯 C 已足够；
- 纯 C 编译产物更小、启动更快、跨平台构建更简单（Windows 只需额外链接 `psapi.lib`）。

### 5.5 常见坑

1. **`.node` 不能放在 asar 内**：Electron 必须从真实文件系统加载，因此需要 `asarUnpack`。
2. **路径要兼容开发与打包**：开发时在 `dist` 旁，打包后在 `app.asar.unpacked`，需要多路径兜底。
3. **平台二进制要分别提供**：macOS（arm64/x64）、Windows（x64）需各自编译。
4. **构建机需要 C 工具链**：macOS 需 Xcode Command Line Tools，Windows 需 MSVC Build Tools。
5. **异常必须捕获**：原生模块加载失败不应导致整个应用崩溃，要能降级。

## 六、验证命令

```sh
cd desktop

# 原生模块在 Electron 中的可用性与哈希正确性
node scripts/verify-native.mjs

# 设备模块延迟加载（启动不加载，调用后才加载）
node scripts/verify-lazy.mjs

# 启动与内存基准
EDU_BENCH_RUNS=6 node scripts/bench-startup.mjs

# 界面冒烟
node scripts/smoke.mjs
```
