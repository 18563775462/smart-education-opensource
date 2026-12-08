import {
  app,
  session,
  shell,
  systemPreferences,
  type BrowserWindow,
  type IpcMainInvokeEvent,
} from 'electron';

import { DEFAULT_SERVER_BASE } from './config';
import { loadSerial } from './devices';
import { APP_ORIGIN, isDevMode, type createRenderer } from './renderer';
import type { createWindows } from './windows';
import {
  installWhiteboardDisplayCapture,
  signWhiteboardMediaTicket,
  whiteboardHighPlaybackTicket,
  whiteboardVideoPage,
} from './whiteboard-video';

export function registerMainWindowSecurity(
  win: BrowserWindow,
  isTrustedUrl: (url: string) => boolean,
): void {
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (/^https?:/i.test(url)) {
      void shell.openExternal(url);
    }
    return { action: 'deny' };
  });

  win.webContents.on('will-navigate', (event, url) => {
    if (url.startsWith('data:') || url.startsWith('devtools://')) {
      return;
    }
    if (isTrustedUrl(url)) {
      return;
    }
    event.preventDefault();
    if (/^https?:/i.test(url)) {
      void shell.openExternal(url);
    }
  });
}

export function restrictLocalWindow(win: BrowserWindow): void {
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  win.webContents.on('will-navigate', (event, url) => {
    if (!url.startsWith('file://')) {
      event.preventDefault();
    }
  });
}

