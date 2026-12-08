import { randomUUID } from 'node:crypto';

import type {
  DesktopToolInvokePayload,
  DesktopToolInvokeResult,
  DesktopToolListResult,
  DesktopToolSpec,
} from '../../shared/ipc';

import { ToolAuditLog, createPermissionRequest, type ToolAuditEntry } from './audit';
import {
  buildSummary,
  requestUserApproval,
} from './permissions';
import type { RegisteredTool, ToolHostContext } from './types';

const MAX_RESULT_BYTES = 8 * 1024 * 1024;
const MAX_ERROR_BYTES = 500;
const DEFAULT_TIMEOUT_MS = 60 * 1000;
/** PROPOSE 授权等待上限：应用内卡片 60 秒无响应自动拒绝 */
const PERMISSION_TIMEOUT_MS = 60 * 1000;

interface PendingCall {
  canceledByUser: boolean;
  controller: AbortController;
  startedAt: number;
  summary: string;
  timer: NodeJS.Timeout;
  tool: string;
}

/**
 * 端侧工具宿主：工具只能注册进白名单清单，调用统一走
 * 「校验 → 风险分级授权 → 审计 → 执行（超时/可取消）」管线。
 * 所有执行都在 Electron main 进程内完成。
 */
export class ToolHost {
  private readonly tools = new Map<string, RegisteredTool>();
  private readonly pending = new Map<string, PendingCall>();
  private readonly approvals = new Map<string, (approved: boolean) => void>();

  constructor(
    private readonly context: ToolHostContext,
    private readonly audit: ToolAuditLog,
  ) {}

  register(spec: DesktopToolSpec, handler: RegisteredTool['handler']): void {
    if (this.tools.has(spec.code)) {
      throw new Error(`工具已注册：${spec.code}`);
    }
    if (spec.risk !== 'READ' && spec.risk !== 'PROPOSE') {
      throw new Error(`工具风险级别非法：${spec.code}`);
    }
    this.tools.set(spec.code, { handler, spec });
  }

  listTools(): DesktopToolListResult {
    return {
      tools: [...this.tools.values()]
        .map((tool) => tool.spec)
        .sort((left, right) => left.code.localeCompare(right.code)),
      whitelist: this.context.getWhitelist(),
    };
  }

  hasTool(code: string): boolean {
    return this.tools.has(code);
  }

  async invoke(payload: unknown): Promise<DesktopToolInvokeResult> {
    const data = (payload ?? {}) as Partial<DesktopToolInvokePayload>;
    const callId =
      typeof data.callId === 'string' && data.callId.trim()
        ? data.callId.trim().slice(0, 64)
        : randomUUID();
    const startedAt = Date.now();
    const finish = (result: Omit<DesktopToolInvokeResult, 'callId' | 'durationMs'>) => ({
      callId,
      durationMs: Date.now() - startedAt,
      ...result,
    });

    const code = typeof data.tool === 'string' ? data.tool.trim() : '';
    const registered = this.tools.get(code);
    const args = data.args ?? {};
    const summary = buildSummary(code, args);
    if (!code || !registered) {
      this.audit.append({
        approved: null,
        callId,
        durationMs: Date.now() - startedAt,
        error: `未知工具：${code || '(空)'}`,
        ok: false,
        risk: 'PROPOSE',
        summary: `invoke(${code || '(空)'})`,
        tool: code || '(unknown)',
        ts: new Date().toISOString(),
      });
      return finish({ error: `未知工具：${code || '(空)'}`, ok: false });
    }
    if (this.pending.has(callId)) {
      this.audit.append({
        approved: null,
        callId,
        durationMs: Date.now() - startedAt,
        error: '同一 callId 的调用正在进行中',
        ok: false,
        risk: registered.spec.risk,
        summary,
        tool: registered.spec.code,
        ts: new Date().toISOString(),
      });
      return finish({ error: '同一 callId 的调用正在进行中', ok: false });
    }

    const { spec, handler } = registered;

    // PROPOSE 级：逐次授权；READ 级：直接放行但同样审计
    let approved: boolean | null = null;
    if (spec.risk === 'PROPOSE') {
      approved = await this.gate(callId, spec.code, summary);
      if (!approved) {
        this.audit.append({
          approved,
          callId,
          durationMs: Date.now() - startedAt,
          ok: false,
          risk: spec.risk,
          summary,
          tool: spec.code,
          ts: new Date().toISOString(),
        });
        return finish({ error: '用户拒绝了本次工具授权', ok: false });
      }
    }

    const controller = new AbortController();
    const timeoutMs = spec.timeoutMs ?? DEFAULT_TIMEOUT_MS;
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    const pendingCall: PendingCall = {
      canceledByUser: false,
      controller,
      startedAt,
      summary,
      timer,
      tool: spec.code,
    };
    this.pending.set(callId, pendingCall);

    let ok = false;
    let error: string | undefined;
    let canceled: boolean | undefined;
    let resultData: unknown;
    try {
      resultData = guardPayload(
        await handler(args, { callId, signal: controller.signal }),
      );
      ok = true;
    } catch (cause) {
      if (pendingCall.canceledByUser) {
        canceled = true;
        error = '用户已取消本次工具调用';
      } else {
        error = describeError(cause);
      }
    } finally {
      clearTimeout(timer);
      this.pending.delete(callId);
    }

    this.audit.append({
      approved,
      callId,
      durationMs: Date.now() - startedAt,
      error,
      ok,
      risk: spec.risk,
      summary,
      tool: spec.code,
      ts: new Date().toISOString(),
    } satisfies ToolAuditEntry);

    if (!ok) {
      return finish({ canceled, error, ok });
    }
    return finish({ data: resultData, ok });
  }

