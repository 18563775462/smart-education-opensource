import { execFile } from 'node:child_process';
import {
  existsSync,
  mkdtempSync,
  readFileSync,
  readdirSync,
  rmSync,
  statSync,
} from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { promisify } from 'node:util';

import type {
  DesktopScanFile,
  DesktopScanOptions,
  DesktopScanResult,
  DesktopScanSource,
  DesktopScannerDevice,
  DesktopScannerStatus,
} from '../shared/ipc';

const execFileAsync = promisify(execFile);

const SCAN_TIMEOUT_MS = 5 * 60 * 1000;
const LIST_TIMEOUT_MS = 30 * 1000;
const MAX_SCAN_DPI = 600;
const MIN_SCAN_DPI = 75;
const DEFAULT_SCAN_DPI = 300;
const MAX_SCAN_FILES = 5;
const MAX_SCAN_FILE_BYTES = 10 * 1024 * 1024;
const MAX_COMMAND_OUTPUT = 4 * 1024 * 1024;

const NAPS2_DEVICE_PREFIX = 'naps2.';
const SANE_DEVICE_PREFIX = 'sane.';

interface Naps2Backend {
  baseArgs: string[];
  command: string;
  drivers: string[];
  kind: 'naps2';
}

interface SaneBackend {
  command: string;
  kind: 'sane';
}

type ScannerBackend = Naps2Backend | SaneBackend;

interface ScanOutput {
  files: DesktopScanFile[];
  warnings: string[];
}

let scanning = false;

function executableOnPath(name: string): string | undefined {
  const searchPath = process.env.PATH ?? '';
  const extensions =
    process.platform === 'win32'
      ? (process.env.PATHEXT ?? '.EXE;.CMD;.BAT').split(';')
      : [''];
  for (const directory of searchPath.split(path.delimiter)) {
    if (!directory) {
      continue;
    }
    for (const extension of extensions) {
      const candidate = path.join(directory, `${name}${extension}`);
      if (existsSync(candidate)) {
        return candidate;
      }
    }
  }
  return undefined;
}

function firstExisting(candidates: Array<string | undefined>): string | undefined {
  return candidates.find(
    (candidate): candidate is string => Boolean(candidate) && existsSync(candidate!),
  );
}

function naps2Drivers(): string[] {
  if (process.platform === 'darwin') {
    return ['apple'];
  }
  if (process.platform === 'win32') {
    return ['wia', 'twain'];
  }
  return ['sane'];
}

function bundledNaps2Command(): string | undefined {
  if (process.platform !== 'win32') {
    return undefined;
  }
  const resourcesPath = (process as NodeJS.Process & { resourcesPath?: string })
    .resourcesPath;
  return firstExisting([
    resourcesPath
      ? path.join(resourcesPath, 'naps2', 'NAPS2.Console.exe')
      : undefined,
    path.join(
      process.cwd(),
      'vendor',
      'naps2',
      'App',
      'NAPS2.Console.exe',
    ),
  ]);
}

function resolveNaps2Backend(): Naps2Backend | undefined {
  const candidates: Array<{ baseArgs: string[]; command?: string }> = [];
  const bundled = bundledNaps2Command();
  if (bundled) {
    // 安装包内置便携版优先，保证安装后即可扫描，不依赖用户另行安装 NAPS2。
    candidates.push({ baseArgs: [], command: bundled });
  }
  const configured = process.env.EDU_NAPS2_PATH?.trim();
  if (configured) {
    const lower = path.basename(configured).toLowerCase();
    candidates.push({
      baseArgs:
        process.platform === 'linux' && !lower.includes('console')
          ? ['console']
          : [],
      command: configured,
    });
  }
  if (process.platform === 'darwin') {
    candidates.push(
      {
        baseArgs: [],
        command: '/Applications/NAPS2.app/Contents/MacOS/NAPS2 console',
      },
      {
        baseArgs: [],
        command: '/Applications/NAPS2.app/Contents/MacOS/NAPS2.Console',
      },
      { baseArgs: [], command: executableOnPath('NAPS2 console') },
    );
  } else if (process.platform === 'win32') {
    const localAppData = process.env.LOCALAPPDATA;
    const programFiles = process.env.ProgramFiles;
    const programFilesX86 = process.env['ProgramFiles(x86)'];
    candidates.push(
      {
        baseArgs: [],
        command: programFiles
          ? path.join(programFiles, 'NAPS2', 'NAPS2.Console.exe')
          : undefined,
      },
      {
        baseArgs: [],
        command: programFilesX86
          ? path.join(programFilesX86, 'NAPS2', 'NAPS2.Console.exe')
          : undefined,
      },
      {
        baseArgs: [],
        command: localAppData
          ? path.join(localAppData, 'Programs', 'NAPS2', 'NAPS2.Console.exe')
          : undefined,
      },
      { baseArgs: [], command: executableOnPath('NAPS2.Console.exe') },
      { baseArgs: [], command: executableOnPath('naps2.console') },
    );
  } else {
    candidates.push({ baseArgs: ['console'], command: executableOnPath('naps2') });
  }

  const found = candidates.find(
    (candidate) => candidate.command && existsSync(candidate.command),
  );
  if (!found?.command) {
    return undefined;
  }
  return {
    baseArgs: found.baseArgs,
    command: found.command,
    drivers: naps2Drivers(),
    kind: 'naps2',
  };
}

