import { app, dialog, globalShortcut, Menu, type MenuItemConstructorOptions } from 'electron';

import { APP_TITLE } from './config';
import type { createUpdateClient } from './update-client';
import type { createWindows } from './windows';

const MAIN_SHORTCUT = 'CommandOrControl+Shift+Space';
const FALLBACK_QUICK_SHORTCUT =
  process.platform === 'darwin' ? 'Command+Option+Space' : 'Alt+Shift+Space';

export function buildApplicationMenu(options: {
  serverBase: string;
  windows: ReturnType<typeof createWindows>;
  checkForUpdates: ReturnType<typeof createUpdateClient>['checkForUpdates'];
  openConfigFile: () => void;
  clearLoginAndReload: () => Promise<void>;
}): void {
  const { checkForUpdates, clearLoginAndReload, openConfigFile, serverBase } = options;
  const { hideMainWindow, openSettingsWindow, reloadMainWindow, showQuickInputWindow } = options.windows;
  const isMac = process.platform === 'darwin';
  const template: MenuItemConstructorOptions[] = [
    ...(isMac ? [{ role: 'appMenu' as const }] : []),
    {
      label: '文件',
      submenu: [
        {
          label: '快捷提问',
          accelerator: 'CmdOrCtrl+Alt+Space',
          click: () => showQuickInputWindow(),
        },
        {
          label: '隐藏到托盘',
          click: () => hideMainWindow(),
        },
        {
          label: '重新加载',
          accelerator: 'CmdOrCtrl+R',
          click: reloadMainWindow,
        },
        {
          label: '设置...',
          accelerator: 'CmdOrCtrl+,',
          click: () => openSettingsWindow(),
        },
        {
          label: '打开配置文件',
          click: () => openConfigFile(),
        },
        { type: 'separator' },
        isMac ? { role: 'close' } : { role: 'quit' },
      ],
    },
    {
      label: '编辑',
      submenu: [
        { role: 'undo' },
        { role: 'redo' },
        { type: 'separator' },
        { role: 'cut' },
        { role: 'copy' },
        { role: 'paste' },
        { role: 'selectAll' },
      ],
    },
    {
      label: '视图',
      submenu: [
        { role: 'resetZoom' },
        { role: 'zoomIn' },
        { role: 'zoomOut' },
        { type: 'separator' },
        { role: 'toggleDevTools' },
        { role: 'togglefullscreen' },
      ],
    },
    {
      label: '账号',
      submenu: [
        {
          label: '退出登录',
          click: () => {
            void clearLoginAndReload();
          },
        },
      ],
    },
    {
      label: '帮助',
      submenu: [
        {
          label: '检查更新...',
          click: () => void checkForUpdates('menu'),
        },
        { label: `服务器：${serverBase}`, enabled: false },
        {
          label: '关于',
          click: async () => {
            await dialog.showMessageBox({
              title: APP_TITLE,
              message: `${APP_TITLE} ${app.getVersion()}`,
              detail: `服务器：${serverBase}`,
            });
          },
        },
      ],
    },
  ];
  Menu.setApplicationMenu(Menu.buildFromTemplate(template));
}

export function applyLaunchAtLogin(launchAtLogin: boolean): void {
  if (process.platform !== 'darwin' && process.platform !== 'win32') {
    return;
  }
  try {
    app.setLoginItemSettings({
      args: ['--hidden'],
      openAtLogin: launchAtLogin,
    });
  } catch (error) {
    console.warn('[desktop] 开机启动设置失败', error);
  }
}

export function registerShortcuts(
  quickShortcut: string,
  toggleMainWindow: () => void,
  toggleQuickInputWindow: () => void,
): void {
  globalShortcut.unregisterAll();
  const mainRegistered = globalShortcut.register(
    MAIN_SHORTCUT,
    toggleMainWindow,
  );
  if (!mainRegistered) {
    console.warn(`[desktop] 主窗口快捷键注册失败：${MAIN_SHORTCUT}`);
  }

  if (!quickShortcut || quickShortcut === MAIN_SHORTCUT) {
    return;
  }
  const quickRegistered = globalShortcut.register(
    quickShortcut,
    toggleQuickInputWindow,
  );
  if (quickRegistered) {
    return;
  }
  const fallbackRegistered = globalShortcut.register(
    FALLBACK_QUICK_SHORTCUT,
    toggleQuickInputWindow,
  );
  if (fallbackRegistered) {
    console.warn(
      `[desktop] 快捷提问快捷键 ${quickShortcut} 不可用，已使用备用 ${FALLBACK_QUICK_SHORTCUT}`,
    );
  } else {
    console.warn(`[desktop] 快捷提问快捷键注册失败：${quickShortcut}`);
  }
}
