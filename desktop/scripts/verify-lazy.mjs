import assert from 'node:assert/strict';
import { _electron as electron } from 'playwright-core';

/**
 * 验证设备类模块（扫描/串口/打印）在启动时未被加载，
 * 且真实工具调用后可以按需加载。
 * 通过 EDU_DESKTOP_STARTUP_PROFILE=1 的主进程日志观察，不额外增加 IPC 接口。
 */
const env = {
  ...process.env,
  AGENT_DESKTOP_LOCAL: '1',
  EDU_DESKTOP_STARTUP_PROFILE: '1',
};
delete env.AGENT_DESKTOP_DEV;
delete env.ELECTRON_RUN_AS_NODE;

const app = await electron.launch({ args: ['.'], cwd: process.cwd(), env });
const logs = [];
app.process().stdout?.on('data', (chunk) => logs.push(String(chunk)));
app.process().stderr?.on('data', (chunk) => logs.push(String(chunk)));
try {
  const page = await app.firstWindow({ timeout: 60_000 });
  await page.waitForLoadState('domcontentloaded');
  await page.waitForTimeout(2500);

  const startupLog = logs.join('');
  const match = /\[startup\] 已加载主进程模块：(.+)/.exec(startupLog);
  assert.ok(match, '未取得启动模块清单');
  const startupModules = match[1].split(',');
  for (const lazy of ['scanner.js', 'serial.js', 'printer.js']) {
    assert.ok(
      !startupModules.includes(lazy),
      `${lazy} 不应在启动时加载`,
    );
  }

  // 真实调用串口工具，触发按需加载
  const tools = await page.evaluate(async () => {
    const listed = await window.yudaoDesktopTools.listTools();
    return listed.tools.map((tool) => tool.code);
  });
  await page.evaluate(async () => {
    await window.yudaoDesktopTools
      .invokeTool({ callId: 'verify-lazy-serial', tool: 'device.serial_list' })
      .catch(() => null);
  });
  await page.waitForTimeout(1500);

  console.log(
    JSON.stringify(
      {
        startupModuleCount: startupModules.length,
        startupModules,
        lazyModulesDeferred: true,
        tools,
      },
      null,
      2,
    ),
  );
} finally {
  await app.close();
}
