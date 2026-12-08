import crypto from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';

import { decodePng } from './lib/png.mjs';

const BASE = process.env.EDU_BASE_URL || 'http://127.0.0.1:48080';
const USERNAME = process.env.EDU_USERNAME;
const PASSWORD = process.env.EDU_PASSWORD;
if (!USERNAME || !PASSWORD) {
  throw new Error('请通过 EDU_USERNAME / EDU_PASSWORD 提供测试账号，仓库不内置默认口令');
}
const TENANT = process.env.EDU_TENANT || '1';
const UA =
  'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/156.0.0.0 Safari/537.36';

function aesEncrypt(data, key) {
  const algorithm = key.length === 32 ? 'aes-256-ecb' : 'aes-128-ecb';
  const cipher = crypto.createCipheriv(algorithm, Buffer.from(key, 'utf8'), null);
  return Buffer.concat([cipher.update(data, 'utf8'), cipher.final()]).toString(
    'base64',
  );
}

async function postJson(path, body) {
  const response = await fetch(`${BASE}${path}`, {
    body: JSON.stringify(body),
    headers: {
      'Content-Type': 'application/json',
      'User-Agent': UA,
      'tenant-id': TENANT,
    },
    method: 'POST',
  });
  return response.json();
}

function toGray(image) {
  const gray = new Float32Array(image.width * image.height);
  for (let index = 0; index < gray.length; index += 1) {
    const offset = index * 4;
    gray[index] =
      0.299 * image.data[offset] +
      0.587 * image.data[offset + 1] +
      0.114 * image.data[offset + 2];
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
  const mean = (values) =>
    values.reduce((total, value) => total + value, 0) / values.length;
  const meanA = mean(a);
  const meanB = mean(b);
  let varianceA = 0;
  let varianceB = 0;
  let covariance = 0;
  for (let index = 0; index < a.length; index += 1) {
    const da = a[index] - meanA;
    const db = b[index] - meanB;
    varianceA += da * da;
    varianceB += db * db;
    covariance += da * db;
  }
  return varianceA && varianceB
    ? covariance / Math.sqrt(varianceA * varianceB)
    : -1;
}

function solveCaptcha(captcha) {
  writeFileSync(
    '/tmp/captcha-bg.jpg',
    Buffer.from(captcha.originalImageBase64, 'base64'),
  );
  writeFileSync(
    '/tmp/captcha-piece.png',
    Buffer.from(captcha.jigsawImageBase64, 'base64'),
  );
  execFileSync(
    'sips',
    ['-s', 'format', 'png', '/tmp/captcha-bg.jpg', '--out', '/tmp/captcha-bg.png'],
    { stdio: 'ignore' },
  );

  const background = decodePng(readFileSync('/tmp/captcha-bg.png'));
  const piece = decodePng(readFileSync('/tmp/captcha-piece.png'));
  const bgGray = toGray(background);
  const pieceGray = toGray(piece);
  const { mask, minX, minY, maxX } = findPiece(piece);
  const pieceWidth = maxX - minX + 1;
  const candidates = [];
  for (let x = 0; x <= background.width - pieceWidth; x += 1) {
    candidates.push({
      score: ncc(bgGray, background.width, pieceGray, piece.width, mask, x, minY, minX, minY),
      x,
    });
  }
  candidates.sort((left, right) => right.score - left.score);
  return { candidates, pieceY: minY };
}

async function tryLogin() {
  const created = await postJson('/admin-api/system/captcha/get', {
    captchaType: 'blockPuzzle',
  });
  const captcha = created?.repData;
  if (!captcha?.token) {
    return {
      message: created?.repMsg || '验证码获取失败',
      repCode: created?.repCode,
      status: 'CAPTCHA_FAILED',
    };
  }

  const solved = solveCaptcha(captcha);
  const candidates = solved.candidates.slice(0, 4);
  const yValues = [solved.pieceY, 5];

  for (const candidate of candidates) {
    for (const y of yValues) {
      const x = Math.round(candidate.x);
      const pointJson = aesEncrypt(
        JSON.stringify({ x, y }),
        captcha.secretKey,
      );
      const checked = await postJson('/admin-api/system/captcha/check', {
        captchaType: 'blockPuzzle',
        pointJson,
        token: captcha.token,
      });
      const repCode = checked?.repCode;
      if (repCode !== '0000') {
        continue;
      }
      const captchaVerification = aesEncrypt(
        `${captcha.token}---${JSON.stringify({ x, y })}`,
        captcha.secretKey,
      );
      const login = await postJson('/admin-api/system/auth/login', {
        captchaVerification,
        password: PASSWORD,
        username: USERNAME,
      });
      if (login?.code === 0 && login.data?.accessToken) {
        writeFileSync(
          '/tmp/edu-desktop-token.json',
          JSON.stringify(
            {
              accessToken: login.data.accessToken,
              refreshToken: login.data.refreshToken,
              tenantId: Number(TENANT),
              expiresTime: login.data.expiresTime,
            },
            null,
            2,
          ),
          { mode: 0o600 },
        );
        return {
          captchaPoint: { x, y },
          solveScore: Number(candidate.score.toFixed(4)),
          status: 'LOGIN_OK',
          user: USERNAME,
        };
      }
      return {
        code: login?.code,
        message: login?.msg,
        status: 'LOGIN_REJECTED',
      };
    }
  }
  return {
    best: Number(candidates[0]?.score?.toFixed(4) ?? -1),
    status: 'CAPTCHA_SOLVE_FAILED',
  };
}

const result = await tryLogin().catch((error) => ({
  message: error.message,
  status: 'ERROR',
}));
console.log(JSON.stringify(result, null, 2));