function resolveSaneBackend(): SaneBackend | undefined {
  const command = firstExisting([
    process.env.EDU_SCANIMAGE_PATH?.trim(),
    executableOnPath('scanimage'),
    '/opt/homebrew/bin/scanimage',
    '/usr/local/bin/scanimage',
    '/usr/bin/scanimage',
  ]);
  return command ? { command, kind: 'sane' } : undefined;
}

function resolveBackend(): ScannerBackend | undefined {
  // NAPS2 同时覆盖 Windows WIA/TWAIN、macOS Apple 与 Linux SANE，优先使用。
  return resolveNaps2Backend() ?? resolveSaneBackend();
}

function backendHint(): string {
  if (process.platform === 'win32') {
    return '未找到扫描组件。请安装 NAPS2（支持 WIA/TWAIN）后重试。';
  }
  if (process.platform === 'darwin') {
    return '未找到扫描组件。请安装 NAPS2（支持 Apple 图像捕捉）或执行 brew install sane-backends 后重试。';
  }
  return '未找到扫描组件。请安装 SANE（scanimage）或 NAPS2 后重试。';
}

function encodeDeviceId(prefix: string, value: string): string {
  return `${prefix}${Buffer.from(value, 'utf8').toString('base64url')}`;
}

function decodeDeviceId(prefix: string, value: string): string | undefined {
  if (!value.startsWith(prefix)) {
    return undefined;
  }
  try {
    const decoded = Buffer.from(value.slice(prefix.length), 'base64url').toString(
      'utf8',
    );
    return decoded || undefined;
  } catch {
    return undefined;
  }
}

function describeError(error: unknown): string {
  if (!error || typeof error !== 'object') {
    return String(error);
  }
  const value = error as {
    code?: string;
    killed?: boolean;
    message?: string;
    stderr?: Buffer | string;
  };
  if (value.code === 'ENOENT') {
    return '未找到扫描组件，请确认已安装对应驱动';
  }
  if (value.killed) {
    return '扫描超时，请检查扫描仪是否卡纸或离线';
  }
  const stderr =
    typeof value.stderr === 'string'
      ? value.stderr
      : value.stderr?.toString('utf8');
  const message = (stderr || value.message || '').trim();
  return message ? message.slice(0, 300) : '扫描失败，请检查扫描仪连接';
}

async function listNaps2Devices(
  backend: Naps2Backend,
): Promise<DesktopScannerDevice[]> {
  const devices = new Map<string, DesktopScannerDevice>();
  const ignored =
    /^(available devices?:?|no devices? found\.?|listing devices?\.{0,3}|devices?:?)$/i;
  for (const driver of backend.drivers) {
    try {
      const { stdout } = await execFileAsync(
        backend.command,
        [...backend.baseArgs, '--listdevices', '--driver', driver],
        {
          maxBuffer: MAX_COMMAND_OUTPUT,
          timeout: LIST_TIMEOUT_MS,
          windowsHide: true,
        },
      );
      for (const line of stdout.split(/\r?\n/)) {
        const name = line.trim();
        if (!name || ignored.test(name) || name.length > 200) {
          continue;
        }
        devices.set(`${driver}:${name}`, {
          backend: 'naps2',
          driver,
          id: encodeDeviceId(NAPS2_DEVICE_PREFIX, `${driver}|${name}`),
          name,
        });
      }
    } catch {
      // 部分平台不支持某个驱动，继续尝试其它驱动。
    }
  }
  return [...devices.values()];
}

