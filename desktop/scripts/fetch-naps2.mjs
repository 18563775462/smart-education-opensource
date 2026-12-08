import { execFile, execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import {
  closeSync,
  cpSync,
  existsSync,
  mkdirSync,
  openSync,
  readFileSync,
  readdirSync,
  rmSync,
  statSync,
  writeSync,
} from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { promisify } from 'node:util';

const execFileAsync = promisify(execFile);

const NAPS2_VERSION = process.env.NAPS2_VERSION?.trim() || '8.6.0';
const KNOWN_SHA256 = {
  '8.6.0': '5337339764A948722A7B1D3286116AD486A633C13EC006C81EEE3A99B9AF12E2',
};
const EXPECTED_SHA256 = (
  process.env.NAPS2_SHA256?.trim() ||
  KNOWN_SHA256[NAPS2_VERSION] ||
  ''
).toUpperCase();
const OFFICIAL_URL = `https://github.com/cyanfish/naps2/releases/download/v${NAPS2_VERSION}/naps2-${NAPS2_VERSION}-win-x64.zip`;
const DOWNLOAD_BASE = process.env.NAPS2_DOWNLOAD_BASE?.trim();
const NORMALIZED_BASE = DOWNLOAD_BASE
  ? DOWNLOAD_BASE.endsWith('/')
    ? DOWNLOAD_BASE
    : `${DOWNLOAD_BASE}/`
  : '';
const DOWNLOAD_SOURCES = DOWNLOAD_BASE
  ? [`${NORMALIZED_BASE}${OFFICIAL_URL}`]
  : [
      OFFICIAL_URL,
      `https://ghproxy.net/${OFFICIAL_URL}`,
      `https://gh-proxy.com/${OFFICIAL_URL}`,
    ];
const CHUNK_SIZE = 4 * 1024 * 1024;
const CONCURRENCY = 8;

const currentDir = path.dirname(fileURLToPath(import.meta.url));
const desktopDir = path.join(currentDir, '..');
const vendorDir = path.join(desktopDir, 'vendor', 'naps2');
const appDir = path.join(vendorDir, 'App');
const consoleExe = path.join(appDir, 'NAPS2.Console.exe');
const licenseFile = path.join(appDir, 'license.txt');

function directorySize(directory) {
  let total = 0;
  for (const name of readdirSync(directory)) {
    const fullPath = path.join(directory, name);
    const info = statSync(fullPath);
    total += info.isDirectory() ? directorySize(fullPath) : info.size;
  }
  return total;
}

function curlCommand() {
  return process.platform === 'win32' ? 'curl.exe' : 'curl';
}

function sha256(filePath) {
  return createHash('sha256')
    .update(readFileSync(filePath))
    .digest('hex')
    .toUpperCase();
}

function extractZip(zipPath, destination) {
  mkdirSync(destination, { recursive: true });
  if (process.platform === 'win32') {
    execFileSync(
      'powershell.exe',
      [
        '-NoProfile',
        '-NonInteractive',
        '-Command',
        `Expand-Archive -LiteralPath '${zipPath.replaceAll("'", "''")}' -DestinationPath '${destination.replaceAll("'", "''")}' -Force`,
      ],
      { stdio: 'inherit' },
    );
    return;
  }
  // NAPS2 的 Windows 便携包使用反斜杠作为路径分隔符，
  // unzip 会把整个路径当成文件名。这里用 Python 归一化后解压。
  const pythonScript = [
    'import os, sys, zipfile',
    'zip_path, dest = sys.argv[1], sys.argv[2]',
    'with zipfile.ZipFile(zip_path) as archive:',
    '    for info in archive.infolist():',
    "        name = info.filename.replace('\\\\', '/')",
    '        if name.endswith("/") or not name:',
    '            continue',
    '        target = os.path.join(dest, name)',
    '        os.makedirs(os.path.dirname(target), exist_ok=True)',
    '        with archive.open(info) as source, open(target, "wb") as output:',
    '            output.write(source.read())',
  ].join('\n');
  try {
    execFileSync('python3', ['-c', pythonScript, zipPath, destination], {
      stdio: 'inherit',
    });
    return;
  } catch (error) {
    console.warn(
      `[naps2] Python 解压失败，尝试 bsdtar：${error instanceof Error ? error.message : error}`,
    );
  }
  rmSync(destination, { force: true, recursive: true });
  mkdirSync(destination, { recursive: true });
  execFileSync('bsdtar', ['-xf', zipPath, '-C', destination], {
    stdio: 'inherit',
  });
}

async function contentLength(source) {
  const { stdout } = await execFileAsync(
    curlCommand(),
    [
      '-L',
      '--fail',
      '-s',
      '-I',
      '--connect-timeout',
      '15',
      '--max-time',
      '30',
      source,
    ],
    { maxBuffer: 1024 * 1024 },
  );
  const match = stdout.match(/content-length:\s*(\d+)/i);
  return match ? Number(match[1]) : undefined;
}

async function downloadRange(source, start, end, target) {
  const expected = end - start + 1;
  await execFileAsync(
    curlCommand(),
    [
      '-L',
      '--fail',
      '-s',
      '--connect-timeout',
      '15',
      '--max-time',
      '300',
      '--range',
      `${start}-${end}`,
      '-o',
      target,
      source,
    ],
    { maxBuffer: 1024 * 1024 },
  );
  if (!existsSync(target) || statSync(target).size !== expected) {
    throw new Error(`分片大小不正确：${path.basename(target)}`);
  }
}

async function downloadParallel(source, target) {
  const length = await contentLength(source);
  if (!length || length <= CHUNK_SIZE) {
    return false;
  }
  const partsDir = path.join(vendorDir, 'parts');
  rmSync(partsDir, { force: true, recursive: true });
  mkdirSync(partsDir, { recursive: true });

  const ranges = [];
  for (let start = 0; start < length; start += CHUNK_SIZE) {
    ranges.push({
      end: Math.min(start + CHUNK_SIZE - 1, length - 1),
      index: ranges.length,
      start,
    });
  }

  let next = 0;
  const workers = Array.from(
    { length: Math.min(CONCURRENCY, ranges.length) },
    async () => {
      while (next < ranges.length) {
        const range = ranges[next++];
        await downloadRange(
          source,
          range.start,
          range.end,
          path.join(partsDir, `part-${String(range.index).padStart(4, '0')}`),
        );
      }
    },
  );
  await Promise.all(workers);

  const fd = openSync(target, 'w');
  try {
    for (const range of ranges) {
      writeSync(
        fd,
        readFileSync(
          path.join(partsDir, `part-${String(range.index).padStart(4, '0')}`),
        ),
      );
    }
  } finally {
    closeSync(fd);
  }
  rmSync(partsDir, { force: true, recursive: true });
  return statSync(target).size === length;
}

async function download(source, target) {
  try {
    if (await downloadParallel(source, target)) {
      return;
    }
  } catch (error) {
    console.warn(
      `[naps2] 分片下载失败，回退单连接：${error instanceof Error ? error.message : error}`,
    );
    rmSync(target, { force: true });
  }
  await execFileAsync(
    curlCommand(),
    [
      '-L',
      '--fail',
      '--retry',
      '1',
      '--connect-timeout',
      '20',
      '-o',
      target,
      source,
    ],
    { stdio: 'inherit' },
  );
}

if (existsSync(consoleExe) && existsSync(licenseFile)) {
  const size = directorySize(appDir);
  console.log(
    `[naps2] 已存在 NAPS2 便携版：${appDir}（${(size / 1024 / 1024).toFixed(1)} MB）`,
  );
  process.exit(0);
}

console.log(`[naps2] 下载 NAPS2 ${NAPS2_VERSION} Windows x64 便携版...`);
mkdirSync(vendorDir, { recursive: true });
const zipPath = path.join(vendorDir, `naps2-${NAPS2_VERSION}-win-x64.zip`);
const extractDir = path.join(vendorDir, 'extract');

let downloaded = false;
let lastError;
if (existsSync(zipPath) && statSync(zipPath).size > 0) {
  if (!EXPECTED_SHA256 || sha256(zipPath) === EXPECTED_SHA256) {
    console.log('[naps2] 复用已下载的压缩包');
    downloaded = true;
  } else {
    rmSync(zipPath, { force: true });
  }
}
if (!downloaded) {
  for (const source of DOWNLOAD_SOURCES) {
    console.log(`[naps2] ${source}`);
    try {
      await download(source, zipPath);
      if (existsSync(zipPath) && statSync(zipPath).size > 0) {
        downloaded = true;
        break;
      }
    } catch (error) {
      lastError = error;
      console.warn('[naps2] 当前下载源失败，尝试下一个...');
    }
  }
}
if (!downloaded) {
  throw lastError ?? new Error('NAPS2 下载失败，请检查网络后重试');
}

if (EXPECTED_SHA256) {
  const actual = sha256(zipPath);
  if (actual !== EXPECTED_SHA256) {
    rmSync(zipPath, { force: true });
    throw new Error(
      `NAPS2 SHA-256 校验失败：期望 ${EXPECTED_SHA256}，实际 ${actual}`,
    );
  }
  console.log('[naps2] SHA-256 校验通过');
} else {
  console.warn('[naps2] 未配置 SHA-256，跳过校验');
}

try {
  rmSync(extractDir, { force: true, recursive: true });
  extractZip(zipPath, extractDir);
  const extractedApp = path.join(extractDir, 'App');
  if (!existsSync(path.join(extractedApp, 'NAPS2.Console.exe'))) {
    throw new Error('NAPS2 压缩包中未找到 App/NAPS2.Console.exe');
  }
  rmSync(appDir, { force: true, recursive: true });
  cpSync(extractedApp, appDir, { recursive: true });
  if (!existsSync(consoleExe) || !existsSync(licenseFile)) {
    throw new Error('NAPS2 便携版复制不完整');
  }
  const size = directorySize(appDir);
  console.log(
    `[naps2] 已准备 NAPS2 ${NAPS2_VERSION}：${appDir}（${(size / 1024 / 1024).toFixed(1)} MB）`,
  );
  // 成功后再清理压缩包和临时目录；失败时保留压缩包便于重试。
  rmSync(zipPath, { force: true });
  rmSync(extractDir, { force: true, recursive: true });
} catch (error) {
  rmSync(extractDir, { force: true, recursive: true });
  throw error;
}
