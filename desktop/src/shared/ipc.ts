export const IPC_CHANNELS = {
  getInfo: 'desktop:get-info',
  getConfig: 'desktop:get-config',
  getRuntimeConfig: 'desktop:get-runtime-config',
  getSettings: 'desktop:get-settings',
  updateSettings: 'desktop:update-settings',
  setServer: 'desktop:set-server',
  notify: 'desktop:notify',
  selectFile: 'desktop:select-file',
  saveFile: 'desktop:save-file',
  print: 'desktop:print',
  openExternal: 'desktop:open-external',
  reload: 'desktop:reload',
  quickAsk: 'desktop:quick-ask',
  consumeQuickPrompt: 'desktop:consume-quick-prompt',
  consumeNavigate: 'desktop:consume-navigate',
  closeQuickInput: 'desktop:close-quick-input',
  closeSettings: 'desktop:close-settings',
  openSettings: 'desktop:open-settings',
  quickPrompt: 'desktop:quick-prompt',
  navigate: 'desktop:navigate',
  readConversationCache: 'desktop:read-conversation-cache',
  writeConversationCache: 'desktop:write-conversation-cache',
  clearConversationCache: 'desktop:clear-conversation-cache',
  storageInfo: 'desktop:storage-info',
  memoryInfo: 'desktop:memory-info',
  trimMemory: 'desktop:trim-memory',
  // main -> renderer 推送：主进程要求渲染进程主动回收内存
  trimMemoryRequest: 'desktop:trim-memory-request',
  chooseStorageDir: 'desktop:choose-storage-dir',
  openStorageDir: 'desktop:open-storage-dir',
  readFileForUpload: 'desktop:read-file-for-upload',
  saveLocalAttachment: 'desktop:save-local-attachment',
  deleteLocalAttachment: 'desktop:delete-local-attachment',
  revealLocalAttachment: 'desktop:reveal-local-attachment',
  checkUpdate: 'desktop:check-update',
  downloadUpdate: 'desktop:download-update',
  getUpdateStatus: 'desktop:get-update-status',
  installUpdate: 'desktop:install-update',
  updateStatus: 'desktop:update-status',
  scannerStatus: 'desktop:scanner-status',
  scannerScan: 'desktop:scanner-scan',
  serialList: 'desktop:serial-list',
  serialSelect: 'desktop:serial-select',
  printerList: 'desktop:printer-list',
  printerTest: 'desktop:printer-test',
  whiteboardVideoSignChallenge: 'desktop:whiteboard-video-sign-challenge',
  toolList: 'desktop:tool-list',
  toolInvoke: 'desktop:tool-invoke',
  toolCancel: 'desktop:tool-cancel',
  toolPermissionResolve: 'desktop:tool-permission-resolve',
  // main -> renderer 推送：工具授权请求（P2 可替换为应用内授权 UI）
  toolPermissionRequest: 'desktop:tool-permission-request',
  // 端侧工具反向回调通道（P2）：main 进程与 agent-v2 云端编排器的 WebSocket 长连接
  agentLinkSetCredentials: 'desktop:agent-link-set-credentials',
  agentLinkStatus: 'desktop:agent-link-status',
  agentLinkGetStatus: 'desktop:agent-link-get-status',
} as const;

// 云端 ⇄ 桌面端链路状态（推送 + 主动查询共用）
export interface AgentLinkStatus {
  state: 'offline' | 'connecting' | 'online' | 'error';
  detail?: string;
  server?: string;
  updatedAt: string;
}

export interface DesktopWhiteboardVideoChallenge {
  nonce: string;
  purpose: 'start' | 'playback';
  resourceId: number;
}

export interface DesktopWhiteboardVideoProof {
  signature: string;
}

export interface DesktopMemoryInfo {
  /** 原生模块是否可用；false 时只返回 V8 堆指标 */
  native: boolean;
  /** 主进程 RSS（字节） */
  residentBytes: number;
  /** 主进程峰值 RSS（字节） */
  peakResidentBytes: number;
  /** 主进程 V8 堆已用（字节） */
  heapUsedBytes: number;
  /** 主进程 V8 堆上限（字节） */
  heapTotalBytes: number;
  /** 全部 Electron 进程工作集合计（字节） */
  totalWorkingSetBytes: number;
  processes: DesktopMemoryProcess[];
  rendererHeapUsedBytes?: number;
}

export interface DesktopMemoryProcess {
  pid: number;
  type: string;
  name?: string;
  workingSetBytes: number;
}

export interface DesktopAppInfo {
  arch: string;
  isDesktop: true;
  isPackaged: boolean;
  platform: string;
  version: string;
}

export interface DesktopClientConfig {
  configPath: string;
  serverBase: string;
}

export interface DesktopRuntimeConfig {
  agentV2ApiURL: string;
  apiURL: string;
}

export interface DesktopSettings {
  closeToTray: boolean;
  launchAtLogin: boolean;
  quickInputShortcut: string;
  serverBase: string;
}

export interface DesktopUpdateSettingsPayload {
  closeToTray?: boolean;
  launchAtLogin?: boolean;
  quickInputShortcut?: string;
}

export interface DesktopNotificationPayload {
  body?: string;
  route?: string;
  title: string;
}

