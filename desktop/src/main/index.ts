import { app, BrowserWindow, globalShortcut } from 'electron';

import { IPC_CHANNELS, type DesktopSettings, type DesktopUpdateSettingsPayload } from '../shared/ipc';
import type { AgentLink } from './agent-link';
import {
  applySettings,
  defaultConfig,
  loadConfig,
  openConfigFile,
  readSettings,
  saveConfig,
  storageRoot,
  type DesktopConfig,
} from './config';
import { registerDeepLinks } from './deep-links';
import { registerIpcHandlers } from './ipc';
import { applyLaunchAtLogin, buildApplicationMenu, registerShortcuts } from './menu';
import { createRenderer, registerRendererScheme } from './renderer';
import { createSecurity } from './security';
import { applyStartupOptimizations } from './startup';
import { markStartup } from './startup-profile';
import { applyDockIcon, createTrayController } from './tray';
import { createUpdateClient } from './update-client';
import { createWindows } from './windows';

applyStartupOptimizations();
markStartup('module-loaded');
registerRendererScheme();

const APP_USER_MODEL_ID = 'com.example.education.agent';
let agentLink: AgentLink | undefined;
let config = defaultConfig();

function saveSettings(next: DesktopConfig): void {
  config = next;
  saveConfig(next);
}

const getConfig = () => config;
const getServerBase = () => config.serverBase;
const captureAgentLinkCredentials = (headers: Headers | Record<string, string>) => {
  agentLink?.captureCredentials(headers);
};
const renderer = createRenderer(getServerBase, captureAgentLinkCredentials);
const windows = createWindows({
  getConfig,
  renderer,
  saveWindowState: (windowState) => saveSettings({ ...config, windowState }),
  hasTray: () => tray.hasTray(),
  resetUnread: () => tray.resetUnread(),
});
const updates = createUpdateClient(getServerBase, windows.showMainWindow, (status) => {
  const settings = windows.settingsWindow;
  if (settings && !settings.isDestroyed()) {
    settings.webContents.send(IPC_CHANNELS.updateStatus, status);
  }
});
const { checkForUpdates } = updates;
const tray = createTrayController({
  getConfig,
  windows,
  updateSettings,
  checkForUpdates,
  openConfigFile,
  quitApp: () => app.quit(),
});
const security = createSecurity({ getServerBase, captureAgentLinkCredentials, renderer, windows });

function updateSettings(payload: DesktopUpdateSettingsPayload): DesktopSettings {
  const next = applySettings(config, payload);
  const launchChanged = next.launchAtLogin !== config.launchAtLogin;
  const shortcutChanged = next.quickInputShortcut !== config.quickInputShortcut;
  saveSettings(next);
  if (launchChanged) {
    applyLaunchAtLogin(next.launchAtLogin);
  }
  if (shortcutChanged) {
    registerShortcuts(next.quickInputShortcut, windows.toggleMainWindow, windows.toggleQuickInputWindow);
  }
  tray.refreshTrayMenu();
  return readSettings(config);
}

function configureLaunch(): void {
  applyLaunchAtLogin(config.launchAtLogin);
  registerShortcuts(config.quickInputShortcut, windows.toggleMainWindow, windows.toggleQuickInputWindow);
}

const hasSingleInstanceLock = app.requestSingleInstanceLock();

if (!hasSingleInstanceLock) {
  app.quit();
} else {
  app.setAppUserModelId(APP_USER_MODEL_ID);
  const deliverStartupLinks = registerDeepLinks(windows);

  app.whenReady().then(() => {
    markStartup('app-ready');
    config = loadConfig();
    markStartup('config-loaded');
    applyDockIcon();
    // 会话级处理器很轻，但 registerIpcHandlers 会构建工具宿主与云端链路对象；
    // 权限处理器首次访问 session 时会触发系统权限查询（macOS 上约 50ms），
    // 因此只把最必要的部分放在窗口创建之前，其余挪到首屏之后。
    security.installCorsHeaders();
    markStartup('cors');
    security.installRequestHeadersHandler();
    markStartup('request-headers');
    // IPC 必须早于窗口创建：preload 会在页面加载早期同步读取运行时配置。
    agentLink = registerIpcHandlers({
      windows,
      renderer,
      security,
      updates,
      currentSettings: () => readSettings(config),
      updateSettings,
      getConfig,
      saveSettings,
      storageRoot: () => storageRoot(config),
      refreshTrayMenu: tray.refreshTrayMenu,
      addUnread: tray.addUnread,
    });
    markStartup('ipc');
    renderer.registerLocalRendererProtocol();
    markStartup('protocol');

    const quickInputOnStart = process.argv.includes('--quick-input');
    const settingsOnStart = process.argv.includes('--settings');

    // 托盘图标是「关闭窗口后驻留」和静默启动的前提，必须同步就绪；
    // 但应用菜单和全局快捷键不影响首屏，推迟到窗口开始加载之后执行，
    // 让窗口更早出现在屏幕上。
    tray.createTray();
    const startHidden =
      (process.argv.includes('--hidden') ||
        quickInputOnStart ||
        settingsOnStart) &&
      tray.hasTray();
    windows.createMainWindow(startHidden);
    markStartup('window-created');
    setImmediate(() => {
      // 权限处理器首次注册会触发系统权限查询（macOS 约 50ms），
      // 而它只服务于后续用户主动触发的采集/设备请求，可以放到首屏之后。
      security.configurePermissions();
      configureLaunch();
      buildApplicationMenu({
        serverBase: config.serverBase,
        windows,
        checkForUpdates,
        openConfigFile,
        clearLoginAndReload: security.clearLoginAndReload,
      });
      if (quickInputOnStart) {
        windows.showQuickInputWindow();
      }
      if (settingsOnStart) {
        windows.openSettingsWindow();
      }
    });

    // 打包版本在首屏渲染完成后才静默检查更新，避免和启动争抢网络与 CPU
    if (app.isPackaged) {
      setTimeout(() => {
        void checkForUpdates('silent');
      }, 8000);
    }

    deliverStartupLinks();

    app.on('activate', () => {
      if (BrowserWindow.getAllWindows().length === 0) {
        windows.createMainWindow();
        return;
      }
      windows.showMainWindow();
    });
  });

  app.on('before-quit', () => {
    windows.beginQuit();
  });

  app.on('window-all-closed', () => {
    if (process.platform !== 'darwin') {
      app.quit();
    }
  });

  app.on('will-quit', () => {
    globalShortcut.unregisterAll();
  });
}