async function listSaneDevices(
  backend: SaneBackend,
): Promise<DesktopScannerDevice[]> {
  const { stdout } = await execFileAsync(backend.command, ['-L'], {
    maxBuffer: MAX_COMMAND_OUTPUT,
    timeout: LIST_TIMEOUT_MS,
    windowsHide: true,
  });
  const devices: DesktopScannerDevice[] = [];
  for (const line of stdout.split(/\r?\n/)) {
    const match = line.match(/^device\s+[`']([^`']+)[`']\s+is\s+a\s+(.+)$/);
    if (!match) {
      continue;
    }
    const deviceName = match[1]!.trim();
    const description = match[2]!.trim();
    if (!deviceName) {
      continue;
    }
    devices.push({
      backend: 'sane',
      driver: 'sane',
      id: encodeDeviceId(SANE_DEVICE_PREFIX, deviceName),
      name: description || deviceName,
    });
  }
  return devices;
}

export async function listScannerDevices(): Promise<DesktopScannerStatus> {
  const backend = resolveBackend();
  if (!backend) {
    return {
      available: false,
      backend: 'none',
      devices: [],
      hint: backendHint(),
    };
  }
  try {
    const devices =
      backend.kind === 'naps2'
        ? await listNaps2Devices(backend)
        : await listSaneDevices(backend);
    return {
      available: true,
      backend: backend.kind,
      devices,
      hint: devices.length ? undefined : backendHint(),
    };
  } catch (error) {
    return {
      available: true,
      backend: backend.kind,
      devices: [],
      error: describeError(error),
      hint: backendHint(),
    };
  }
}

function normalizeSource(value: unknown): DesktopScanSource {
  return value === 'flatbed' || value === 'adf' || value === 'duplex'
    ? value
    : 'auto';
}

function normalizeDpi(value: unknown): number {
  const parsed =
    typeof value === 'number' && Number.isFinite(value)
      ? Math.round(value)
      : DEFAULT_SCAN_DPI;
  return Math.min(MAX_SCAN_DPI, Math.max(MIN_SCAN_DPI, parsed));
}

function mimeTypeFor(fileName: string): string {
  const extension = path.extname(fileName).toLowerCase();
  if (extension === '.pdf') {
    return 'application/pdf';
  }
  if (extension === '.jpg' || extension === '.jpeg') {
    return 'image/jpeg';
  }
  return 'image/png';
}

function readScannedFiles(directory: string): DesktopScanFile[] {
  const allowed = new Set(['.jpg', '.jpeg', '.pdf', '.png']);
  const fileNames = readdirSync(directory)
    .filter((name) => allowed.has(path.extname(name).toLowerCase()))
    .sort((left, right) => left.localeCompare(right, 'en'));
  const files: DesktopScanFile[] = [];
  for (const name of fileNames.slice(0, MAX_SCAN_FILES)) {
    const fullPath = path.join(directory, name);
    const info = statSync(fullPath);
    if (!info.isFile() || info.size === 0) {
      continue;
    }
    if (info.size > MAX_SCAN_FILE_BYTES) {
      throw new Error(
        `扫描页 ${name} 超过 ${MAX_SCAN_FILE_BYTES / 1024 / 1024} MB，请降低分辨率后重试`,
      );
    }
    files.push({
      dataBase64: readFileSync(fullPath).toString('base64'),
      mimeType: mimeTypeFor(name),
      name,
      size: info.size,
    });
  }
  return files;
}

function naps2Source(source: DesktopScanSource): string | undefined {
  if (source === 'flatbed') {
    return 'glass';
  }
  if (source === 'adf') {
    return 'feeder';
  }
  if (source === 'duplex') {
    return 'duplex';
  }
  return undefined;
}

function saneSource(source: DesktopScanSource): string | undefined {
  if (source === 'flatbed') {
    return 'Flatbed';
  }
  if (source === 'adf') {
    return 'ADF';
  }
  if (source === 'duplex') {
    return 'ADF Duplex';
  }
  return undefined;
}

