import { _electron as electron } from 'playwright-core';

const env = { ...process.env };
if (env.AGENT_DESKTOP_DEV !== '1') {
  delete env.AGENT_DESKTOP_DEV;
}

const executablePath = process.env.AGENT_DESKTOP_EXECUTABLE;

const app = await electron.launch({
  ...(executablePath
    ? { executablePath }
    : { args: ['.'], cwd: process.cwd() }),
  env,
});

const consoleErrors = [];

try {
  const page = await app.firstWindow();
  page.on('console', (message) => {
    if (message.type() === 'error') {
      consoleErrors.push(message.text());
    }
  });
  const failedRequests = [];
  page.on('requestfailed', (request) => {
    failedRequests.push({
      error: request.failure()?.errorText,
      url: request.url(),
    });
  });
  await page.waitForLoadState('domcontentloaded');
  await page.waitForTimeout(12000);

  const preferences = await page.evaluate(() => {
    const result = {};
    for (let index = 0; index < localStorage.length; index += 1) {
      const key = localStorage.key(index);
      if (key && /prefer/i.test(key)) {
        result[key] = localStorage.getItem(key);
      }
    }
    return result;
  });

  const result = {
    bridge: await page.evaluate(() => Boolean(window.yudaoDesktop?.isDesktop)),
    bodyText: (await page.evaluate(() => document.body.innerText))
      .replaceAll(/\s+/g, ' ')
      .slice(0, 120),
    consoleErrors,
    failedRequests,
    preferences,
    title: await page.title(),
    url: page.url(),
  };
  console.log(JSON.stringify(result, null, 2));

  await page.screenshot({ path: '/tmp/desktop-agent-smoke.png' });
} finally {
  await app.close();
}
