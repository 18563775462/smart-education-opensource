import { _electron as electron } from 'playwright-core';

const env = { ...process.env, AGENT_DESKTOP_LOCAL: '1' };
delete env.AGENT_DESKTOP_DEV;
delete env.ELECTRON_RUN_AS_NODE;

const app = await electron.launch({ args: ['.'], cwd: process.cwd(), env });
try {
  const page = await app.firstWindow({ timeout: 60_000 });
  await page.waitForLoadState('domcontentloaded');
  // 走真实渲染进程 → preload → IPC → 主进程 → 原生模块链路
  const result = await page.evaluate(async () => {
    const bridge = window.yudaoDesktop;
    if (!bridge?.getMemoryInfo) {
      return { error: 'preload 未暴露 getMemoryInfo' };
    }
    const info = await bridge.getMemoryInfo();
    const trim = await bridge.trimMemory?.();
    const after = await bridge.getMemoryInfo();
    return {
      native: info.native,
      beforeRssMb: Math.round(info.residentBytes / 1024 / 1024),
      afterRssMb: Math.round(after.residentBytes / 1024 / 1024),
      heapUsedMb: Math.round(info.heapUsedBytes / 1024 / 1024),
      totalWorkingSetMb: Math.round(info.totalWorkingSetBytes / 1024 / 1024),
      processCount: info.processes.length,
      trim,
    };
  });
  console.log(JSON.stringify(result, null, 2));
} finally {
  await app.close();
}