async function scanWithNaps2(
  backend: Naps2Backend,
  options: { deviceId: string; dpi: number; source: DesktopScanSource },
  signal?: AbortSignal,
): Promise<ScanOutput> {
  const decoded = decodeDeviceId(NAPS2_DEVICE_PREFIX, options.deviceId);
  if (!decoded) {
    throw new Error('扫描仪标识无效，请重新检测设备');
  }
  const separator = decoded.indexOf('|');
  const driver = separator > 0 ? decoded.slice(0, separator) : '';
  const deviceName = separator > 0 ? decoded.slice(separator + 1) : '';
  if (!backend.drivers.includes(driver) || !deviceName) {
    throw new Error('扫描仪驱动无效，请重新检测设备');
  }

  const directory = mkdtempSync(path.join(tmpdir(), 'edu-scan-'));
  const output = path.join(directory, 'scan.pdf');
  const args = [
    ...backend.baseArgs,
    '-o',
    output,
    '--noprofile',
    '--driver',
    driver,
    '--device',
    deviceName,
    '--pagesize',
    'a4',
    '--dpi',
    String(options.dpi),
    '--bitdepth',
    'color',
  ];
  const source = naps2Source(options.source);
  if (source) {
    args.push('--source', source);
  }

  try {
    try {
      await execFileAsync(backend.command, args, {
        maxBuffer: MAX_COMMAND_OUTPUT,
        signal,
        timeout: SCAN_TIMEOUT_MS,
        windowsHide: true,
      });
    } catch (error) {
      const files = readScannedFiles(directory);
      if (!files.length) {
        throw error;
      }
      return { files, warnings: [describeError(error)] };
    }
    return { files: readScannedFiles(directory), warnings: [] };
  } finally {
    rmSync(directory, { force: true, recursive: true });
  }
}

async function scanWithSane(
  backend: SaneBackend,
  options: { deviceId: string; dpi: number; source: DesktopScanSource },
  signal?: AbortSignal,
): Promise<ScanOutput> {
  const deviceName = decodeDeviceId(SANE_DEVICE_PREFIX, options.deviceId);
  if (!deviceName) {
    throw new Error('扫描仪标识无效，请重新检测设备');
  }

  const directory = mkdtempSync(path.join(tmpdir(), 'edu-scan-'));
  const maxPages =
    options.source === 'adf' || options.source === 'duplex'
      ? MAX_SCAN_FILES
      : 1;
  const args = [
    '--device-name',
    deviceName,
    '--format=png',
    '--resolution',
    String(options.dpi),
    `--batch=${path.join(directory, 'scan-%03d.png')}`,
    `--batch-count=${maxPages}`,
  ];
  const source = saneSource(options.source);
  if (source) {
    args.push('--source', source);
  }

  try {
    try {
      await execFileAsync(backend.command, args, {
        maxBuffer: MAX_COMMAND_OUTPUT,
        signal,
        timeout: SCAN_TIMEOUT_MS,
        windowsHide: true,
      });
    } catch (error) {
      const files = readScannedFiles(directory);
      if (!files.length) {
        throw error;
      }
      return { files, warnings: [describeError(error)] };
    }
    return { files: readScannedFiles(directory), warnings: [] };
  } finally {
    rmSync(directory, { force: true, recursive: true });
  }
}

export async function scanDocuments(
  options: DesktopScanOptions,
  signal?: AbortSignal,
): Promise<DesktopScanResult> {
  const deviceId = typeof options?.deviceId === 'string' ? options.deviceId : '';
  if (!deviceId) {
    throw new Error('请选择扫描仪');
  }
  if (scanning) {
    throw new Error('扫描仪正在工作，请等待当前扫描完成');
  }
  const backend = resolveBackend();
  if (!backend) {
    throw new Error(backendHint());
  }
  const normalized = {
    deviceId,
    dpi: normalizeDpi(options.dpi),
    source: normalizeSource(options.source),
  };

  scanning = true;
  try {
    const output =
      backend.kind === 'naps2'
        ? await scanWithNaps2(backend, normalized, signal)
        : await scanWithSane(backend, normalized, signal);
    if (!output.files.length) {
      throw new Error('未扫描到页面，请检查原稿是否放好、进纸器是否有纸');
    }
    const rawDevice = decodeDeviceId(
      backend.kind === 'naps2' ? NAPS2_DEVICE_PREFIX : SANE_DEVICE_PREFIX,
      deviceId,
    );
    const deviceName =
      backend.kind === 'naps2' && rawDevice
        ? rawDevice.slice(rawDevice.indexOf('|') + 1)
        : (rawDevice ?? '扫描仪');
    return {
      deviceName,
      files: output.files,
      warnings: output.warnings,
    };
  } catch (error) {
    throw new Error(describeError(error));
  } finally {
    scanning = false;
  }
}
