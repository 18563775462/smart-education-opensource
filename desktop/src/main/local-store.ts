import { safeStorage, shell } from 'electron';
import { createHash } from 'node:crypto';
import {
  cpSync,
  existsSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  renameSync,
  rmSync,
  statSync,
  writeFileSync,
} from 'node:fs';
import path from 'node:path';

import { nativeHashBuffer, nativeMemoryInfo } from './native';
import type {
  DesktopConversationCache,
  DesktopLocalAttachmentResult,
  DesktopReadFileResult,
  DesktopStorageInfo,
} from '../shared/ipc';

const CACHE_EXTENSION = '.cache';
const SAFE_HEADER = 'SAFE1\n';
const PLAIN_HEADER = 'PLAIN1\n';
const MAX_CACHE_BYTES = 8 * 1024 * 1024;
const MAX_LOCAL_FILE_BYTES = 20 * 1024 * 1024;

const UPLOAD_MIME_TYPES: Record<string, string> = {
  csv: 'text/csv',
  doc: 'application/msword',
  docx: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
  gif: 'image/gif',
  jpeg: 'image/jpeg',
  jpg: 'image/jpeg',
  md: 'text/markdown',
  pdf: 'application/pdf',
  png: 'image/png',
  ppt: 'application/vnd.ms-powerpoint',
  pptx: 'application/vnd.openxmlformats-officedocument.presentationml.presentation',
  txt: 'text/plain',
  webp: 'image/webp',
  xls: 'application/vnd.ms-excel',
  xlsx: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
};

/**
 * macOS 使用钥匙串、Windows 使用 DPAPI、Linux 使用系统密钥环。
 * Electron 无法安全加密时退回明文并在界面明确提示。
 */
function encryptionLabel(available: boolean): string {
  if (!available) {
    return '未加密（系统安全存储不可用）';
  }
  if (process.platform === 'darwin') {
    return 'macOS 钥匙串';
  }
  if (process.platform === 'win32') {
    return 'Windows DPAPI';
  }
  return 'Linux 系统密钥环';
}

async function encryptionAvailable(): Promise<boolean> {
  try {
    return await safeStorage.isAsyncEncryptionAvailable();
  } catch {
    return false;
  }
}

async function encryptPayload(
  json: string,
): Promise<{ data: Buffer; encrypted: boolean }> {
  if (await encryptionAvailable()) {
    try {
      const encrypted = await safeStorage.encryptStringAsync(json);
      return {
        data: Buffer.concat([
          Buffer.from(SAFE_HEADER),
          Buffer.from(encrypted.toString('base64')),
        ]),
        encrypted: true,
      };
    } catch {
      // 系统密钥串不可用时退回明文，至少保证对话仍可恢复
    }
  }
  return { data: Buffer.from(`${PLAIN_HEADER}${json}`), encrypted: false };
}

function conversationDir(root: string): string {
  return path.join(root, 'conversations');
}

function filesDir(root: string): string {
  return path.join(root, 'files');
}

function cacheFile(root: string, scopeKey: string): string {
  // scopeKey 由用户 + 租户组成，哈希后作为文件名，避免账号信息落盘。
  const digest = createHash('sha256').update(scopeKey).digest('hex').slice(0, 32);
  return path.join(conversationDir(root), `${digest}${CACHE_EXTENSION}`);
}

function assertInside(root: string, target: string): string {
  const resolvedRoot = path.resolve(root);
  const resolved = path.resolve(target);
  if (
    resolved !== resolvedRoot &&
    !resolved.startsWith(`${resolvedRoot}${path.sep}`)
  ) {
    throw new Error('文件路径不在本地存储目录内');
  }
  return resolved;
}

function sanitizeFileName(value: string): string {
  const base = path.basename(String(value || 'file'));
  const cleaned = base
    // eslint-disable-next-line no-control-regex
    .replaceAll(/[<>:"/\\|?*\u0000-\u001f]/g, '')
    .trim();
  if (!cleaned) {
    return 'file';
  }
  if (cleaned.length <= 80) {
    return cleaned;
  }
  const extension = path.extname(cleaned).slice(0, 12);
  return `${cleaned.slice(0, 80 - extension.length)}${extension}`;
}

function dayFolder(): string {
  const now = new Date();
  const month = String(now.getMonth() + 1).padStart(2, '0');
  const day = String(now.getDate()).padStart(2, '0');
  return `${now.getFullYear()}${month}${day}`;
}

function walkStats(
  dir: string,
  totals: { bytes: number; files: number },
): void {
  if (!existsSync(dir)) {
    return;
  }
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const target = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      walkStats(target, totals);
    } else if (entry.isFile()) {
      totals.files += 1;
      try {
        totals.bytes += statSync(target).size;
      } catch {
        // 单个文件读取失败不影响整体统计
      }
    }
  }
}

export async function storageInfo(root: string): Promise<DesktopStorageInfo> {
  const totals = { bytes: 0, files: 0 };
  walkStats(conversationDir(root), totals);
  walkStats(filesDir(root), totals);
  const available = await encryptionAvailable();
  return {
    bytes: totals.bytes,
    encrypted: available,
    encryption: encryptionLabel(available),
    encryptionAvailable: available,
    files: totals.files,
    path: path.resolve(root),
  };
}

