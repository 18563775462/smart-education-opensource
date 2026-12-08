import { clipboard, desktopCapturer, dialog, shell } from 'electron';
import { mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import path from 'node:path';

import type { DesktopToolSpec } from '../../shared/ipc';

// 设备类能力按需加载：这些模块会拉起 child_process 与原生绑定，
// 只在真正调用扫描/打印/串口工具时才解析，避免拖慢客户端启动。
const loadScanner = () => import('../scanner.js');
const loadSerial = () => import('../serial.js');
const loadPrinter = () => import('../printer.js');
import { resolveWhitelistedPath } from './permissions';
import type { RegisteredTool, ToolHostContext } from './types';

const FS_READ_DEFAULT_BYTES = 2 * 1024 * 1024;
const FS_READ_MAX_BYTES = 4 * 1024 * 1024;
const FS_WRITE_MAX_BYTES = 4 * 1024 * 1024;
const FS_LIST_MAX_ENTRIES = 500;
const CLIPBOARD_MAX_CHARS = 200_000;
const CAPTURE_MAX_WIDTH = 1600;
const CAPTURE_JPEG_QUALITY = 85;
const SCAN_TIMEOUT_MS = 5 * 60 * 1000;
/** 剪贴板读取上限：超出部分截断，避免把整篇文档塞进模型上下文 */
const CLIPBOARD_READ_MAX_CHARS = 20_000;
/** 允许 Agent 打开的链接协议；file:/javascript: 等一律拒绝 */
const OPEN_URL_PROTOCOLS = new Set(['http:', 'https:', 'mailto:']);

function assertLive(signal: AbortSignal): void {
  if (signal.aborted) {
    throw new Error('本次工具调用已被取消');
  }
}

function requireString(args: Record<string, unknown>, key: string, maxLength: number): string {
  const value = args[key];
  if (typeof value !== 'string' || !value.trim()) {
    throw new Error(`缺少参数 ${key}`);
  }
  const text = value.trim();
  return text.slice(0, maxLength);
}

function optionalString(args: Record<string, unknown>, key: string, maxLength: number): string | undefined {
  const value = args[key];
  if (typeof value !== 'string' || !value.trim()) {
    return undefined;
  }
  return value.trim().slice(0, maxLength);
}

function readArgs(args: unknown): Record<string, unknown> {
  return args && typeof args === 'object' ? (args as Record<string, unknown>) : {};
}

function isLikelyBinary(buffer: Buffer): boolean {
  const probe = buffer.subarray(0, 8000);
  return probe.includes(0);
}

/**
 * 文件名清洗：与 ipc.ts 的 sanitizeDefaultPath 保持一致，
 * 去掉路径分隔符与控制字符，避免 Agent 传入 `../../x` 之类相对路径。
 */
function sanitizeFileName(value: string | undefined): string | undefined {
  if (!value) {
    return undefined;
  }
  const base = path
    .basename(value)
    // eslint-disable-next-line no-control-regex
    .replace(/[<>:"/\\|?*\u0000-\u001f]/g, '')
    .trim();
  return base || undefined;
}

/**
 * 另存为：路径完全由用户在系统原生对话框中选择，因此不受白名单限制。
 * 这是「让 Agent 把结果落到用户想要的位置」的唯一安全方式——
 * 比放开 fs.write 的白名单要安全得多。
 */
async function showSaveDialogForContent(
  content: string,
  defaultName: string | undefined,
): Promise<{ canceled: boolean; filePath?: string; bytes?: number }> {
  const parent = mainWindowProvider?.();
  const options: Electron.SaveDialogOptions = {
    defaultPath: sanitizeFileName(defaultName),
    title: '保存 Agent 生成的内容',
  };
  const result = parent
    ? await dialog.showSaveDialog(parent, options)
    : await dialog.showSaveDialog(options);
  if (result.canceled || !result.filePath) {
    return { canceled: true };
  }
  writeFileSync(result.filePath, content, 'utf8');
  return {
    bytes: Buffer.byteLength(content, 'utf8'),
    canceled: false,
    filePath: result.filePath,
  };
}

/** 由 registerBuiltinTools 注入，供另存为对话框定位父窗口 */
let mainWindowProvider: (() => Electron.BrowserWindow | null) | undefined;

/**
 * 首批端侧工具（P1）：全部运行在 Electron main 进程。
 * - 文件读写/list：限制在白名单目录内
 * - PROPOSE 级工具每次调用都需要用户授权
 * - screen.capture 先落盘再返回路径与 base64；OCR 由后端 ocr.py 在 P2 接入
 */
export function registerBuiltinTools(
  register: (spec: DesktopToolSpec, handler: RegisteredTool['handler']) => void,
  context: ToolHostContext,
): void {
  // 另存为对话框需要父窗口才能以模态方式弹出。
  mainWindowProvider = context.getMainWindow;
  register(
    {
      category: 'fs',
      code: 'fs.read',
      description: '读取白名单目录内文本/文件内容（超过大小限制时截断）',
      parameters: ['path', 'maxBytes'],
      risk: 'READ',
      timeoutMs: 15_000,
    },
    async (raw, { signal }) => {
      assertLive(signal);
      const args = readArgs(raw);
      const target = resolveWhitelistedPath(context.getWhitelist(), args.path);
      const info = statSync(target);
      if (!info.isFile()) {
        throw new Error('目标不是普通文件');
      }
      const requested = Number(args.maxBytes);
      const maxBytes = Number.isFinite(requested) && requested > 0
        ? Math.min(Math.round(requested), FS_READ_MAX_BYTES)
        : FS_READ_DEFAULT_BYTES;
      if (info.size > maxBytes) {
        throw new Error(
          `文件大小 ${info.size} 字节超过上限 ${maxBytes} 字节，请调大 maxBytes（上限 ${FS_READ_MAX_BYTES}）`,
        );
      }
      const buffer = readFileSync(target);
      const binary = isLikelyBinary(buffer);
      return {
        content: binary ? buffer.toString('base64') : buffer.toString('utf8'),
        encoding: binary ? 'base64' : 'utf8',
        path: target,
        size: info.size,
      };
    },
  );

  register(
    {
      category: 'fs',
      code: 'fs.write',
      description: '向白名单目录内写入（或追加）UTF-8 文本文件',
      parameters: ['path', 'content', 'append'],
      risk: 'PROPOSE',
      timeoutMs: 15_000,
    },
    async (raw, { signal }) => {
      assertLive(signal);
      const args = readArgs(raw);
      const target = resolveWhitelistedPath(context.getWhitelist(), args.path);
      const content = typeof args.content === 'string' ? args.content : '';
      if (Buffer.byteLength(content, 'utf8') > FS_WRITE_MAX_BYTES) {
        throw new Error(`写入内容超过 ${FS_WRITE_MAX_BYTES / 1024 / 1024}MB 上限`);
      }
      mkdirSync(path.dirname(target), { recursive: true });
      if (args.append === true) {
        writeFileSync(target, content, { encoding: 'utf8', flag: 'a' });
      } else {
        writeFileSync(target, content, 'utf8');
      }
      return { bytes: Buffer.byteLength(content, 'utf8'), path: target };
    },
  );

  register(
    {
      category: 'fs',
      code: 'fs.list',
      description: '列出白名单目录内的条目（目录优先，最多 500 项）',
      parameters: ['path'],
      risk: 'READ',
      timeoutMs: 15_000,
    },
    async (raw, { signal }) => {
      assertLive(signal);
      const args = readArgs(raw);
      const target = resolveWhitelistedPath(context.getWhitelist(), args.path);
      const entries = readdirSync(target, { withFileTypes: true })
        .slice(0, FS_LIST_MAX_ENTRIES)
        .map((entry) => {
          let size: number | undefined;
          if (entry.isFile()) {
            try {
              size = statSync(path.join(target, entry.name)).size;
            } catch {
              size = undefined;
            }
          }
          return { name: entry.name, size, type: entry.isDirectory() ? 'dir' : 'file' };
        });
      return { entries, path: target };
    },
  );

  register(
    {
      category: 'fs',
      code: 'fs.stat',
      description: '查询白名单目录内路径的存在性、类型、大小与修改时间',
      parameters: ['path'],
      risk: 'READ',
      timeoutMs: 10_000,
    },
    async (raw, { signal }) => {
      assertLive(signal);
      const args = readArgs(raw);
      const target = resolveWhitelistedPath(context.getWhitelist(), args.path);
      const info = statSync(target);
      return {
        exists: true,
        isDirectory: info.isDirectory(),
        isFile: info.isFile(),
        modifiedAt: info.mtime.toISOString(),
        path: target,
        size: info.size,
      };
    },
  );

  register(
    {
      category: 'fs',
      code: 'fs.open',
      description: '用系统默认应用打开白名单目录内的文件或文件夹（不启动任意程序）',
      parameters: ['path'],
      risk: 'PROPOSE',
      timeoutMs: 15_000,
    },
    async (raw, { signal }) => {
      assertLive(signal);
      const args = readArgs(raw);
      const target = resolveWhitelistedPath(context.getWhitelist(), args.path);
      // shell.openPath 只接受真实存在的路径，且由操作系统决定关联应用，
      // 不接受可执行参数，因此不会演变成任意程序启动入口。
      const error = await shell.openPath(target);
      if (error) {
        throw new Error(`打开失败：${error}`);
      }
      return { opened: true, path: target };
    },
  );

  register(
    {
      category: 'fs',
      code: 'fs.reveal',
      description: '在系统文件管理器中定位白名单目录内的文件',
      parameters: ['path'],
      risk: 'READ',
      timeoutMs: 10_000,
    },
    async (raw, { signal }) => {
      assertLive(signal);
      const args = readArgs(raw);
      const target = resolveWhitelistedPath(context.getWhitelist(), args.path);
      shell.showItemInFolder(target);
      return { path: target, revealed: true };
    },
  );

  register(
    {
      category: 'fs',
      code: 'fs.save_as',
      description:
        '弹出系统另存为对话框，把文本内容保存到用户亲自选择的位置；'
        + '路径由用户在原生对话框中确认，不受白名单限制',
      parameters: ['content', 'defaultName'],
      risk: 'PROPOSE',
      timeoutMs: 120_000,
    },
    async (raw, { signal }) => {
      assertLive(signal);
      const args = readArgs(raw);
      const content = typeof args.content === 'string' ? args.content : '';
      if (Buffer.byteLength(content, 'utf8') > FS_WRITE_MAX_BYTES) {
        throw new Error(`写入内容超过 ${FS_WRITE_MAX_BYTES / 1024 / 1024}MB 上限`);
      }
      const defaultName = optionalString(args, 'defaultName', 200);
      const result = await showSaveDialogForContent(content, defaultName);
      return result;
    },
  );

  register(
    {
      category: 'clipboard',
      code: 'clipboard.read',
      description:
        '读取系统剪贴板中的文本（超长时截断）；用于读取用户复制的题目、名单等片段',
      parameters: ['maxChars'],
      risk: 'READ',
      timeoutMs: 5_000,
    },
    async (raw, { signal }) => {
      assertLive(signal);
      const args = readArgs(raw);
      const requested = Number(args.maxChars);
      const maxChars =
        Number.isFinite(requested) && requested > 0
          ? Math.min(Math.round(requested), CLIPBOARD_READ_MAX_CHARS)
          : CLIPBOARD_READ_MAX_CHARS;
      const text = await clipboard.readText();
      const truncated = text.length > maxChars;
      return {
        chars: text.length,
        text: truncated ? text.slice(0, maxChars) : text,
        truncated,
      };
    },
  );

  register(
    {
      category: 'app',
      code: 'app.open_url',
      description: '用系统默认浏览器打开 http/https 链接（拒绝 file:、javascript: 等协议）',
      parameters: ['url'],
      risk: 'PROPOSE',
      timeoutMs: 15_000,
    },
    async (raw, { signal }) => {
      assertLive(signal);
      const text = requireString(readArgs(raw), 'url', 2048);
      let parsed: URL;
      try {
        parsed = new URL(text);
      } catch {
        throw new Error('链接格式不正确');
      }
      if (!OPEN_URL_PROTOCOLS.has(parsed.protocol)) {
        throw new Error(`仅支持 http/https/mailto 链接，收到：${parsed.protocol}`);
      }
      await shell.openExternal(parsed.toString());
      return { opened: true, url: parsed.toString() };
    },
  );

  register(
    {
      category: 'clipboard',
      code: 'clipboard.write',
      description: '把文本写入系统剪贴板',
      parameters: ['text'],
      risk: 'PROPOSE',
      timeoutMs: 5_000,
    },
    async (raw, { signal }) => {
      assertLive(signal);
      const text = requireString(readArgs(raw), 'text', CLIPBOARD_MAX_CHARS);
      clipboard.writeText(text);
      return { chars: text.length };
    },
  );

  register(
    {
      category: 'screen',
      code: 'screen.capture',
      description: '截取主屏画面，保存到本地存储并返回路径与 base64（OCR 由后端接入）',
      parameters: [],
      risk: 'PROPOSE',
      timeoutMs: 20_000,
    },
    async (_raw, { signal }) => {
      assertLive(signal);
      const sources = await desktopCapturer.getSources({
        thumbnailSize: { height: 1000, width: CAPTURE_MAX_WIDTH },
        types: ['screen'],
      });
      const primary = sources[0];
      if (!primary || primary.thumbnail.isEmpty()) {
        throw new Error('未能截取屏幕画面');
      }
      const data = primary.thumbnail.toJPEG(CAPTURE_JPEG_QUALITY);
      const directory = path.join(context.getStorageRoot(), 'tool-captures');
      mkdirSync(directory, { recursive: true });
      const fileName = `capture-${Date.now()}.jpg`;
      const target = path.join(directory, fileName);
      writeFileSync(target, data);
      return { dataBase64: data.toString('base64'), path: target, size: data.length };
    },
  );

  register(
    {
      category: 'scan',
      code: 'scan.document',
      description: '使用已连接扫描仪（NAPS2/SANE）扫描文档，返回 PDF/PNG base64',
      parameters: ['deviceId', 'dpi', 'source'],
      risk: 'PROPOSE',
      cancellable: true,
      timeoutMs: SCAN_TIMEOUT_MS,
    },
    async (raw, { signal }) => {
      assertLive(signal);
      const args = readArgs(raw);
      const deviceId = requireString(args, 'deviceId', 300);
      const dpi = typeof args.dpi === 'number' && Number.isFinite(args.dpi)
        ? Math.round(args.dpi)
        : undefined;
      const source = optionalString(args, 'source', 20);
      const { scanDocuments } = await loadScanner();
      return scanDocuments(
        {
          deviceId,
          dpi,
          source: source === 'adf' || source === 'duplex' || source === 'flatbed'
            ? source
            : 'auto',
        },
        signal,
      );
    },
  );

  register(
    {
      category: 'print',
      code: 'print.page',
      description: '打印 Agent 窗口当前页面（默认弹出系统打印对话框二次确认）',
      parameters: ['deviceName', 'silent'],
      risk: 'PROPOSE',
      timeoutMs: 90_000,
    },
    async (raw, { signal }) => {
      assertLive(signal);
      const window = context.getMainWindow();
      if (!window || window.isDestroyed()) {
        throw new Error('主窗口不可用，无法打印');
      }
      const args = readArgs(raw);
      const { printCurrentPage } = await loadPrinter();
      return printCurrentPage(window.webContents, {
        deviceName: optionalString(args, 'deviceName', 200),
        silent: args.silent === true,
      });
    },
  );

  register(
    {
      category: 'device',
      code: 'device.serial_list',
      description: '列出本机可用串口设备',
      parameters: [],
      risk: 'READ',
      timeoutMs: 15_000,
    },
    async (_raw, { signal }) => {
      assertLive(signal);
      const { listSerialPorts } = await loadSerial();
      return listSerialPorts();
    },
  );

  // scan.document 需要 deviceId，print.page 需要 deviceName；
  // 没有这两个枚举工具，Agent 无从得知参数取值，前两个工具实际不可用。
  register(
    {
      category: 'device',
      code: 'device.scanner_list',
      description: '列出本机可用扫描仪设备（供 scan.document 选择 deviceId）',
      parameters: [],
      risk: 'READ',
      timeoutMs: 30_000,
    },
    async (_raw, { signal }) => {
      assertLive(signal);
      const { listScannerDevices } = await loadScanner();
      return listScannerDevices();
    },
  );

  register(
    {
      category: 'device',
      code: 'device.printer_list',
      description: '列出本机可用打印机（供 print.page 选择 deviceName）',
      parameters: [],
      risk: 'READ',
      timeoutMs: 15_000,
    },
    async (_raw, { signal }) => {
      assertLive(signal);
      const window = context.getMainWindow();
      if (!window || window.isDestroyed()) {
        throw new Error('主窗口不可用，无法枚举打印机');
      }
      const { listPrinters } = await loadPrinter();
      return { printers: await listPrinters(window.webContents) };
    },
  );
}
