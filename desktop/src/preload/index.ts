import { contextBridge, ipcRenderer } from 'electron';

import {
  IPC_CHANNELS,
  type AgentLinkStatus,
  type DesktopAppInfo,
  type DesktopChooseStorageDirResult,
  type DesktopClientConfig,
  type DesktopConversationCache,
  type DesktopConversationCacheReadResult,
  type DesktopConversationCacheWriteResult,
  type DesktopLocalAttachmentResult,
  type DesktopMemoryInfo,
  type DesktopNavigatePayload,
  type DesktopNotificationPayload,
  type DesktopPrintOptions,
  type DesktopPrintResult,
  type DesktopPrinter,
  type DesktopQuickAskResult,
  type DesktopReadFileResult,
  type DesktopRuntimeConfig,
  type DesktopSaveFilePayload,
  type DesktopSaveFileResult,
  type DesktopScanOptions,
  type DesktopScanResult,
  type DesktopScannerStatus,
  type DesktopSelectFileOptions,
  type DesktopSelectFileResult,
  type DesktopSerialStatus,
  type DesktopSetServerResult,
  type DesktopSettings,
  type DesktopStorageInfo,
  type DesktopToolInvokePayload,
  type DesktopToolInvokeResult,
  type DesktopToolListResult,
  type DesktopToolPermissionRequest,
  type DesktopUpdateCheckResult,
  type DesktopUpdateStatus,
  type DesktopUpdateSettingsPayload,
  type DesktopWhiteboardVideoChallenge,
  type DesktopWhiteboardVideoProof,
} from '../shared/ipc';

function setPlatformAttribute(): void {
  // 内置 Web 前端的 macOS 样式使用 macOs，Electron 的平台值是 darwin。
  document.documentElement.dataset.platform =
    process.platform === 'darwin' ? 'macOs' : process.platform;
}

if (document.documentElement) {
  setPlatformAttribute();
} else {
  document.addEventListener('readystatechange', setPlatformAttribute, { once: true });
}

function subscribe<T>(
  channel: string,
  callback: (payload: T) => void,
): () => void {
  const listener = (_event: Electron.IpcRendererEvent, payload: T) => {
    callback(payload);
  };
  ipcRenderer.on(channel, listener);
  return () => {
    ipcRenderer.removeListener(channel, listener);
  };
}