export async function readConversationCache(root: string, scopeKey: string) {
  const file = cacheFile(root, scopeKey);
  if (!existsSync(file)) {
    return { cache: null, encrypted: false, path: file, size: 0 };
  }
  const raw = readFileSync(file);
  const text = raw.toString('utf8');
  let payload = '';
  let encrypted = false;
  try {
    if (text.startsWith(SAFE_HEADER)) {
      const decrypted = await safeStorage.decryptStringAsync(
        Buffer.from(text.slice(SAFE_HEADER.length), 'base64'),
      );
      payload = decrypted.result;
      encrypted = true;
      if (decrypted.shouldReEncrypt) {
        try {
          // 系统密钥已轮换，立即用新密钥重写缓存
          const rotated = await encryptPayload(payload);
          writeFileSync(file, rotated.data);
        } catch {
          // 重写失败不影响本次读取
        }
      }
    } else if (text.startsWith(PLAIN_HEADER)) {
      payload = text.slice(PLAIN_HEADER.length);
    } else {
      // 兼容历史版本直接写入的 JSON 文件
      payload = text;
    }
    const cache = JSON.parse(payload) as DesktopConversationCache;
    if (!cache || typeof cache !== 'object' || !Array.isArray(cache.conversations)) {
      return { cache: null, encrypted, path: file, size: raw.byteLength };
    }
    return { cache, encrypted, path: file, size: raw.byteLength };
  } catch {
    // 解密失败（系统密钥变化等）时按无缓存处理，云端记录不受影响
    return { cache: null, encrypted, path: file, size: raw.byteLength };
  }
}

export async function writeConversationCache(
  root: string,
  scopeKey: string,
  cache: DesktopConversationCache,
) {
  const json = JSON.stringify(cache);
  if (Buffer.byteLength(json, 'utf8') > MAX_CACHE_BYTES) {
    throw new Error('本地缓存超过 8MB 限制');
  }
  const target = cacheFile(root, scopeKey);
  mkdirSync(path.dirname(target), { recursive: true });
  const { data, encrypted } = await encryptPayload(json);
  writeFileSync(target, data);
  return { encrypted, path: target, size: data.byteLength };
}

export function clearConversationCache(root: string) {
  const dir = conversationDir(root);
  let removed = 0;
  if (existsSync(dir)) {
    for (const entry of readdirSync(dir)) {
      if (!entry.endsWith(CACHE_EXTENSION)) {
        continue;
      }
      rmSync(path.join(dir, entry), { force: true });
      removed += 1;
    }
  }
  return { removed };
}

export function saveLocalAttachment(
  root: string,
  payload: { attachmentId?: number; dataBase64: string; name: string },
): DesktopLocalAttachmentResult {
  const buffer = Buffer.from(String(payload.dataBase64 ?? ''), 'base64');
  if (!buffer.byteLength) {
    throw new Error('文件内容为空');
  }
  if (buffer.byteLength > MAX_LOCAL_FILE_BYTES) {
    throw new Error('文件超过 20MB 限制');
  }
  const safeName = sanitizeFileName(payload.name);
  const digest = (nativeHashBuffer(buffer) ?? createHash('sha256').update(buffer).digest('hex')).slice(0, 10);
  const dir = path.join(filesDir(root), dayFolder());
  mkdirSync(dir, { recursive: true });
  const target = path.join(dir, `${digest}-${safeName}`);
  if (!existsSync(target)) {
    writeFileSync(target, buffer);
  }
  return { path: target, size: buffer.byteLength };
}

export function deleteLocalAttachment(root: string, target: string) {
  const resolved = assertInside(filesDir(root), target);
  rmSync(resolved, { force: true });
  return { deleted: true };
}

export function revealLocalAttachment(root: string, target: string) {
  const resolved = assertInside(filesDir(root), target);
  if (!existsSync(resolved)) {
    throw new Error('本地文件已不存在');
  }
  shell.showItemInFolder(resolved);
  return { revealed: true };
}

export function openLocalAttachment(root: string, target: string) {
  const resolved = assertInside(filesDir(root), target);
  if (!existsSync(resolved)) {
    throw new Error('本地文件已不存在');
  }
  return shell.openPath(resolved).then((error) => {
    if (error) {
      throw new Error(error);
    }
    return { opened: true };
  });
}

export function readFileForUpload(target: string): DesktopReadFileResult {
  const resolved = path.resolve(String(target || ''));
  const extension = path.extname(resolved).slice(1).toLowerCase();
  const type = UPLOAD_MIME_TYPES[extension];
  if (!type) {
    throw new Error('不支持的文件类型');
  }
  if (!existsSync(resolved)) {
    throw new Error('文件不存在');
  }
  const stat = statSync(resolved);
  if (!stat.isFile()) {
    throw new Error('仅支持上传文件');
  }
  if (stat.size > MAX_LOCAL_FILE_BYTES) {
    throw new Error('文件超过 20MB 限制');
  }
  // 原生模块直接对已读入的 Buffer 计算摘要：不再额外分配副本，
  // 也不再走 JS 侧的流式哈希实现。
  const buffer = readFileSync(resolved);
  const digest = nativeHashBuffer(buffer);
  return {
    dataBase64: buffer.toString('base64'),
    name: path.basename(resolved),
    sha256: digest ?? createHash('sha256').update(buffer).digest('hex'),
    size: stat.size,
    type,
  };
}

function moveDirectory(from: string, to: string): void {
  if (!existsSync(from)) {
    return;
  }
  mkdirSync(to, { recursive: true });
  for (const entry of readdirSync(from)) {
    const source = path.join(from, entry);
    const target = path.join(to, entry);
    if (existsSync(target)) {
      continue;
    }
    try {
      renameSync(source, target);
    } catch {
      cpSync(source, target, { recursive: true });
      rmSync(source, { force: true, recursive: true });
    }
  }
}

/** 切换存储目录时迁移已有缓存与附件，避免用户数据“消失”。 */
export function migrateStorage(oldRoot: string, newRoot: string): void {
  if (path.resolve(oldRoot) === path.resolve(newRoot)) {
    return;
  }
  moveDirectory(conversationDir(oldRoot), conversationDir(newRoot));
  moveDirectory(filesDir(oldRoot), filesDir(newRoot));
}