export function createSecurity(options: {
  getServerBase: () => string;
  captureAgentLinkCredentials: (headers: Record<string, string>) => void;
  renderer: ReturnType<typeof createRenderer>;
  windows: ReturnType<typeof createWindows>;
}) {
  const { captureAgentLinkCredentials, windows } = options;
  const { isTrustedUrl } = options.renderer;
  let preferredSerialPort: string | null = null;

  /**
   * 内置前端以 app:// 协议加载，浏览器会将请求视为跨域。
   * 仅对已配置的服务地址补充 CORS 响应头，避免影响其它外部页面。
   */
  function installCorsHeaders(): void {
    session.defaultSession.webRequest.onHeadersReceived((details, callback) => {
      const serverBase = options.getServerBase().replace(/\/+$/, '');
      if (!serverBase || !details.url.startsWith(`${serverBase}/`)) {
        callback({ responseHeaders: details.responseHeaders });
        return;
      }
      const skip = new Set([
        'access-control-allow-credentials',
        'access-control-allow-headers',
        'access-control-allow-methods',
        'access-control-allow-origin',
        'access-control-expose-headers',
        'access-control-max-age',
      ]);
      const headers: Record<string, string[]> = {};
      for (const [key, value] of Object.entries(details.responseHeaders ?? {})) {
        if (!skip.has(key.toLowerCase())) {
          headers[key] = value;
        }
      }
      headers['Access-Control-Allow-Origin'] = [APP_ORIGIN];
      headers['Access-Control-Allow-Methods'] = [
        'GET, POST, PUT, DELETE, PATCH, OPTIONS',
      ];
      headers['Access-Control-Allow-Headers'] = [
        'Authorization, Content-Type, Accept, Accept-Language, tenant-id, visit-tenant-id, X-Requested-With, Cache-Control, Pragma, isEncrypt',
      ];
      headers['Access-Control-Expose-Headers'] = [
        'Content-Disposition, Content-Type, encrypt-key',
      ];
      headers['Access-Control-Max-Age'] = ['86400'];
      callback({ responseHeaders: headers });
    });
  }

  function isWhiteboardPresentation(webContents: Electron.WebContents | null): boolean {
    if (!windows.mainWindow || windows.mainWindow.isDestroyed() || webContents !== windows.mainWindow.webContents) {
      return false;
    }
    const url = webContents.getURL();
    return isTrustedUrl(url) && whiteboardVideoPage(url) === 'start';
  }

  /**
   * 判定媒体采集的用途，用于替代「是否白板页」的单一判断。
   *
   * 之前 media 权限只有两条路：白板页走强校验，其余页面落到
   * `allowedPermissions.has('media')` 的宽松放行。这导致 IM 通话页虽然
   * 不在白板路由上，却同样能开摄像头——权限意图完全隐式，新增页面会
   * 意外继承宽策略。这里把用途显式化：
   *   whiteboard → 只允许纯音频（直播讲解）
   *   im         → 允许音频与视频（语音消息、通话）
   *   null       → 一律拒绝
   */
  function mediaPurposeOf(webContents: Electron.WebContents | null): 'im' | 'whiteboard' | null {
    if (!webContents || webContents.isDestroyed()) {
      return null;
    }
    const url = webContents.getURL();
    if (!isTrustedUrl(url)) {
      return null;
    }
    if (whiteboardVideoPage(url) === 'start') {
      return 'whiteboard';
    }
    // IM 即时通讯：语音消息录制与音视频通话。
    try {
      const route = new URL(url).hash.startsWith('#/')
        ? new URL(url).hash.slice(1).split(/[?#]/, 1)[0]
        : new URL(url).pathname;
      if (route === '/im/home' || route.startsWith('/im/home/')) {
        return 'im';
      }
    } catch {
      return null;
    }
    return null;
  }

  function configurePermissions(): void {
    const allowedPermissions = new Set<string>([
      'notifications',
      // 只开放「净化写入」；读取剪贴板由主进程 clipboard.read 工具承担并审计，
      // 不在渲染层开放 clipboard-read，避免任意可信页面静默读取剪贴板。
      'clipboard-sanitized-write',
      'fullscreen',
      'pointerLock',
      // Web Serial 的权限检查由 serial 权限管理，缺少该项会导致 requestPort 直接失败。
      'serial',
    ]);

    session.defaultSession.setPermissionRequestHandler(
      (webContents, permission, callback, details) => {
        const purpose = mediaPurposeOf(webContents);
        const isPresentation = purpose === 'whiteboard';
        const isTrustedFrame =
          Boolean(details.isMainFrame) && isTrustedUrl(details.requestingUrl);

        if (permission === 'display-capture') {
          callback(isPresentation && isTrustedFrame);
          return;
        }

        if (permission === 'media') {
          if (!purpose || !isTrustedFrame) {
            callback(false);
            return;
          }
          const mediaTypes =
            'mediaTypes' in details && Array.isArray(details.mediaTypes)
              ? details.mediaTypes
              : [];
          const wantsAudio = mediaTypes.includes('audio');
          const wantsVideo = mediaTypes.includes('video');
          // 白板直播只采集讲解声音；摄像头仅 IM 通话可用。
          if (purpose === 'whiteboard' && (!wantsAudio || wantsVideo)) {
            callback(false);
            return;
          }
          if (!wantsAudio && !wantsVideo) {
            callback(false);
            return;
          }
          if (process.platform !== 'darwin') {
            callback(true);
            return;
          }
          const requestUrl = webContents.getURL();
          // 统一走系统授权：一次 askForMediaAccess 覆盖本次请求涉及的类型。
          const ask = wantsVideo
            ? Promise.all([
              systemPreferences.askForMediaAccess('microphone'),
              systemPreferences.askForMediaAccess('camera'),
            ]).then(([mic, camera]) => mic && camera)
            : systemPreferences.askForMediaAccess('microphone');
          void ask.then(
            (granted) => callback(
              granted && !webContents.isDestroyed() &&
              webContents.getURL() === requestUrl &&
              mediaPurposeOf(webContents) === purpose,
            ),
            () => callback(false),
          );
          return;
        }

        callback(allowedPermissions.has(permission) && isTrustedUrl(webContents.getURL()));
      },
    );

    session.defaultSession.setPermissionCheckHandler(
      (webContents, permission, requestingOrigin, details) => {
        const purpose = mediaPurposeOf(webContents);
        const isPresentation = purpose === 'whiteboard';
        const isTrustedFrame =
          Boolean(details.isMainFrame) && isTrustedUrl(requestingOrigin);

        if (permission === 'display-capture') {
          return isPresentation && isTrustedFrame;
        }

        if (permission === 'media') {
          if (!purpose || !isTrustedFrame) {
            return false;
          }
          const mediaType = details.mediaType;
          // details.mediaType 的取值是 audio / video / unknown（摄像头对应 video）。
          if (purpose === 'whiteboard' && mediaType !== 'audio') {
            return false;
          }
          if (process.platform !== 'darwin') {
            return true;
          }
          if (mediaType === 'video') {
            return systemPreferences.getMediaAccessStatus('camera') === 'granted';
          }
          return systemPreferences.getMediaAccessStatus('microphone') === 'granted';
        }

        return allowedPermissions.has(permission) && isTrustedUrl(requestingOrigin);
      },
    );

    installWhiteboardDisplayCapture(session.defaultSession, () => windows.mainWindow, isTrustedUrl);

    // Electron 不会自动选择串口；默认选中第一个可用端口，作为本地扫描桥不可用时的回退。
    session.defaultSession.on(
      'select-serial-port',
      (event, portList, webContents, callback) => {
        event.preventDefault();
        if (!isTrustedUrl(webContents.getURL())) {
          callback('');
          return;
        }
        if (!portList.length) {
          console.warn('[desktop] 未发现可用串口，Web Serial 请求已取消');
          callback('');
          return;
        }
        const preferred = preferredSerialPort;
        preferredSerialPort = null;
        if (preferred) {
          void loadSerial().then((module) => {
            const matched = module.findSerialPort(portList, preferred);
            if (!matched) {
              console.warn(
                `[desktop] 未找到用户选择的串口 ${preferred}，已取消本次请求`,
              );
              callback('');
              return;
            }
            callback(matched.portId);
          });
          return;
        }
        callback(portList[0]?.portId ?? '');
      },
    );
  }

  function assertDeviceSender(event: IpcMainInvokeEvent): void {
    const allowed = [windows.mainWindow, windows.settingsWindow].some(
      (window) =>
        window && !window.isDestroyed() && event.sender === window.webContents,
    );
    if (!allowed) {
      throw new Error('非法调用');
    }
  }

  function canAuthorizeWhiteboardVideo(
    webContents: Electron.WebContents | undefined,
    frame: Electron.WebFrameMain | null | undefined,
    purpose: 'start' | 'playback',
  ): boolean {
    if (
      !windows.mainWindow ||
      windows.mainWindow.isDestroyed() ||
      !webContents ||
      webContents !== windows.mainWindow.webContents ||
      !frame ||
      frame.isDestroyed() ||
      frame !== webContents.mainFrame ||
      !isTrustedUrl(frame.url) ||
      whiteboardVideoPage(frame.url) !== purpose
    ) {
      return false;
    }

    // Changing the server in renderer settings must not authorize another origin to use this key.
    const server = new URL(options.getServerBase());
    const approvedServer = new URL(process.env.AGENT_DESKTOP_SERVER || DEFAULT_SERVER_BASE);
    const devLoopback = isDevMode() && ['localhost', '127.0.0.1', '[::1]'].includes(server.hostname);
    return server.origin === approvedServer.origin && (server.protocol === 'https:' || devLoopback);
  }

  function desktopMediaTicket(details: Electron.OnBeforeSendHeadersListenerDetails): string | null {
    if (
      details.resourceType !== 'media' ||
      (details.method !== 'GET' && details.method !== 'HEAD') ||
      (details.initiatorOrigin && !isTrustedUrl(details.initiatorOrigin)) ||
      !canAuthorizeWhiteboardVideo(details.webContents, details.frame, 'playback')
    ) {
      return null;
    }
    return whiteboardHighPlaybackTicket(details.url, options.getServerBase());
  }

  // A session has one onBeforeSendHeaders listener, shared by Agent V2 and whiteboard playback.
  function installRequestHeadersHandler(): void {
    const desktopProofHeader = 'X-Whiteboard-Desktop-Media-Proof';
    session.defaultSession.webRequest.onBeforeSendHeaders(async (details, callback) => {
      const requestHeaders = details.requestHeaders;
      const serverBase = options.getServerBase().replace(/\/+$/, '');
      if (serverBase && details.url.startsWith(`${serverBase}/agent-v2-api/`)) {
        const headers: Record<string, string> = {};
        for (const [key, value] of Object.entries(requestHeaders)) {
          headers[key.toLowerCase()] = value;
        }
        captureAgentLinkCredentials(headers);
      }

      // Strip renderer-supplied proofs and do not carry a generated proof across redirects.
      for (const name of Object.keys(requestHeaders)) {
        if (name.toLowerCase() === desktopProofHeader.toLowerCase()) {
          delete requestHeaders[name];
        }
      }
      try {
        const ticket = desktopMediaTicket(details);
        if (ticket) {
          const proof = await signWhiteboardMediaTicket(ticket, app.getPath('userData'));
          if (desktopMediaTicket(details) === ticket) {
            requestHeaders[desktopProofHeader] = proof;
          }
        }
      } catch {
        // Without a valid local proof, the backend denies high-quality playback.
      }
      callback({ requestHeaders });
    });
  }

  async function clearLoginAndReload(): Promise<void> {
    const origin = options.renderer.trustedOrigin();
    if (origin) {
      await session.defaultSession.clearStorageData({
        ...(origin === APP_ORIGIN ? {} : { origin }),
        storages: ['cookies', 'localstorage', 'indexdb', 'serviceworkers', 'cachestorage'],
      });
    }
    windows.reloadMainWindow();
  }

  return {
    assertDeviceSender,
    canAuthorizeWhiteboardVideo,
    clearLoginAndReload,
    configurePermissions,
    installCorsHeaders,
    installRequestHeadersHandler,
    selectSerialPort(path: string) {
      preferredSerialPort = path;
    },
  };
}
