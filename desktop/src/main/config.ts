import { app, shell } from 'electron';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import path from 'node:path';

import type { DesktopSettings, DesktopUpdateSettingsPayload } from '../shared/ipc';

export interface DesktopWindowState {
  height: number;
  maximized: boolean;
  width: number;
  x?: number;
  y?: number;
}

export interface DesktopConfig {
  closeToTray: boolean;
  launchAtLogin: boolean;
  quickInputShortcut: string;
  serverBase: string;
  /** 本地加密缓存与附件的自定义目录，为空时使用 userData/storage */
  storageDir?: string;
  windowState?: DesktopWindowState;
}

export const APP_TITLE = '智慧教育 Agent';
export const DEFAULT_SERVER_BASE = 'https://edu.example.com';

function defaultQuickInputShortcut(): string {
  return process.platform === 'darwin' ? 'Option+Space' : 'Alt+Space';
}

export function defaultConfig(serverBase = DEFAULT_SERVER_BASE): DesktopConfig {
  return {
    closeToTray: true,
    launchAtLogin: false,
    quickInputShortcut: defaultQuickInputShortcut(),
    serverBase,
  };
}

export function normalizeServerBase(value: string): string {
  const parsed = new URL(value.trim());
  if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
    throw new Error('服务器地址仅支持 http/https 协议');
  }
  if (!parsed.hostname) {
    throw new Error('服务器地址缺少主机名');
  }
  return parsed.toString().replace(/\/+$/, '');
}

export function configFilePath(): string {
  return path.join(app.getPath('userData'), 'desktop-config.json');
}

export function loadConfig(): DesktopConfig {
  const fallbackServer = normalizeServerBase(
    process.env.AGENT_DESKTOP_SERVER || DEFAULT_SERVER_BASE,
  );
  try {
    const raw = readFileSync(configFilePath(), 'utf8');
    const parsed = JSON.parse(raw) as Partial<DesktopConfig>;
    return {
      closeToTray: parsed.closeToTray !== false,
      launchAtLogin: parsed.launchAtLogin === true,
      quickInputShortcut:
        typeof parsed.quickInputShortcut === 'string' &&
        parsed.quickInputShortcut.trim()
          ? parsed.quickInputShortcut.trim()
          : defaultQuickInputShortcut(),
      serverBase: parsed.serverBase
        ? normalizeServerBase(parsed.serverBase)
        : fallbackServer,
      storageDir:
        typeof parsed.storageDir === 'string' && parsed.storageDir.trim()
          ? path.resolve(parsed.storageDir.trim())
          : undefined,
      windowState: parsed.windowState,
    };
  } catch {
    return defaultConfig(fallbackServer);
  }
}

export function saveConfig(config: DesktopConfig): void {
  const target = configFilePath();
  mkdirSync(path.dirname(target), { recursive: true });
  writeFileSync(target, `${JSON.stringify(config, null, 2)}\n`, 'utf8');
}

export function openConfigFile(): void {
  mkdirSync(path.dirname(configFilePath()), { recursive: true });
  void shell.openPath(configFilePath());
}

export function storageRoot(config: DesktopConfig): string {
  return config.storageDir
    ? path.resolve(config.storageDir)
    : path.join(app.getPath('userData'), 'storage');
}

export function readSettings(config: DesktopConfig): DesktopSettings {
  return {
    closeToTray: config.closeToTray,
    launchAtLogin: config.launchAtLogin,
    quickInputShortcut: config.quickInputShortcut,
    serverBase: config.serverBase,
  };
}

export function applySettings(
  config: DesktopConfig,
  payload: DesktopUpdateSettingsPayload,
): DesktopConfig {
  const next = { ...config };
  if (typeof payload.closeToTray === 'boolean') {
    next.closeToTray = payload.closeToTray;
  }
  if (typeof payload.launchAtLogin === 'boolean') {
    next.launchAtLogin = payload.launchAtLogin;
  }
  if (typeof payload.quickInputShortcut === 'string') {
    const shortcut = payload.quickInputShortcut.trim();
    if (shortcut.length > 100) {
      throw new Error('快捷键格式不正确');
    }
    if (shortcut) {
      next.quickInputShortcut = shortcut;
    }
  }
  return next;
}