export interface DesktopNavigatePayload {
  route: string;
}

export interface DesktopFileFilter {
  extensions: string[];
  name: string;
}

export interface DesktopSelectFileOptions {
  filters?: DesktopFileFilter[];
  multi?: boolean;
}

export interface DesktopSaveFilePayload {
  content: string;
  defaultPath?: string;
  filters?: DesktopFileFilter[];
}

export interface DesktopSaveFileResult {
  canceled: boolean;
  filePath?: string;
}

export interface DesktopSelectFileResult {
  canceled: boolean;
  filePaths: string[];
}

export interface DesktopSetServerResult {
  serverBase: string;
}

export interface DesktopQuickAskPayload {
  text: string;
}

export interface DesktopQuickAskResult {
  accepted: boolean;
}

export interface DesktopConversationCache {
  conversations: unknown[];
  lastActiveConversationId?: number;
  messages: Record<string, unknown[]>;
  updatedAt: number;
}

export interface DesktopConversationCacheReadResult {
  cache: DesktopConversationCache | null;
  encrypted: boolean;
  path: string;
  size: number;
}

export interface DesktopConversationCacheWriteResult {
  encrypted: boolean;
  path: string;
  size: number;
}

export interface DesktopStorageInfo {
  bytes: number;
  encrypted: boolean;
  encryption: string;
  encryptionAvailable: boolean;
  files: number;
  path: string;
}

export interface DesktopReadFileResult {
  dataBase64: string;
  name: string;
  /** 原生模块计算的 SHA-256，用于附件去重与完整性校验 */
  sha256?: string;
  size: number;
  type: string;
}

export interface DesktopLocalAttachmentResult {
  path: string;
  size: number;
}

export interface DesktopChooseStorageDirResult {
  canceled: boolean;
  info: DesktopStorageInfo;
}

export interface DesktopUpdateCheckResult {
  downloadInApp?: boolean;
  checkedAt: number;
  currentVersion: string;
  downloadUrl?: string;
  error?: string;
  hasUpdate: boolean;
  latestVersion?: string;
  notes?: string;
  publishedAt?: string;
}

export type DesktopUpdateStatus =
  | { state: 'idle' }
  | { state: 'downloading'; percent?: number; version: string }
  | { state: 'ready'; version: string }
  | { state: 'error'; message: string };

export type DesktopScannerBackend = 'naps2' | 'none' | 'sane';

export type DesktopScanSource = 'adf' | 'auto' | 'duplex' | 'flatbed';

export interface DesktopScannerDevice {
  backend: Exclude<DesktopScannerBackend, 'none'>;
  driver: string;
  id: string;
  name: string;
}

export interface DesktopScannerStatus {
  available: boolean;
  backend: DesktopScannerBackend;
  devices: DesktopScannerDevice[];
  error?: string;
  hint?: string;
}

export interface DesktopScanOptions {
  deviceId: string;
  dpi?: number;
  source?: DesktopScanSource;
}

export interface DesktopScanFile {
  dataBase64: string;
  mimeType: string;
  name: string;
  size: number;
}

export interface DesktopScanResult {
  deviceName: string;
  files: DesktopScanFile[];
  warnings: string[];
}

export interface DesktopSerialPort {
  locationId?: string;
  manufacturer?: string;
  path: string;
  pnpId?: string;
  productId?: string;
  serialNumber?: string;
  vendorId?: string;
}

export interface DesktopSerialStatus {
  available: boolean;
  ports: DesktopSerialPort[];
  error?: string;
  hint?: string;
}

export interface DesktopPrinter {
  description: string;
  displayName: string;
  isDefault: boolean;
  name: string;
}

export interface DesktopPrintOptions {
  deviceName?: string;
  silent?: boolean;
}

export interface DesktopPrintResult {
  failureReason?: string;
  success: boolean;
}

// ---------------------------------------------------------------------------
// 端侧工具宿主（P1）：对齐 agent-v2 ToolSpec 的风险分级模型
// risk: READ 仅读、PROPOSE 需用户逐次授权
// ---------------------------------------------------------------------------

export type DesktopToolRisk = 'PROPOSE' | 'READ';

export interface DesktopToolSpec {
  code: string;
  category: string;
  risk: DesktopToolRisk;
  description: string;
  parameters: string[];
  /** 最长执行毫秒数，超时自动失败 */
  timeoutMs?: number;
  /** 是否支持 toolCancel 取消 */
  cancellable?: boolean;
}

export interface DesktopToolInvokePayload {
  callId: string;
  tool: string;
  args?: unknown;
}

export interface DesktopToolInvokeResult {
  callId: string;
  ok: boolean;
  data?: unknown;
  error?: string;
  canceled?: boolean;
  durationMs: number;
}

export interface DesktopToolPermissionRequest {
  callId: string;
  tool: string;
  risk: DesktopToolRisk;
  summary: string;
  /** 授权截止时间（ISO）；超时后主进程自动拒绝 */
  expiresAt?: string;
}

export interface DesktopToolListResult {
  tools: DesktopToolSpec[];
  /** 文件类工具的白名单根目录（绝对路径） */
  whitelist: string[];
}
