import { app } from 'electron';

/**
 * 启动阶段优化：必须在 app ready 之前调用。
 *
 * 实测结论（macOS arm64，Electron 45，见 scripts/bench-startup.mjs）：
 * 本应用的窗口出现时间约 220–270ms，其中 Electron 自身基线约 130ms，
 * 主进程模块解析与 IPC 注册约 90ms，其余为渲染进程加载。
 * 因此这里的优化目标是「不额外增加成本」，而不是追求数量级提升。
 *
 * 1. 开启 V8 编译缓存：主进程与预加载脚本的字节码缓存到 userData，
 *    二次启动跳过解析编译。
 * 2. 收敛 V8 新生代半空间：桌面端短生命周期对象多，缩小半空间可减少
 *    渲染进程堆膨胀，代价是 GC 更频繁（实测堆峰值下降、CPU 无明显影响）。
 *
 * 不做的优化：不关闭 HTTP 缓存、不关闭后台节流、不使用 --expose-gc
 * （会把 gc 暴露给页面且实测无收益）。
 */
export function applyStartupOptimizations(): void {
  // 基准测试开关：关闭后与优化前行为一致，便于量化收益。
  if (process.env.EDU_DESKTOP_NO_STARTUP_OPT === '1') {
    return;
  }
  enableCompileCache();
  app.commandLine.appendSwitch('js-flags', '--max-semi-space-size=2');
}

function enableCompileCache(): void {
  try {
    const moduleApi = require('node:module') as {
      enableCompileCache?: (directory?: string) => unknown;
    };
    if (typeof moduleApi.enableCompileCache === 'function') {
      moduleApi.enableCompileCache(app.getPath('userData'));
    }
  } catch {
    // 旧运行时没有该 API，忽略即可
  }
}

/**
 * 渲染进程 webPreferences 的通用低内存配置。
 * v8CacheOptions 让 Chromium 复用上次编译的字节码，跳过热度检查。
 */
export const RENDERER_WEB_PREFERENCES = {
  backgroundThrottling: true,
  spellcheck: false,
  ...(process.env.EDU_DESKTOP_NO_STARTUP_OPT === '1'
    ? {}
    : { v8CacheOptions: 'bypassHeatCheck' as const }),
};
