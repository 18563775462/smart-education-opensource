import {
  app, BrowserWindow, dialog, ipcMain, Notification, shell,
  type IpcMainInvokeEvent, type OpenDialogOptions,
} from 'electron';
import { mkdirSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

import {
  IPC_CHANNELS,
  type AgentLinkStatus,
  type DesktopAppInfo,
  type DesktopChooseStorageDirResult,
  type DesktopClientConfig,
  type DesktopConversationCache,
  type DesktopFileFilter,
  type DesktopPrintOptions,
  type DesktopQuickAskResult,
  type DesktopMemoryInfo,
  type DesktopSaveFilePayload,
  type DesktopScanOptions,
  type DesktopSelectFileOptions,
  type DesktopSetServerResult,
  type DesktopSettings,
  type DesktopUpdateSettingsPayload,
} from '../shared/ipc';
import {
  clearConversationCache,
  deleteLocalAttachment,
  migrateStorage,
  readConversationCache,
  readFileForUpload,
  revealLocalAttachment,
  saveLocalAttachment,
  storageInfo,
  writeConversationCache,
} from './local-store';
import { configFilePath, normalizeServerBase, type DesktopConfig } from './config';
import { createAgentLink, type AgentLink, type AgentLinkCredentials } from './agent-link';
import { loadPrinter, loadScanner, loadSerial } from './devices';
import { nativeMemoryInfo, nativeStatus, releaseFreePages } from './native';
import type { createRenderer } from './renderer';
import type { createSecurity } from './security';
import { createToolHost, normalizeWhitelistRoots } from './tools';
import type { createUpdateClient } from './update-client';
import { parseWhiteboardVideoChallenge, signWhiteboardVideoChallenge } from './whiteboard-video';
import { sanitizeRoute, type createWindows } from './windows';

const MAX_SAVE_FILE_BYTES = 32 * 1024 * 1024;

function sanitizeFilters(filters: unknown): DesktopFileFilter[] | undefined {
  if (!Array.isArray(filters)) {
    return undefined;
  }
  const result = filters.flatMap((item): DesktopFileFilter[] => {
    if (!item || typeof item !== 'object') {
      return [];
    }
    const name = String((item as DesktopFileFilter).name ?? '').slice(0, 60);
    const extensions = Array.isArray((item as DesktopFileFilter).extensions)
      ? (item as DesktopFileFilter).extensions
          .filter(
            (extension) =>
              typeof extension === 'string' && /^[a-z0-9]+$/i.test(extension),
          )
          .slice(0, 20)
      : [];
    return name && extensions.length ? [{ extensions, name }] : [];
  });
  return result.length ? result : undefined;
}

function sanitizeDefaultPath(value: unknown): string | undefined {
  if (typeof value !== 'string') {
    return undefined;
  }
  const base = path
    .basename(value)
    // eslint-disable-next-line no-control-regex
    .replace(/[<>:"/\\|?*\u0000-\u001f]/g, '')
    .trim();
  return base || undefined;
}

export function registerIpcHandlers(options: {
  windows: ReturnType<typeof createWindows>;
  renderer: ReturnType<typeof createRenderer>;
  security: ReturnType<typeof createSecurity>;
  updates: ReturnType<typeof createUpdateClient>;
  currentSettings: () => DesktopSettings;
  updateSettings: (payload: DesktopUpdateSettingsPayload) => DesktopSettings;
  getConfig: () => DesktopConfig;
  saveSettings: (config: DesktopConfig) => void;
  storageRoot: () => string;
  refreshTrayMenu: () => void;
  addUnread: () => void;
}): AgentLink {
  const {
    windows, renderer, security, updates, currentSettings, updateSettings,
    getConfig, saveSettings, storageRoot, refreshTrayMenu, addUnread,
  } = options;
  const { assertDeviceSender, canAuthorizeWhiteboardVideo } = security;
  const { currentRuntimeConfig } = renderer;
  const {
    hideQuickInputWindow, openSettingsWindow, reloadMainWindow,
    setPendingPrompt, setPendingRoute, showMainWindow,
  } = windows;
  ipcMain.handle(IPC_CHANNELS.whiteboardVideoSignChallenge, async (event, value: unknown) => {
    const challenge = parseWhiteboardVideoChallenge(value);
    if (!canAuthorizeWhiteboardVideo(event.sender, event.senderFrame, challenge.purpose)) {
      throw new Error('当前页面未获白板视频身份验证授权');
    }
    const proof = await signWhiteboardVideoChallenge(challenge, app.getPath('userData'));
    if (!canAuthorizeWhiteboardVideo(event.sender, event.senderFrame, challenge.purpose)) {
      throw new Error('当前页面未获白板视频身份验证授权');
    }
    return proof;
  });

  ipcMain.on(IPC_CHANNELS.getRuntimeConfig, (event) => {
    event.returnValue = currentRuntimeConfig();
  });

  ipcMain.handle(IPC_CHANNELS.getInfo, (): DesktopAppInfo => ({
    arch: process.arch,
    isDesktop: true,
    isPackaged: app.isPackaged,
    platform: process.platform,
    version: app.getVersion(),
  }));

  ipcMain.handle(IPC_CHANNELS.checkUpdate, () => updates.checkForUpdates('renderer'));

  const settingsUrl = pathToFileURL(path.join(__dirname, '../renderer/settings.html')).href;
  function assertUpdateSender(event: IpcMainInvokeEvent): void {
    const settings = windows.settingsWindow;
    const frame = event.senderFrame;
    if (!settings || settings.isDestroyed() || event.sender !== settings.webContents ||
        !frame || frame !== event.sender.mainFrame || frame.url !== settingsUrl) {
      throw new Error('请在桌面设置中管理软件更新');
    }
  }

  ipcMain.handle(IPC_CHANNELS.getUpdateStatus, (event) => {
    assertUpdateSender(event);
    return updates.getStatus();
  });
  ipcMain.handle(IPC_CHANNELS.downloadUpdate, (event) => {
    assertUpdateSender(event);
    return updates.downloadUpdate();
  });
  ipcMain.handle(IPC_CHANNELS.installUpdate, (event) => {
    assertUpdateSender(event);
    return updates.installUpdate();
  });

  ipcMain.handle(IPC_CHANNELS.getConfig, (): DesktopClientConfig => ({
    configPath: configFilePath(),
    serverBase: getConfig().serverBase,
  }));

  ipcMain.handle(IPC_CHANNELS.getSettings, (): DesktopSettings =>
    currentSettings(),
  );

  ipcMain.handle(
    IPC_CHANNELS.updateSettings,
    (_event, value: unknown): DesktopSettings =>
      updateSettings((value ?? {}) as DesktopUpdateSettingsPayload),
  );

  ipcMain.handle(
    IPC_CHANNELS.setServer,
    (_event, value: unknown): DesktopSetServerResult => {
      if (typeof value !== 'string' || !value.trim()) {
        throw new Error('服务器地址不能为空');
      }
      const serverBase = normalizeServerBase(value);
      saveSettings({ ...getConfig(), serverBase });
      refreshTrayMenu();
      reloadMainWindow();
      return { serverBase };
    },
  );

  ipcMain.handle(
    IPC_CHANNELS.readConversationCache,
    (_event, value: unknown) => {
      const scopeKey = String((value as { scopeKey?: unknown })?.scopeKey ?? '');
      if (!scopeKey) {
        throw new Error('缺少账号标识');
      }
      return readConversationCache(storageRoot(), scopeKey);
    },
  );

  ipcMain.handle(
    IPC_CHANNELS.writeConversationCache,
    (_event, value: unknown) => {
      const data = (value ?? {}) as {
        cache?: DesktopConversationCache;
        scopeKey?: unknown;
      };
      const scopeKey = String(data.scopeKey ?? '');
      const cache = data.cache;
      if (
        !scopeKey ||
        !cache ||
        typeof cache !== 'object' ||
        !Array.isArray(cache.conversations) ||
        !cache.messages ||
        typeof cache.messages !== 'object'
      ) {
        throw new Error('本地缓存格式不正确');
      }
      return writeConversationCache(storageRoot(), scopeKey, {
        conversations: cache.conversations.slice(0, 100),
        lastActiveConversationId:
          typeof cache.lastActiveConversationId === 'number'
            ? cache.lastActiveConversationId
            : undefined,
        messages: Object.fromEntries(
          Object.entries(cache.messages)
            .slice(0, 50)
            .map(([key, messages]) => [
              key,
              Array.isArray(messages) ? messages.slice(-500) : [],
            ]),
        ),
        updatedAt: Date.now(),
      });
    },
  );

  ipcMain.handle(IPC_CHANNELS.clearConversationCache, () =>
    clearConversationCache(storageRoot()),
  );

  ipcMain.handle(IPC_CHANNELS.storageInfo, () => storageInfo(storageRoot()));

  // 内存诊断：原生模块提供真实 RSS/峰值，Electron 提供各进程工作集。
  ipcMain.handle(IPC_CHANNELS.memoryInfo, (): DesktopMemoryInfo => {
    const native = nativeMemoryInfo();
    const usage = process.memoryUsage();
    const processes = app.getAppMetrics().map((metric) => ({
      pid: metric.pid,
      type: metric.type,
      name: metric.name,
      workingSetBytes: (metric.memory?.workingSetSize ?? 0) * 1024,
    }));
    const renderer = processes.find((item) => item.type === 'Tab');
    return {
      heapTotalBytes: usage.heapTotal,
      heapUsedBytes: usage.heapUsed,
      native: native !== null,
      peakResidentBytes: native?.peakResidentBytes ?? usage.rss,
      processes,
      rendererHeapUsedBytes: renderer?.workingSetBytes,
      residentBytes: native?.residentBytes ?? usage.rss,
      totalWorkingSetBytes: processes.reduce(
        (sum, item) => sum + item.workingSetBytes,
        0,
      ),
    };
  });

  // 把分配器空闲页归还系统：长时间使用后手动触发一次即可明显回落。
  ipcMain.handle(IPC_CHANNELS.trimMemory, (event) => {
    if (!windows.mainWindow || event.sender !== windows.mainWindow.webContents) {
      throw new Error('非法调用');
    }
    const released = releaseFreePages();
    const before = nativeMemoryInfo()?.residentBytes;
    // 通知所有渲染进程主动 GC 一次（仅 devtools/调试构建会真正执行）。
    for (const window of BrowserWindow.getAllWindows()) {
      if (!window.isDestroyed()) {
        window.webContents.send(IPC_CHANNELS.trimMemoryRequest);
      }
    }
    return { native: nativeStatus().available, released, residentBytes: before };
  });

  ipcMain.handle(
    IPC_CHANNELS.chooseStorageDir,
    async (): Promise<DesktopChooseStorageDirResult> => {
      const parent =
        windows.mainWindow && !windows.mainWindow.isDestroyed() ? windows.mainWindow : undefined;
      const options: OpenDialogOptions = {
        properties: ['openDirectory', 'createDirectory'],
        title: '选择本地加密存储目录',
      };
      const result = parent
        ? await dialog.showOpenDialog(parent, options)
        : await dialog.showOpenDialog(options);
      const oldRoot = storageRoot();
      if (result.canceled || !result.filePaths[0]) {
        return { canceled: true, info: await storageInfo(oldRoot) };
      }
      const chosen = path.resolve(result.filePaths[0]);
      mkdirSync(chosen, { recursive: true });
      migrateStorage(oldRoot, chosen);
      saveSettings({ ...getConfig(), storageDir: chosen });
      return { canceled: false, info: await storageInfo(chosen) };
    },
  );

  ipcMain.handle(IPC_CHANNELS.openStorageDir, async () => {
    const root = storageRoot();
    mkdirSync(root, { recursive: true });
    const error = await shell.openPath(root);
    if (error) {
      throw new Error(error);
    }
    return { opened: true };
  });

  ipcMain.handle(IPC_CHANNELS.readFileForUpload, (_event, value: unknown) =>
    readFileForUpload(String((value as { path?: unknown })?.path ?? '')),
  );

  ipcMain.handle(
    IPC_CHANNELS.saveLocalAttachment,
    (_event, value: unknown) => {
      const data = (value ?? {}) as {
        attachmentId?: unknown;
        dataBase64?: unknown;
        name?: unknown;
      };
      return saveLocalAttachment(storageRoot(), {
        attachmentId:
          typeof data.attachmentId === 'number'
            ? data.attachmentId
            : undefined,
        dataBase64: String(data.dataBase64 ?? ''),
        name: String(data.name ?? ''),
      });
    },
  );

  ipcMain.handle(
    IPC_CHANNELS.deleteLocalAttachment,
    (_event, value: unknown) =>
      deleteLocalAttachment(
        storageRoot(),
        String((value as { path?: unknown })?.path ?? ''),
      ),
  );

  ipcMain.handle(
    IPC_CHANNELS.revealLocalAttachment,
    (_event, value: unknown) => {
      const target = String((value as { path?: unknown })?.path ?? '');
      if (!target) {
        throw new Error('缺少文件路径');
      }
      return revealLocalAttachment(storageRoot(), target);
    },
  );

  ipcMain.handle(IPC_CHANNELS.notify, (_event, payload: unknown) => {
    const data = (payload ?? {}) as {
      body?: unknown;
      route?: unknown;
      title?: unknown;
    };
    const title = String(data.title ?? '').trim().slice(0, 200);
    const body = String(data.body ?? '').trim().slice(0, 1000);
    const route = sanitizeRoute(data.route);
    if (!title || !Notification.isSupported()) {
      return { shown: false };
    }
    if (!windows.mainWindow?.isFocused()) {
      addUnread();
    }
    const notification = new Notification({ body, title });
    notification.on('click', () => {
      showMainWindow();
      setPendingRoute(route);
    });
    notification.show();
    return { shown: true };
  });

  ipcMain.handle(
    IPC_CHANNELS.selectFile,
    async (_event, options: unknown) => {
      const data = (options ?? {}) as DesktopSelectFileOptions;
      const properties: OpenDialogOptions['properties'] = ['openFile'];
      if (data.multi) {
        properties.push('multiSelections');
      }
      const dialogOptions: OpenDialogOptions = {
        filters: sanitizeFilters(data.filters),
        properties,
      };
      const parent =
        windows.mainWindow && !windows.mainWindow.isDestroyed() ? windows.mainWindow : undefined;
      const result = parent
        ? await dialog.showOpenDialog(parent, dialogOptions)
        : await dialog.showOpenDialog(dialogOptions);
      return { canceled: result.canceled, filePaths: result.filePaths };
    },
  );

  ipcMain.handle(IPC_CHANNELS.scannerStatus, (event) => {
    if (!windows.mainWindow || event.sender !== windows.mainWindow.webContents) {
      throw new Error('非法调用');
    }
    return loadScanner().then((module) => module.listScannerDevices());
  });

  ipcMain.handle(IPC_CHANNELS.scannerScan, (event, value: unknown) => {
    if (!windows.mainWindow || event.sender !== windows.mainWindow.webContents) {
      throw new Error('非法调用');
    }
    return loadScanner().then((module) =>
      module.scanDocuments((value ?? {}) as DesktopScanOptions),
    );
  });

  ipcMain.handle(
    IPC_CHANNELS.saveFile,
    async (_event, payload: unknown) => {
      const data = (payload ?? {}) as DesktopSaveFilePayload;
      const content = String(data.content ?? '');
      if (Buffer.byteLength(content, 'utf8') > MAX_SAVE_FILE_BYTES) {
        throw new Error('保存内容超过 32MB 限制');
      }
      const parent =
        windows.mainWindow && !windows.mainWindow.isDestroyed() ? windows.mainWindow : undefined;
      const dialogOptions = {
        defaultPath: sanitizeDefaultPath(data.defaultPath),
        filters: sanitizeFilters(data.filters),
      };
      const result = parent
        ? await dialog.showSaveDialog(parent, dialogOptions)
        : await dialog.showSaveDialog(dialogOptions);
      if (result.canceled || !result.filePath) {
        return { canceled: true };
      }
      writeFileSync(result.filePath, content, 'utf8');
      return { canceled: false, filePath: result.filePath };
    },
  );

  ipcMain.handle(IPC_CHANNELS.print, async (event, value: unknown) => {
    const win = windows.mainWindow;
    if (!win || win.isDestroyed() || event.sender !== win.webContents) {
      return { failureReason: '窗口不可用', success: false };
    }
    const options = (value ?? {}) as DesktopPrintOptions;
    const module = await loadPrinter();
    if (win.isDestroyed()) {
      return { failureReason: '窗口不可用', success: false };
    }
    return module.printCurrentPage(win.webContents, {
      deviceName:
        typeof options.deviceName === 'string'
          ? options.deviceName.slice(0, 200)
          : undefined,
      silent: options.silent === true,
    });
  });

  ipcMain.handle(IPC_CHANNELS.serialList, async (event) => {
    assertDeviceSender(event);
    const module = await loadSerial();
    return module.listSerialPorts();
  });

  ipcMain.handle(IPC_CHANNELS.serialSelect, (event, value: unknown) => {
    assertDeviceSender(event);
    const path = (value as { path?: unknown })?.path;
    if (typeof path !== 'string' || !path.trim()) {
      throw new Error('请选择串口设备');
    }
    security.selectSerialPort(path.trim().slice(0, 300));
  });

  ipcMain.handle(IPC_CHANNELS.printerList, async (event) => {
    assertDeviceSender(event);
    const module = await loadPrinter();
    return module.listPrinters(event.sender);
  });

  ipcMain.handle(IPC_CHANNELS.printerTest, async (event, value: unknown) => {
    assertDeviceSender(event);
    const deviceName = (value as { deviceName?: unknown })?.deviceName;
    const module = await loadPrinter();
    return module.printTestPage(
      typeof deviceName === 'string' ? deviceName.slice(0, 200) : undefined,
    );
  });

  ipcMain.handle(IPC_CHANNELS.openExternal, async (_event, value: unknown) => {
    if (typeof value !== 'string') {
      throw new Error('链接格式不正确');
    }
    const parsed = new URL(value);
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
      throw new Error('仅支持打开 http/https 链接');
    }
    await shell.openExternal(parsed.toString());
    return { opened: true };
  });

  ipcMain.handle(IPC_CHANNELS.reload, () => {
    reloadMainWindow();
    return { reloaded: true };
  });

  ipcMain.handle(
    IPC_CHANNELS.quickAsk,
    (event, payload: unknown): DesktopQuickAskResult => {
      const sender = event.sender;
      const allowed =
        (windows.quickInputWindow && sender === windows.quickInputWindow.webContents) ||
        (windows.mainWindow && sender === windows.mainWindow.webContents);
      if (!allowed) {
        throw new Error('非法调用');
      }
      const text = String((payload as { text?: unknown })?.text ?? '').trim();
      if (!text) {
        throw new Error('请输入问题');
      }
      if (text.length > 4000) {
        throw new Error('问题不能超过 4000 字');
      }
      hideQuickInputWindow();
      showMainWindow();
      setPendingPrompt(text);
      return { accepted: true };
    },
  );

  ipcMain.handle(IPC_CHANNELS.consumeQuickPrompt, (event) => {
    if (!windows.mainWindow || event.sender !== windows.mainWindow.webContents) {
      return null;
    }
    return windows.consumePendingPrompt();
  });

  ipcMain.handle(IPC_CHANNELS.consumeNavigate, (event) => {
    if (!windows.mainWindow || event.sender !== windows.mainWindow.webContents) {
      return null;
    }
    return windows.consumePendingRoute();
  });

  ipcMain.handle(IPC_CHANNELS.closeQuickInput, (event) => {
    if (windows.quickInputWindow && event.sender === windows.quickInputWindow.webContents) {
      hideQuickInputWindow();
    }
  });

  ipcMain.handle(IPC_CHANNELS.closeSettings, (event) => {
    if (windows.settingsWindow && event.sender === windows.settingsWindow.webContents) {
      windows.settingsWindow.close();
    }
  });

  ipcMain.handle(IPC_CHANNELS.openSettings, (event) => {
    if (windows.mainWindow && event.sender === windows.mainWindow.webContents) {
      openSettingsWindow();
    }
  });

  // ---- 端侧工具宿主（P1）：invoke / cancel / permission ----
  const toolHost = createToolHost({
    getMainWindow: () =>
      windows.mainWindow && !windows.mainWindow.isDestroyed() ? windows.mainWindow : null,
    getStorageRoot: () => storageRoot(),
    getWhitelist: () =>
      normalizeWhitelistRoots([
        storageRoot(),
        app.getPath('documents'),
        app.getPath('downloads'),
      ]),
    onPermissionRequest: (request) => {
      // 应用内授权卡片（P3）：主窗口存活且页面就绪时投递，并唤起窗口让用户看到卡片
      if (!windows.mainWindow || windows.mainWindow.isDestroyed() || windows.mainWindow.webContents.isLoading()) {
        return false;
      }
      if (windows.mainWindow.isMinimized()) {
        windows.mainWindow.restore();
      }
      if (!windows.mainWindow.isVisible()) {
        windows.mainWindow.show();
        windows.mainWindow.focus();
      }
      windows.mainWindow.webContents.send(IPC_CHANNELS.toolPermissionRequest, request);
      return true;
    },
  });

  ipcMain.handle(IPC_CHANNELS.toolList, (event) => {
    assertDeviceSender(event);
    return toolHost.listTools();
  });

  ipcMain.handle(IPC_CHANNELS.toolInvoke, (event, value: unknown) => {
    assertDeviceSender(event);
    return toolHost.invoke(value);
  });

  ipcMain.handle(IPC_CHANNELS.toolCancel, (event, value: unknown) => {
    assertDeviceSender(event);
    return toolHost.cancel((value as { callId?: unknown })?.callId);
  });

  ipcMain.handle(IPC_CHANNELS.toolPermissionResolve, (event, value: unknown) => {
    assertDeviceSender(event);
    const data = (value ?? {}) as { approved?: unknown; callId?: unknown };
    return toolHost.resolvePermission(data.callId, data.approved === true);
  });

  // ---- 端侧工具反向回调链路（P2）：main 进程外连 agent-v2 云端编排器 ----
  const agentLink = createAgentLink({
    clientVersion: app.getVersion(),
    toolHost,
    getServerBase: () => getConfig().serverBase,
    overrideUrl: () => process.env.AGENT_DESKTOP_AGENT_WS_URL,
    onStatus: (status) => broadcastAgentLinkStatus(status, windows),
  });

  ipcMain.handle(IPC_CHANNELS.agentLinkSetCredentials, (event, value: unknown) => {
    assertDeviceSender(event);
    const data = (value ?? null) as { token?: unknown; tenantId?: unknown } | null;
    if (!data || typeof data.token !== 'string' || !data.token.trim()) {
      agentLink.setCredentials(null);
      return { accepted: true };
    }
    const credentials: AgentLinkCredentials = {
      token: data.token.trim().replace(/^Bearer\s+/i, ''),
      tenantId:
        typeof data.tenantId === 'number' && Number.isFinite(data.tenantId) && data.tenantId > 0
          ? Math.round(data.tenantId)
          : 1,
    };
    agentLink.setCredentials(credentials);
    return { accepted: true };
  });

  ipcMain.handle(IPC_CHANNELS.agentLinkGetStatus, () => agentLink.getStatus());
  return agentLink;
}

function broadcastAgentLinkStatus(
  status: AgentLinkStatus,
  windows: ReturnType<typeof createWindows>,
): void {
  logAgentLinkStatus(status);
  for (const window of [windows.mainWindow, windows.settingsWindow]) {
    if (window && !window.isDestroyed()) {
      window.webContents.send(IPC_CHANNELS.agentLinkStatus, status);
    }
  }
}

function logAgentLinkStatus(status: AgentLinkStatus): void {
  const label =
    status.state === 'online'
      ? '已连接云端编排器'
      : status.state === 'connecting'
        ? '正在连接云端编排器'
        : status.state === 'error'
          ? '云端链路异常'
          : '云端链路离线';
  console.log(
    `[agent-link] ${label}${status.detail ? `：${status.detail}` : ''}${status.server ? `（${status.server}）` : ''}`,
  );
}