  cancel(callId: unknown): { canceled: boolean } {
    const key = typeof callId === 'string' ? callId.trim().slice(0, 64) : '';
    const call = key ? this.pending.get(key) : undefined;
    if (!call) {
      return { canceled: false };
    }
    call.canceledByUser = true;
    call.controller.abort();
    return { canceled: true };
  }

  /** renderer 端授权应答：应用内授权卡片（P3 起为主通道），先到先得 */
  resolvePermission(callId: unknown, approved: unknown): { resolved: boolean } {
    const key = typeof callId === 'string' ? callId.trim().slice(0, 64) : '';
    const resolve = key ? this.approvals.get(key) : undefined;
    if (!resolve) {
      return { resolved: false };
    }
    this.approvals.delete(key);
    resolve(approved === true);
    return { resolved: true };
  }

  /** 待授权调用数（诊断用） */
  get pendingCount(): number {
    return this.pending.size;
  }

  private async gate(callId: string, tool: string, summary: string): Promise<boolean> {
    const expiresAt = new Date(Date.now() + PERMISSION_TIMEOUT_MS).toISOString();
    const request = createPermissionRequest(callId, tool, 'PROPOSE', summary, expiresAt);
    const delivered = this.context.onPermissionRequest?.(request) ?? false;
    if (delivered) {
      return this.waitForApproval(callId, PERMISSION_TIMEOUT_MS);
    }
    // 兜底：renderer 不可达（窗口销毁/页面加载中）时退回系统对话框
    const outcome = await requestUserApproval(this.context.getMainWindow(), request);
    return outcome === 'approved';
  }

  /**
   * 应用内授权：等待 renderer 卡片应答，超时自动拒绝（含窗口被关闭等失联场景）。
   */
  private waitForApproval(callId: string, timeoutMs: number): Promise<boolean> {
    return new Promise((resolve) => {
      let settled = false;
      const finish = (approved: boolean) => {
        if (settled) {
          return;
        }
        settled = true;
        clearTimeout(timer);
        this.approvals.delete(callId);
        resolve(approved);
      };
      const timer = setTimeout(() => finish(false), timeoutMs);
      this.approvals.set(callId, finish);
    });
  }
}

function guardPayload(data: unknown): unknown {
  const json = JSON.stringify(data ?? null);
  if (json.length > MAX_RESULT_BYTES) {
    throw new Error(`工具返回数据超过 ${Math.floor(MAX_RESULT_BYTES / 1024 / 1024)}MB 上限`);
  }
  return data;
}

function describeError(error: unknown): string {
  const message = error instanceof Error ? error.message : String(error);
  return message.slice(0, MAX_ERROR_BYTES) || '工具执行失败';
}
