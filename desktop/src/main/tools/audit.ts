import { appendFileSync, mkdirSync } from 'node:fs';
import path from 'node:path';

import type { DesktopToolPermissionRequest } from '../../shared/ipc';

export interface ToolAuditEntry {
  ts: string;
  callId: string;
  tool: string;
  risk: string;
  summary: string;
  /** true=用户同意；false=用户拒绝；null=READ 级无需授权 */
  approved: boolean | null;
  ok: boolean;
  error?: string;
  canceled?: boolean;
  durationMs: number;
}

/**
 * 工具调用审计日志（JSONL，按行追加）。审计失败不影响工具执行本身。
 */
export class ToolAuditLog {
  private readonly dir: string;

  constructor(dir: string) {
    this.dir = dir;
  }

  append(entry: ToolAuditEntry): void {
    try {
      mkdirSync(this.dir, { recursive: true });
      appendFileSync(
        path.join(this.dir, 'tool-audit.jsonl'),
        `${JSON.stringify(entry)}\n`,
        'utf8',
      );
    } catch {
      // 审计写入失败不应阻塞工具调用
    }
  }
}

export function createPermissionRequest(
  callId: string,
  tool: string,
  risk: 'PROPOSE' | 'READ',
  summary: string,
  expiresAt?: string,
): DesktopToolPermissionRequest {
  return expiresAt
    ? { callId, expiresAt, risk, summary, tool }
    : { callId, risk, summary, tool };
}