const desktopBridge = {
  isDesktop: true as const,
  whiteboardCapture: true as const,

  signWhiteboardVideoChallenge: (
    challenge: DesktopWhiteboardVideoChallenge,
  ): Promise<DesktopWhiteboardVideoProof> =>
    ipcRenderer.invoke(IPC_CHANNELS.whiteboardVideoSignChallenge, challenge),

  getAppInfo: (): Promise<DesktopAppInfo> =>
    ipcRenderer.invoke(IPC_CHANNELS.getInfo),

  getMemoryInfo: (): Promise<DesktopMemoryInfo> =>
    ipcRenderer.invoke(IPC_CHANNELS.memoryInfo),

  trimMemory: (): Promise<{ native: boolean; released: boolean; residentBytes?: number }> =>
    ipcRenderer.invoke(IPC_CHANNELS.trimMemory),

  onTrimMemory: (callback: () => void): (() => void) =>
    subscribe<void>(IPC_CHANNELS.trimMemoryRequest, () => callback()),

  getConfig: (): Promise<DesktopClientConfig> =>
    ipcRenderer.invoke(IPC_CHANNELS.getConfig),

  getSettings: (): Promise<DesktopSettings> =>
    ipcRenderer.invoke(IPC_CHANNELS.getSettings),

  updateSettings: (
    payload: DesktopUpdateSettingsPayload,
  ): Promise<DesktopSettings> =>
    ipcRenderer.invoke(IPC_CHANNELS.updateSettings, payload),

  setServer: (serverBase: string): Promise<DesktopSetServerResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.setServer, serverBase),

  notify: (
    payload: DesktopNotificationPayload,
  ): Promise<{ shown: boolean }> =>
    ipcRenderer.invoke(IPC_CHANNELS.notify, payload),

  selectFile: (
    options?: DesktopSelectFileOptions,
  ): Promise<DesktopSelectFileResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.selectFile, options),

  saveFile: (
    payload: DesktopSaveFilePayload,
  ): Promise<DesktopSaveFileResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.saveFile, payload),

  print: (options?: DesktopPrintOptions): Promise<DesktopPrintResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.print, options),

  openExternal: (url: string): Promise<{ opened: boolean }> =>
    ipcRenderer.invoke(IPC_CHANNELS.openExternal, url),

  reload: (): Promise<{ reloaded: boolean }> =>
    ipcRenderer.invoke(IPC_CHANNELS.reload),

  quickAsk: (text: string): Promise<DesktopQuickAskResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.quickAsk, { text }),

  consumeQuickPrompt: (): Promise<string | null> =>
    ipcRenderer.invoke(IPC_CHANNELS.consumeQuickPrompt),

  consumePendingNavigation: (): Promise<string | null> =>
    ipcRenderer.invoke(IPC_CHANNELS.consumeNavigate),

  closeQuickInput: (): Promise<void> =>
    ipcRenderer.invoke(IPC_CHANNELS.closeQuickInput),

  closeSettings: (): Promise<void> =>
    ipcRenderer.invoke(IPC_CHANNELS.closeSettings),

  openSettings: (): Promise<void> =>
    ipcRenderer.invoke(IPC_CHANNELS.openSettings),

  onQuickPrompt: (callback: (text: string) => void): (() => void) =>
    subscribe<string>(IPC_CHANNELS.quickPrompt, (text) => {
      if (typeof text === 'string') {
        callback(text);
      }
    }),

  onNavigate: (callback: (payload: DesktopNavigatePayload) => void): (() => void) =>
    subscribe<DesktopNavigatePayload>(IPC_CHANNELS.navigate, (payload) => {
      if (payload && typeof payload.route === 'string') {
        callback(payload);
      }
    }),

  readConversationCache: (
    scopeKey: string,
  ): Promise<DesktopConversationCacheReadResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.readConversationCache, { scopeKey }),

  writeConversationCache: (payload: {
    cache: DesktopConversationCache;
    scopeKey: string;
  }): Promise<DesktopConversationCacheWriteResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.writeConversationCache, payload),

  clearConversationCache: (): Promise<{ removed: number }> =>
    ipcRenderer.invoke(IPC_CHANNELS.clearConversationCache),

  getStorageInfo: (): Promise<DesktopStorageInfo> =>
    ipcRenderer.invoke(IPC_CHANNELS.storageInfo),

  chooseStorageDir: (): Promise<DesktopChooseStorageDirResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.chooseStorageDir),

  openStorageDir: (): Promise<{ opened: boolean }> =>
    ipcRenderer.invoke(IPC_CHANNELS.openStorageDir),

  readFileForUpload: (filePath: string): Promise<DesktopReadFileResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.readFileForUpload, { path: filePath }),

  saveLocalAttachment: (payload: {
    attachmentId?: number;
    dataBase64: string;
    name: string;
  }): Promise<DesktopLocalAttachmentResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.saveLocalAttachment, payload),

  deleteLocalAttachment: (filePath: string): Promise<{ deleted: boolean }> =>
    ipcRenderer.invoke(IPC_CHANNELS.deleteLocalAttachment, { path: filePath }),

  revealLocalAttachment: (filePath: string): Promise<{ revealed: boolean }> =>
    ipcRenderer.invoke(IPC_CHANNELS.revealLocalAttachment, { path: filePath }),

  checkUpdate: (): Promise<DesktopUpdateCheckResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.checkUpdate),

  getUpdateStatus: (): Promise<DesktopUpdateStatus> =>
    ipcRenderer.invoke(IPC_CHANNELS.getUpdateStatus),

  onUpdateStatus: (callback: (status: DesktopUpdateStatus) => void): (() => void) =>
    subscribe(IPC_CHANNELS.updateStatus, callback),

  downloadUpdate: (): Promise<void> => ipcRenderer.invoke(IPC_CHANNELS.downloadUpdate),

  installUpdate: (): Promise<void> => ipcRenderer.invoke(IPC_CHANNELS.installUpdate),

  listScannerDevices: (): Promise<DesktopScannerStatus> =>
    ipcRenderer.invoke(IPC_CHANNELS.scannerStatus),

  scanDocuments: (options: DesktopScanOptions): Promise<DesktopScanResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.scannerScan, options),

  listSerialPorts: (): Promise<DesktopSerialStatus> =>
    ipcRenderer.invoke(IPC_CHANNELS.serialList),

  selectSerialPort: (path: string): Promise<void> =>
    ipcRenderer.invoke(IPC_CHANNELS.serialSelect, { path }),

  listPrinters: (): Promise<DesktopPrinter[]> =>
    ipcRenderer.invoke(IPC_CHANNELS.printerList),

  printTestPage: (
    deviceName?: string,
  ): Promise<DesktopPrintResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.printerTest, { deviceName }),
};

