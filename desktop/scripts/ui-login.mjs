import { chromium } from 'playwright-core';
import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';

import { decodePng } from './lib/png.mjs';

const CDP = process.env.AGENT_DESKTOP_CDP || 'http://127.0.0.1:9333';
const USERNAME = process.env.EDU_USERNAME;
const PASSWORD = process.env.EDU_PASSWORD;
if (!USERNAME || !PASSWORD) {
  throw new Error('请通过 EDU_USERNAME / EDU_PASSWORD 提供测试账号，仓库不内置默认口令');
}

function toGray(image) {
  const gray = new Float32Array(image.width * image.height);
  for (let index = 0; index < gray.length; index += 1) {
    const o = index * 4;
    gray[index] =
      0.299 * image.data[o] + 0.587 * image.data[o + 1] + 0.114 * image.data[o + 2];
  }
  return gray;
}

function findPiece(image) {
  const mask = [];
  let minX = image.width;
  let minY = image.height;
  let maxX = -1;
  for (let y = 0; y < image.height; y += 1) {
    for (let x = 0; x < image.width; x += 1) {
      if (image.data[(y * image.width + x) * 4 + 3] > 40) {
        mask.push([x, y]);
        minX = Math.min(minX, x);
        minY = Math.min(minY, y);
        maxX = Math.max(maxX, x);
      }
    }
  }
  return { mask, maxX, minX, minY };
}

function ncc(bgGray, bgWidth, pieceGray, pieceWidth, mask, x, y, ox, oy) {
  const a = [];
  const b = [];
  for (const [px, py] of mask) {
    const bx = x + (px - ox);
    const by = y + (py - oy);
    const bgIndex = by * bgWidth + bx;
    if (bx < 0 || by < 0 || bx >= bgWidth || bgIndex >= bgGray.length) {
      continue;
    }
    a.push(pieceGray[py * pieceWidth + px]);
    b.push(bgGray[bgIndex]);
  }
  if (a.length < mask.length * 0.6) {
    return -1;
  }
  const mean = (values) => values.reduce((t, v) => t + v, 0) / values.length;
  const ma = mean(a);
  const mb = mean(b);
  let va = 0;
  let vb = 0;
  let cov = 0;
  for (let i = 0; i < a.length; i += 1) {
    const da = a[i] - ma;
    const db = b[i] - mb;
    va += da * da;
    vb += db * db;
    cov += da * db;
  }
  return va && vb ? cov / Math.sqrt(va * vb) : -1;
}

function solve(bgBase64, pieceBase64) {
  writeFileSync('/tmp/ui-bg.jpg', Buffer.from(bgBase64, 'base64'));
  writeFileSync('/tmp/ui-piece.png', Buffer.from(pieceBase64, 'base64'));
  execFileSync(
    'sips',
    ['-s', 'format', 'png', '/tmp/ui-bg.jpg', '--out', '/tmp/ui-bg.png'],
    { stdio: 'ignore' },
  );
  const bg = decodePng(readFileSync('/tmp/ui-bg.png'));
  const piece = decodePng(readFileSync('/tmp/ui-piece.png'));
  const bgGray = toGray(bg);
  const pieceGray = toGray(piece);
  const { mask, minX, minY, maxX } = findPiece(piece);
  const candidates = [];
  for (let x = 0; x <= bg.width - (maxX - minX + 1); x += 1) {
    candidates.push({
      score: ncc(bgGray, bg.width, pieceGray, piece.width, mask, x, minY, minX, minY),
      x,
    });
  }
  candidates.sort((l, r) => r.score - l.score);
  return { best: candidates[0], naturalWidth: bg.width, pieceY: minY };
}

const browser = await chromium.connectOverCDP(CDP);
const page = browser.contexts()[0].pages()[0];

try {
  if (!page.url().includes('/auth/login')) {
    await page.goto('https://edu.example.com/#/auth/login', {
      waitUntil: 'domcontentloaded',
    });
    await page.waitForTimeout(3000);
  }
  await page.waitForSelector('form input', { timeout: 30000 });
  const inputs = page.locator('form input');
  const count = await inputs.count();
  let usernameInput;
  let passwordInput;
  for (let index = 0; index < count; index += 1) {
    const type = await inputs.nth(index).evaluate((element) => element.type);
    if (type === 'password') {
      passwordInput = inputs.nth(index);
    } else if (!usernameInput && (type === 'text' || type === 'input')) {
      usernameInput = inputs.nth(index);
    }
  }
  await usernameInput.fill(USERNAME);
  await passwordInput.fill(PASSWORD);

  const loginButton = page
    .locator('button')
    .filter({ hasText: /^登录$/ })
    .first();
  await loginButton.click();

  await page.waitForSelector('.verify-img-panel img', { timeout: 15000 });
  await page.waitForTimeout(300);

  const captcha = await page.evaluate(() => {
    const bg = document.querySelector('.verify-img-panel img');
    const piece = document.querySelector('.verify-sub-block img');
    const panel = document.querySelector('.verify-img-panel');
    return {
      background: bg?.src,
      displayWidth: panel?.getBoundingClientRect().width,
      piece: piece?.src,
    };
  });
  if (!captcha.background || !captcha.piece) {
    console.log(JSON.stringify({ reason: 'captcha images not found', status: 'NO_CAPTCHA' }));
    process.exit(1);
  }

  const solved = solve(
    captcha.background.replace(/^data:image\/[a-z]+;base64,/i, ''),
    captcha.piece.replace(/^data:image\/[a-z]+;base64,/i, ''),
  );
  const distance = (solved.best.x * captcha.displayWidth) / solved.naturalWidth;

  const handle = page.locator('.verify-move-block');
  const box = await handle.boundingBox();
  const startX = box.x + box.width / 2;
  const startY = box.y + box.height / 2;
  await page.mouse.move(startX, startY);
  await page.mouse.down();
  await page.mouse.move(startX + distance, startY, { steps: 18 });
  await page.mouse.up();

  await page.waitForTimeout(4000);

  const toast = await page
    .locator('.el-message')
    .allInnerTexts()
    .catch(() => []);
  const url = page.url();
  await page.screenshot({ path: '/tmp/desktop-ui-login.png' });

  console.log(
    JSON.stringify(
      {
        captchaX: solved.best.x,
        displayWidth: captcha.displayWidth,
        distance: Math.round(distance),
        score: Number(solved.best.score.toFixed(4)),
        status: url.includes('/edu/agent')
          ? 'LOGIN_OK'
          : 'LOGIN_NOT_COMPLETED',
        toast,
        url,
      },
      null,
      2,
    ),
  );
} finally {
  await browser.close();
}
