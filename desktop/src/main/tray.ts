import { app, Menu, nativeImage, Tray, type MenuItemConstructorOptions } from 'electron';
import path from 'node:path';

import type { DesktopUpdateSettingsPayload } from '../shared/ipc';
import { APP_TITLE, type DesktopConfig } from './config';
import type { createUpdateClient } from './update-client';
import type { createWindows } from './windows';

function resolveResource(...segments: string[]): string {
  return app.isPackaged
    ? path.join(process.resourcesPath, ...segments)
    : path.join(app.getAppPath(), 'build', ...segments);
}

function trayIcon(): Electron.NativeImage {
  if (process.platform === 'darwin') {
    // macOS 菜单栏使用模板图标，由系统按深浅色自动着色
    const template = nativeImage.createFromPath(resolveResource('trayTemplate.png'));
    if (!template.isEmpty()) {
      template.setTemplateImage(true);
      return template;
    }
  }
  const image = nativeImage.createFromPath(resolveResource('icon.png'));
  if (image.isEmpty()) {
    return image;
  }
  return image.resize({ height: 18, width: 18 });
}

/** 开发模式直接运行 Electron 时，Dock 默认显示 Electron 图标，这里替换为品牌图标 */
export function applyDockIcon(): void {
  if (process.platform !== 'darwin' || app.isPackaged) {
    return;
  }
  const image = nativeImage.createFromPath(resolveResource('icon.png'));
  if (!image.isEmpty()) {
    app.dock?.setIcon(image);
  }
}

export function createTrayController(options: {
  getConfig: () => DesktopConfig;
  updateSettings: (payload: DesktopUpdateSettingsPayload) => unknown;
  windows: ReturnType<typeof createWindows>;
  checkForUpdates: ReturnType<typeof createUpdateClient>['checkForUpdates'];
  openConfigFile: () => void;
  quitApp: () => void;
}) {
  const { checkForUpdates, openConfigFile, quitApp } = options;
  const { openSettingsWindow, setPendingRoute, showMainWindow, showQuickInputWindow } = options.windows;
  let tray: Tray | null = null;
  let unreadCount = 0;

  function updateUnreadBadge(): void {
    if (tray) {
      tray.setToolTip(
        unreadCount > 0 ? `${APP_TITLE} · ${unreadCount} 条新消息` : APP_TITLE,
      );
    }
    if (process.platform === 'darwin') {
      app.dock?.setBadge(unreadCount > 0 ? String(unreadCount) : '');
    }
  }

  function resetUnread(): void {
    if (unreadCount === 0) {
      return;
    }
    unreadCount = 0;
    updateUnreadBadge();
  }

  function refreshTrayMenu(): void {
    if (!tray) {
      return;
    }
    const template: MenuItemConstructorOptions[] = [
      {
        label: '显示主窗口',
        click: () => showMainWindow(),
      },
      {
        label: `快捷提问（${options.getConfig().quickInputShortcut}）`,
        click: () => showQuickInputWindow(),
      },
      {
        label: '新建对话',
        click: () => {
          showMainWindow();
          setPendingRoute('/edu/agent?new=1');
        },
      },
      { type: 'separator' },
      {
        label: '开机启动',
        type: 'checkbox',
        checked: options.getConfig().launchAtLogin,
        click: () => {
          options.updateSettings({ launchAtLogin: !options.getConfig().launchAtLogin });
        },
      },
      {
        label: '关闭窗口时驻留托盘',
        type: 'checkbox',
        checked: options.getConfig().closeToTray,
        click: () => {
          options.updateSettings({ closeToTray: !options.getConfig().closeToTray });
        },
      },
      { type: 'separator' },
      {
        label: `服务器：${options.getConfig().serverBase}`,
        enabled: false,
      },
      {
        label: '设置...',
        click: () => openSettingsWindow(),
      },
      {
        label: '检查更新...',
        click: () => void checkForUpdates('menu'),
      },
      {
        label: '打开配置文件',
        click: () => openConfigFile(),
      },
      { type: 'separator' },
      {
        label: '退出',
        click: () => quitApp(),
      },
    ];
    tray.setContextMenu(Menu.buildFromTemplate(template));
    updateUnreadBadge();
  }

  function createTray(): void {
    const icon = trayIcon();
    if (icon.isEmpty()) {
      console.warn('[desktop] 托盘图标加载失败，关闭窗口时不会驻留托盘');
      return;
    }
    tray = new Tray(icon);
    tray.setToolTip(APP_TITLE);
    tray.on('click', () => {
      if (process.platform === 'win32') {
        showMainWindow();
      }
    });
    tray.on('double-click', () => showMainWindow());
    refreshTrayMenu();
  }

  return {
    createTray,
    refreshTrayMenu,
    resetUnread,
    hasTray: () => tray !== null,
    addUnread() {
      unreadCount += 1;
      updateUnreadBadge();
    },
  };
}
