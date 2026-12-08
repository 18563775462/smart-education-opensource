import { _electron as electron } from 'playwright-core';

/**
 * 启动基准：冷启动一次，随后热启动多次取中位数。
 * 用法：EDU_BENCH_RUNS=6 node scripts/bench-startup.mjs
 * A/B 对比：EDU_DESKTOP_NO_STARTUP_OPT=1 关闭启动优化后重复执行本脚本。
 */
const RUNS = Number(process.env.EDU_BENCH_RUNS || 6);

async function runOnce() {
  const env = { ...process.env, AGENT_DESKTOP_LOCAL: '1' };
  delete env.AGENT_DESKTOP_DEV;
  delete env.ELECTRON_RUN_AS_NODE;
  const startedAt = Date.now();
  const app = await electron.launch({ args: ['.'], cwd: process.cwd(), env });
  try {
    const page = await app.firstWindow({ timeout: 60_000 });
    const windowMs = Date.now() - startedAt;
    await page.waitForLoadState('domcontentloaded', { timeout: 60_000 });
    const domMs = Date.now() - startedAt;
    await page.waitForTimeout(1500);
    const metrics = await page.evaluate(async () => {
      const info = await window.yudaoDesktop.getMemoryInfo();
      return {
        mainRssMb: Math.round(info.residentBytes / 1024 / 1024),
        totalWorkingSetMb: Math.round(info.totalWorkingSetBytes / 1024 / 1024),
      };
    });
    return { windowMs, domMs, ...metrics };
  } finally {
    await app.close();
  }
}

function median(values) {
  const sorted = [...values].sort((a, b) => a - b);
  const middle = Math.floor(sorted.length / 2);
  return sorted.length % 2
    ? sorted[middle]
    : Math.round((sorted[middle - 1] + sorted[middle]) / 2);
}

const runs = [];
for (let index = 0; index < RUNS; index += 1) {
  runs.push(await runOnce());
}
const warm = runs.slice(1);
console.log(
  JSON.stringify(
    {
      mode: process.env.EDU_DESKTOP_NO_STARTUP_OPT === '1' ? '优化关闭' : '优化开启',
      cold: runs[0],
      warmMedian: {
        windowMs: median(warm.map((item) => item.windowMs)),
        domMs: median(warm.map((item) => item.domMs)),
        mainRssMb: median(warm.map((item) => item.mainRssMb)),
        totalWorkingSetMb: median(warm.map((item) => item.totalWorkingSetMb)),
      },
    },
    null,
    2,
  ),
);