contextBridge.exposeInMainWorld('yudaoDesktop', desktopBridge);

// 端侧工具宿主桥：独立命名空间，便于 renderer 端能力检测（window.yudaoDesktopTools）
const desktopToolsBridge = {
  listTools: (): Promise<DesktopToolListResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.toolList),

  invokeTool: (payload: DesktopToolInvokePayload): Promise<DesktopToolInvokeResult> =>
    ipcRenderer.invoke(IPC_CHANNELS.toolInvoke, payload),

  cancelTool: (callId: string): Promise<{ canceled: boolean }> =>
    ipcRenderer.invoke(IPC_CHANNELS.toolCancel, { callId }),

  resolvePermission: (
    callId: string,
    approved: boolean,
  ): Promise<{ resolved: boolean }> =>
    ipcRenderer.invoke(IPC_CHANNELS.toolPermissionResolve, { callId, approved }),

  onPermissionRequest: (
    callback: (request: DesktopToolPermissionRequest) => void,
  ): (() => void) =>
    subscribe<DesktopToolPermissionRequest>(
      IPC_CHANNELS.toolPermissionRequest,
      (request) => {
        if (request && typeof request.tool === 'string') {
          callback(request);
        }
      },
    ),

  // 端侧工具反向回调链路（P2）：renderer 同步登录凭据并订阅链路状态
  setAgentLinkCredentials: (
    credentials: { token: string; tenantId: number } | null,
  ): Promise<{ accepted: boolean }> =>
    ipcRenderer.invoke(IPC_CHANNELS.agentLinkSetCredentials, credentials),

  onAgentLinkStatus: (callback: (status: AgentLinkStatus) => void): (() => void) =>
    subscribe<AgentLinkStatus>(IPC_CHANNELS.agentLinkStatus, (status) => {
      if (status && typeof status.state === 'string') {
        callback(status);
      }
    }),

  getAgentLinkStatus: (): Promise<AgentLinkStatus> =>
    ipcRenderer.invoke(IPC_CHANNELS.agentLinkGetStatus),
};

contextBridge.exposeInMainWorld('yudaoDesktopTools', desktopToolsBridge);

try {
  const runtimeConfig = ipcRenderer.sendSync(
    IPC_CHANNELS.getRuntimeConfig,
  ) as DesktopRuntimeConfig | null;
  if (runtimeConfig?.apiURL && runtimeConfig.agentV2ApiURL) {
    contextBridge.exposeInMainWorld('__EDU_DESKTOP_RUNTIME__', runtimeConfig);
  }
} catch (error) {
  console.warn('[desktop] 运行时接口地址读取失败', error);
}

