import { chromium } from 'playwright-core';

const CDP_ENDPOINT = process.env.AGENT_DESKTOP_CDP || 'http://127.0.0.1:9333';
const PROMPT = process.env.AGENT_DESKTOP_PROMPT || '查询我本学期的任课班级和学科';

const browser = await chromium.connectOverCDP(CDP_ENDPOINT);
const page = browser.contexts()[0].pages()[0];

const consoleErrors = [];
const failedRequests = [];
page.on('console', (message) => {
  if (message.type() === 'error') {
    consoleErrors.push(message.text());
  }
});
page.on('requestfailed', (request) => {
  failedRequests.push({ error: request.failure()?.errorText, url: request.url() });
});

try {
  await page.waitForURL(/\/#\/edu\/agent/, { timeout: 120000 }).catch(() => {});
  if (!page.url().includes('/edu/agent')) {
    console.log(
      JSON.stringify(
        { status: 'NOT_LOGGED_IN', title: await page.title(), url: page.url() },
        null,
        2,
      ),
    );
    process.exit(2);
  }

  await page.waitForTimeout(2500);

  const layout = await page.evaluate(() => {
    const visible = (selector) => {
      const element = document.querySelector(selector);
      if (!element) {
        return false;
      }
      const rect = element.getBoundingClientRect();
      return rect.width > 0 && rect.height > 0;
    };
    return {
      adminHeader: visible('.vben-layout-header') || visible('header.vben-layout-header'),
      agentHeader: visible('.chat-header'),
      agentShell: Boolean(document.querySelector('.agent-shell')),
      adminSidebar:
        visible('.vben-layout-sidebar') ||
        visible('aside.vben-layout-aside') ||
        Boolean(document.querySelector('.vben-menu')),
      composer: Boolean(document.querySelector('.composer textarea')),
      conversationPanel: visible('.conversation-panel'),
      tabbar: Boolean(document.querySelector('.vben-tabbar')),
    };
  });

  const textarea = page.locator('.composer textarea').first();
  await textarea.fill(PROMPT);
  await textarea.press('Enter');

  const response = await page
    .waitForFunction(
      () => {
        const bubbles = document.querySelectorAll(
          '.message-row.assistant .message-bubble',
        );
        const last = bubbles[bubbles.length - 1];
        if (!last) {
          return false;
        }
        const text = (last.innerText || '').trim();
        return text.length > 12 && !last.querySelector('.typing-cursor');
      },
      { timeout: 120000 },
    )
    .then(async () => {
      return page.evaluate(() => {
        const bubbles = document.querySelectorAll(
          '.message-row.assistant .message-bubble',
        );
        const last = bubbles[bubbles.length - 1];
        return {
          citations: last?.querySelectorAll('.citations .citation-item').length ?? 0,
          text: (last?.innerText || '').replaceAll(/\s+/g, ' ').slice(0, 160),
        };
      });
    })
    .catch(() => null);

  await page.screenshot({ path: '/tmp/desktop-agent-verified.png' });

  console.log(
    JSON.stringify(
      {
        status: response ? 'PASS' : 'NO_RESPONSE',
        url: page.url(),
        layout,
        response,
        consoleErrors,
        failedRequests,
      },
      null,
      2,
    ),
  );
  process.exit(response ? 0 : 1);
} finally {
  await browser.close();
}
