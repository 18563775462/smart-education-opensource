import { app, BrowserWindow, screen } from 'electron';
import path from 'node:path';

import { IPC_CHANNELS } from '../shared/ipc';
import { APP_TITLE, type DesktopConfig, type DesktopWindowState } from './config';
import type { createRenderer } from './renderer';
import { registerMainWindowSecurity, restrictLocalWindow } from './security';
import { RENDERER_WEB_PREFERENCES } from './startup';
import { markStartup, reportLoadedModules, reportStartup } from './startup-profile';
import { registerWindowRecovery } from './window-recovery';

const QUICK_INPUT_WIDTH = 680;
const QUICK_INPUT_HEIGHT = 208;

export function createWindows(options: {
  getConfig: () => DesktopConfig;
  saveWindowState: (state: DesktopWindowState) => void;
  hasTray: () => boolean;
  resetUnread: () => void;
  renderer: ReturnType<typeof createRenderer>;
}) {
  let isQuitting = false;
  let mainWindow: BrowserWindow | null = null;
  let quickInputWindow: BrowserWindow | null = null;
  let settingsWindow: BrowserWindow | null = null;
  let pendingPrompt: string | null = null;
  let pendingRoute: string | null = null;

  function escapeHtml(value: string): string {
    return value
      .replaceAll('&', '&amp;')
      .replaceAll('<', '&lt;')
      .replaceAll('>', '&gt;')
      .replaceAll('"', '&quot;');
  }

  function showLoadError(reason: string, title = '暂时无法连接服务器'): void {
    if (!mainWindow || mainWindow.isDestroyed()) {
      return;
    }
    const html = `<!doctype html>
  <html lang="zh-CN">
  <head><meta charset="utf-8" /><title>${APP_TITLE}</title></head>
  <body style="margin:0;height:100vh;display:flex;align-items:center;justify-content:center;font-family:-apple-system,'Segoe UI','Microsoft YaHei',sans-serif;background:#f5f7fa;color:#1f2937">
    <div style="max-width:520px;padding:32px;text-align:center">
      <h1 style="font-size:20px;margin:0 0 12px">${escapeHtml(title)}</h1>
      <p style="color:#6b7280;line-height:1.7;margin:0 0 8px">${escapeHtml(reason || '网络不可用或服务器未启动')}</p>
      <p style="color:#9ca3af;font-size:13px;margin:0 0 24px">服务器：${escapeHtml(options.getConfig().serverBase)}</p>
      <button onclick="window.yudaoDesktop && window.yudaoDesktop.reload()" style="padding:10px 22px;border:0;border-radius:6px;background:#2563eb;color:#fff;font-size:14px;cursor:pointer">重试</button>
      <p style="color:#9ca3af;font-size:12px;margin:20px 0 0">可在此菜单的“文件 → 打开配置文件”中调整服务器地址</p>
    </div>
  </body>
  </html>`;
    void mainWindow.loadURL(
      `data:text/html;charset=utf-8,${encodeURIComponent(html)}`,
    ).catch((error) => console.warn('[desktop] 恢复页加载失败', error));
  }

  function resolveWindowOptions(state?: DesktopWindowState): {
    height: number;
    width: number;
    x?: number;
    y?: number;
  } {
    const width = state?.width ?? 1280;
    const height = state?.height ?? 860;
    if (state?.x === undefined || state?.y === undefined) {
      return { height, width };
    }
    const visible = screen.getAllDisplays().some((display) => {
      const area = display.workArea;
      return (
        state.x! < area.x + area.width &&
        state.x! + width > area.x &&
        state.y! < area.y + area.height &&
        state.y! + height > area.y
      );
    });
    return visible ? { height, width, x: state.x, y: state.y } : { height, width };
  }

  function persistWindowState(win: BrowserWindow): void {
    if (win.isDestroyed()) {
      return;
    }
    const bounds = win.getNormalBounds();
    options.saveWindowState({
      height: bounds.height,
      maximized: win.isMaximized(),
      width: bounds.width,
      x: bounds.x,
      y: bounds.y,
    });
  }

  function showMainWindow(): void {
    if (!app.isReady()) {
      return;
    }
    if (!mainWindow || mainWindow.isDestroyed()) {
      createMainWindow();
      return;
    }
    if (mainWindow.isMinimized()) {
      mainWindow.restore();
    }
    mainWindow.show();
    mainWindow.focus();
  }

  function hideMainWindow(): void {
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.hide();
    }
  }

  function toggleMainWindow(): void {
    if (mainWindow && !mainWindow.isDestroyed() && mainWindow.isVisible()) {
      hideMainWindow();
      return;
    }
    showMainWindow();
  }

  function sendToMain(channel: string, payload: unknown): void {
    if (!mainWindow || mainWindow.isDestroyed()) {
      return;
    }
    if (mainWindow.webContents.isDestroyed()) {
      return;
    }
    mainWindow.webContents.send(channel, payload);
  }

  function setPendingPrompt(text: string): void {
    const value = text.trim().slice(0, 4000);
    if (!value) {
      return;
    }
    pendingPrompt = value;
    sendToMain(IPC_CHANNELS.quickPrompt, value);
  }

  function setPendingRoute(route: string | undefined): void {
    const normalized = sanitizeRoute(route);
    if (!normalized) {
      return;
    }
    pendingRoute = normalized;
    sendToMain(IPC_CHANNELS.navigate, { route: pendingRoute });
  }

  function positionQuickInputWindow(win: BrowserWindow): void {
    const display = screen.getDisplayNearestPoint(screen.getCursorScreenPoint());
    const { workArea } = display;
    const x = Math.round(workArea.x + (workArea.width - QUICK_INPUT_WIDTH) / 2);
    const y = Math.round(
      workArea.y + Math.min(140, Math.max(24, workArea.height * 0.16)),
    );
    win.setPosition(x, y, false);
  }

  function loadAuxiliaryWindow(win: BrowserWindow, file: string): void {
    const reload = () => {
      void win.loadFile(path.join(__dirname, '../renderer', file)).catch((error) => {
        console.warn('[desktop] 本地窗口加载失败', error);
      });
    };
    registerWindowRecovery(win, {
      isQuitting: () => isQuitting,
      reload,
      showFallback: () => win.destroy(),
    });
    reload();
  }

  function createQuickInputWindow(): BrowserWindow {
    const win = new BrowserWindow({
      height: QUICK_INPUT_HEIGHT,
      width: QUICK_INPUT_WIDTH,
      frame: false,
      transparent: true,
      resizable: false,
      movable: true,
      minimizable: false,
      maximizable: false,
      fullscreenable: false,
      skipTaskbar: true,
      alwaysOnTop: true,
      show: false,
      hasShadow: true,
      backgroundColor: '#00000000',
      webPreferences: {
        preload: path.join(__dirname, '../preload/index.js'),
        contextIsolation: true,
        nodeIntegration: false,
        sandbox: true,
        ...RENDERER_WEB_PREFERENCES,
      },
    });

    win.setAlwaysOnTop(true, 'floating');
    win.setVisibleOnAllWorkspaces(true, { visibleOnFullScreen: true });
    restrictLocalWindow(win);
    win.on('blur', () => {
      if (!win.isDestroyed() && !win.webContents.isDevToolsOpened()) {
        win.hide();
      }
    });
    win.on('closed', () => {
      quickInputWindow = null;
    });
    win.once('ready-to-show', () => {
      positionQuickInputWindow(win);
      win.show();
      win.focus();
    });
    loadAuxiliaryWindow(win, 'quick-input.html');
    return win;
  }

  function openSettingsWindow(): void {
    if (settingsWindow && !settingsWindow.isDestroyed()) {
      settingsWindow.show();
      settingsWindow.focus();
      return;
    }
    settingsWindow = new BrowserWindow({
      height: 760,
      width: 560,
      minHeight: 560,
      minWidth: 480,
      title: '设置',
      parent:
        mainWindow && !mainWindow.isDestroyed() && mainWindow.isVisible()
          ? mainWindow
          : undefined,
      show: false,
      backgroundColor: '#f5f7fa',
      webPreferences: {
        preload: path.join(__dirname, '../preload/index.js'),
        contextIsolation: true,
        nodeIntegration: false,
        sandbox: true,
        ...RENDERER_WEB_PREFERENCES,
      },
    });
    settingsWindow.setMenuBarVisibility(false);
    restrictLocalWindow(settingsWindow);
    settingsWindow.on('closed', () => {
      settingsWindow = null;
    });
    settingsWindow.once('ready-to-show', () => {
      settingsWindow?.show();
    });
    loadAuxiliaryWindow(settingsWindow, 'settings.html');
  }

  function showQuickInputWindow(): void {
    if (!quickInputWindow || quickInputWindow.isDestroyed()) {
      quickInputWindow = createQuickInputWindow();
      return;
    }
    positionQuickInputWindow(quickInputWindow);
    quickInputWindow.show();
    quickInputWindow.focus();
  }

  function hideQuickInputWindow(): void {
    if (quickInputWindow && !quickInputWindow.isDestroyed()) {
      quickInputWindow.hide();
    }
  }

  function toggleQuickInputWindow(): void {
    if (
      quickInputWindow &&
      !quickInputWindow.isDestroyed() &&
      quickInputWindow.isVisible()
    ) {
      hideQuickInputWindow();
      return;
    }
    showQuickInputWindow();
  }

  function createMainWindow(startHidden = false): void {
    const config = options.getConfig();
    const win = new BrowserWindow({
      ...resolveWindowOptions(config.windowState),
      minWidth: 960,
      minHeight: 640,
      title: APP_TITLE,
      backgroundColor: '#f5f6fa',
      ...(process.platform === 'darwin'
        ? {
            titleBarStyle: 'hiddenInset' as const,
            trafficLightPosition: { x: 16, y: 18 },
          }
        : {}),
      show: false,
      webPreferences: {
        preload: path.join(__dirname, '../preload/index.js'),
        contextIsolation: true,
        nodeIntegration: false,
        sandbox: true,
        ...RENDERER_WEB_PREFERENCES,
      },
    });

    mainWindow = win;
    if (config.windowState?.maximized) {
      win.maximize();
    }

    win.once('ready-to-show', () => {
      markStartup('ready-to-show');
      if (!startHidden) {
        win.show();
      }
    });

    win.webContents.once('did-finish-load', () => {
      markStartup('did-finish-load');
      reportStartup();
      reportLoadedModules();
    });

    // 窗口标题保持客户端品牌，避免被远程页面标题覆盖
    win.on('page-title-updated', (event) => {
      event.preventDefault();
      win.setTitle(APP_TITLE);
    });

    win.on('focus', options.resetUnread);
    win.on('show', () => {
      if (win.isFocused()) {
        options.resetUnread();
      }
    });

    win.webContents.on('did-finish-load', () => {
      if (pendingPrompt) {
        sendToMain(IPC_CHANNELS.quickPrompt, pendingPrompt);
      }
      if (pendingRoute) {
        sendToMain(IPC_CHANNELS.navigate, { route: pendingRoute });
      }
    });

    registerMainWindowSecurity(win, options.renderer.isTrustedUrl);
    win.webContents.on('did-fail-load', (_event, code, reason, url, isMainFrame) => {
      if (isMainFrame && code !== -3 && !url.startsWith('data:') && !isQuitting) {
        showLoadError(reason);
      }
    });
    registerWindowRecovery(win, {
      isQuitting: () => isQuitting,
      reload: reloadMainWindow,
      showFallback: (reason) => showLoadError(reason, '页面已停止运行'),
    });

    let stateTimer: NodeJS.Timeout | undefined;
    const scheduleStatePersist = () => {
      clearTimeout(stateTimer);
      stateTimer = setTimeout(() => persistWindowState(win), 300);
    };
    win.on('resize', scheduleStatePersist);
    win.on('move', scheduleStatePersist);
    win.on('maximize', scheduleStatePersist);
    win.on('unmaximize', scheduleStatePersist);
    win.on('close', (event) => {
      clearTimeout(stateTimer);
      persistWindowState(win);
      if (isQuitting || !options.getConfig().closeToTray || !options.hasTray()) {
        return;
      }
      event.preventDefault();
      win.hide();
    });
    win.on('closed', () => {
      mainWindow = null;
    });

    reloadMainWindow();
  }

  function reloadMainWindow(): void {
    if (mainWindow && !mainWindow.isDestroyed()) {
      // did-fail-load owns the recovery UI for failed navigations.
      void mainWindow.loadURL(options.renderer.targetUrl()).catch(() => undefined);
    }
  }

  return {
    get mainWindow() { return mainWindow; },
    get quickInputWindow() { return quickInputWindow; },
    get settingsWindow() { return settingsWindow; },
    createMainWindow,
    hideMainWindow,
    hideQuickInputWindow,
    openSettingsWindow,
    reloadMainWindow,
    setPendingPrompt,
    setPendingRoute,
    showMainWindow,
    showQuickInputWindow,
    toggleMainWindow,
    toggleQuickInputWindow,
    beginQuit() { isQuitting = true; },
    consumePendingPrompt() {
      const text = pendingPrompt;
      pendingPrompt = null;
      return text;
    },
    consumePendingRoute() {
      const route = pendingRoute;
      pendingRoute = null;
      return route;
    },
  };
}

export function sanitizeRoute(value: unknown): string | undefined {
  if (typeof value !== 'string') {
    return undefined;
  }
  const route = value.trim();
  if (!route.startsWith('/') || route.startsWith('//')) {
    return undefined;
  }
  return route.slice(0, 500);
}
