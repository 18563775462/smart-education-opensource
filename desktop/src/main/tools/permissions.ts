import { dialog } from 'electron';
import type { BrowserWindow } from 'electron';
import { existsSync, realpathSync, statSync } from 'node:fs';
import path from 'node:path';

import type { DesktopToolPermissionRequest } from '../../shared/ipc';

const MAX_SUMMARY_BYTES = 600;

export type ApprovalOutcome = 'approved' | 'denied' | 'unavailable';

/**
 * 取文件类工具可访问的白名单根目录。要求目录存在；不存在时跳过。
 */
export function normalizeWhitelistRoots(roots: string[]): string[] {
  const seen = new Set<string>();
  const result: string[] = [];
  for (const root of roots) {
    if (!root) {
      continue;
    }
    const resolved = path.resolve(root);
    if (seen.has(resolved) || !existsSync(resolved) || !statSync(resolved).isDirectory()) {
      continue;
    }
    seen.add(resolved);
    result.push(resolved);
  }
  return result;
}

/**
 * 把请求路径解析到白名单内，防御 `..`、绝对路径穿越与符号链接逃逸。
 * 未命中白名单时抛错，绝不返回白名单外路径。
 */
export function resolveWhitelistedPath(roots: string[], requested: unknown): string {
  if (typeof requested !== 'string' || !requested.trim()) {
    throw new Error('缺少文件路径参数');
  }
  if (requested.length > 1024) {
    throw new Error('文件路径过长');
  }
  const allowed = normalizeWhitelistRoots(roots);
  if (!allowed.length) {
    throw new Error('当前没有可用的白名单目录');
  }
  const raw = path.resolve(requested.trim());
  for (const root of allowed) {
    const canonicalRoot = canonicalize(root);
    const candidate = canonicalizeWithin(canonicalRoot, raw);
    if (candidate && isWithin(canonicalRoot, candidate)) {
      return candidate;
    }
  }
  throw new Error(`路径不在白名单目录内，仅允许访问：${allowed.join('、')}`);
}

function isWithin(root: string, target: string): boolean {
  const rel = path.relative(root, target);
  return !path.isAbsolute(rel) && !rel.startsWith('..');
}

/** root 自身做 realpath，消除 root 级别的符号链接 */
function canonicalize(root: string): string {
  try {
    return realpathSync(root);
  } catch {
    return path.resolve(root);
  }
}

/**
 * 对 target 已存在的最深祖先做 realpath，再把剩余片段拼回去，
 * 使得「白名单目录内的符号链接指向外部」这类逃逸被拒（realpath 落在白名单外）。
 */
function canonicalizeWithin(canonicalRoot: string, target: string): string | undefined {
  const rel = path.relative(canonicalRoot, target);
  if (path.isAbsolute(rel) || rel.startsWith('..')) {
    return undefined;
  }
  let existing = target;
  const rest: string[] = [];
  for (;;) {
    if (existsSync(existing)) {
      try {
        const real = realpathSync(existing);
        return rest.length ? path.join(real, ...rest) : real;
      } catch {
        return undefined;
      }
    }
    const parent = path.dirname(existing);
    if (parent === existing) {
      return undefined;
    }
    rest.unshift(path.basename(existing));
    existing = parent;
  }
}

/**
 * 生成授权请求摘要：简述参数内容，供对话框与审计日志使用。
 */
export function buildSummary(tool: string, args: unknown): string {
  let detail = '';
  if (args && typeof args === 'object') {
    const entries = Object.entries(args as Record<string, unknown>)
      .filter(([, value]) => value !== undefined && value !== '')
      .map(([key, value]) => `${key}=${summarizeValue(value)}`);
    detail = entries.join(', ');
  }
  const text = detail ? `${tool}(${detail})` : `${tool}()`;
  return text.length > MAX_SUMMARY_BYTES
    ? `${text.slice(0, MAX_SUMMARY_BYTES)}…`
    : text;
}

function summarizeValue(value: unknown): string {
  if (typeof value === 'string') {
    return value.length > 120 ? `${value.slice(0, 120)}…(${value.length} 字)` : JSON.stringify(value);
  }
  if (typeof value === 'number' || typeof value === 'boolean' || value == null) {
    return String(value);
  }
  const text = JSON.stringify(value) ?? '';
  return text.length > 80 ? `${text.slice(0, 80)}…` : text;
}

/**
 * 每次调用（PROPOSE 级）弹出系统级确认对话框，用户显式同意才放行。
 */
export async function requestUserApproval(
  parent: BrowserWindow | null,
  request: DesktopToolPermissionRequest,
): Promise<ApprovalOutcome> {
  const options = {
    type: 'question' as const,
    buttons: ['允许', '拒绝'],
    cancelId: 1,
    defaultId: 1,
    detail: request.summary,
    message: `Agent 请求执行工具：${request.tool}（需授权）`,
    noLink: true,
  };
  try {
    const alive = parent && !parent.isDestroyed();
    const { response } = alive
      ? await dialog.showMessageBox(parent, options)
      : await dialog.showMessageBox(options);
    return response === 0 ? 'approved' : 'denied';
  } catch {
    return 'unavailable';
  }
}
