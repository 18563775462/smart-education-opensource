import path from 'node:path';
import { performance } from 'node:perf_hooks';

/**
 * 轻量启动计时器。
 *
 * 默认关闭，设置 EDU_DESKTOP_STARTUP_PROFILE=1 后把各阶段耗时打印到控制台。
 * 用于量化「哪一段真的慢」，避免凭感觉优化。
 */
const enabled = process.env.EDU_DESKTOP_STARTUP_PROFILE === '1';
const origin = performance.now();
const phases: Array<{ at: number; label: string }> = [];

export function markStartup(label: string): void {
  if (!enabled) {
    return;
  }
  phases.push({ at: performance.now() - origin, label });
}

export function reportStartup(): void {
  if (!enabled || phases.length === 0) {
    return;
  }
  const lines = phases.map(
    (phase) => `${phase.label}=${phase.at.toFixed(1)}ms`,
  );
  console.log(`[startup] 主进程模块加载起算：${lines.join(' ')}`);
}

/**
 * 打印主进程已加载的本地模块，用于确认设备类模块是否被延迟加载。
 * 仅在 EDU_DESKTOP_STARTUP_PROFILE=1 时输出，不影响正常启动。
 */
export function reportLoadedModules(): void {
  if (!enabled) {
    return;
  }
  const cache = (require('node:module') as { _cache?: Record<string, unknown> })
    ._cache;
  const modules = Object.keys(cache ?? {})
    .filter((key) => key.includes(`${path.sep}dist${path.sep}main${path.sep}`))
    .map((key) => path.basename(key))
    .sort();
  console.log(`[startup] 已加载主进程模块：${modules.join(',')}`);
}
