import { app } from 'electron';

import { ToolAuditLog } from './audit';
import { registerBuiltinTools } from './builtin';
import { normalizeWhitelistRoots } from './permissions';
import { ToolHost } from './registry';
import type { ToolHostContext } from './types';

export type { ToolHostContext } from './types';
export { ToolHost, normalizeWhitelistRoots };

/**
 * 创建端侧工具宿主：
 * 1. 注册首批内置工具（fs / clipboard / screen / scan / print / device）
 * 2. 审计日志写入 userData/logs/tool-audit.jsonl
 * 3. PROPOSE 级工具逐次授权、全部工具统一审计
 * 必须在 app ready 之后调用（registerIpcHandlers 时机）。
 */
export function createToolHost(context: ToolHostContext): ToolHost {
  const host = new ToolHost(context, new ToolAuditLog(app.getPath('logs')));
  registerBuiltinTools((spec, handler) => host.register(spec, handler), context);
  return host;
}
