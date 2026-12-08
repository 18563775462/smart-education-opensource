import type { BrowserWindow } from 'electron';
import type { DesktopToolPermissionRequest } from '../../shared/ipc';

/** 单次工具调用的运行上下文 */
export interface ToolContext {
  callId: string;
  /** 超时与用户取消共用同一信号 */
  signal: AbortSignal;
}

export type ToolHandler = (
  args: unknown,
  ctx: ToolContext,
) => Promise<unknown> | unknown;

export interface RegisteredTool {
  handler: ToolHandler;
  spec: import('../../shared/ipc').DesktopToolSpec;
}

export interface ToolHostContext {
  /** 授权对话框的父窗口（主窗口） */
  getMainWindow: () => BrowserWindow | null;
  /** 文件类工具的白名单根目录（绝对路径，实时取值） */
  getWhitelist: () => string[];
  /** 本地加密存储根目录（截图等工具产物的默认落盘目录） */
  getStorageRoot: () => string;
  /**
   * 授权请求推送到 renderer（应用内授权卡片，P3）。
   * 返回是否已投递到可用窗口；未投递时宿主回退到系统对话框。
   */
  onPermissionRequest?: (request: DesktopToolPermissionRequest) => boolean | void;
}
