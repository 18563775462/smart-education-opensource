import { createPrivateKey, sign } from 'node:crypto';
import { open } from 'node:fs/promises';
import path from 'node:path';
import { dialog, type BrowserWindow, type Session } from 'electron';

import type {
  DesktopWhiteboardVideoChallenge,
  DesktopWhiteboardVideoProof,
} from '../shared/ipc';

const PRESENT_ROUTE = /^\/edu\/teaching\/whiteboard\/present\/[1-9]\d*\/?$/;
// 编辑白板页与课堂演示页一样可以直接开播，两者都只允许分享当前应用窗口
const EDITOR_ROUTE = /^\/edu\/teaching\/whiteboard\/editor\/[1-9]\d*\/?$/;
const REPLAY_ROUTE = /^\/edu\/teaching\/whiteboard\/video-replay\/[1-9]\d*\/?$/;
const TOKEN_PATTERN = /^[A-Za-z0-9_-]{43}$/;
const HIGH_PLAYBACK_QUALITIES = new Set(['720', '1080', '1440', '2160']);
const KEY_FILE_NAME = 'whiteboard-video-private-key.pem';

export function whiteboardVideoPage(
  url: string,
): DesktopWhiteboardVideoChallenge['purpose'] | null {
  const { hash } = new URL(url);
  // 内置前端以 app://edu-agent/index.html/#/... 打开，new URL() 解析出的 pathname
  // 会带上结尾斜杠（/index.html/），必须归一化，否则白板路由会被判为普通页面。
  const pathname = new URL(url).pathname.replace(/\/+$/, '') || '/';
  const usesHashRoute =
    (pathname === '/' || pathname === '/index.html') && hash.startsWith('#/');
  const route = usesHashRoute ? hash.slice(1).split(/[?#]/, 1)[0] : pathname;
  if (PRESENT_ROUTE.test(route) || EDITOR_ROUTE.test(route)) {
    return 'start';
  }
  if (REPLAY_ROUTE.test(route)) {
    return 'playback';
  }
  return null;
}

export function installWhiteboardDisplayCapture(
  session: Session,
  getMainWindow: () => BrowserWindow | null,
  isTrustedUrl: (url: string) => boolean,
): void {
  let awaitingConfirmation = false;
  // This session handler must run on every platform, including macOS with a system picker.
  session.setDisplayMediaRequestHandler(async (request, callback) => {
    const win = getMainWindow();
    const frame = request.frame;
    if (
      awaitingConfirmation ||
      !win ||
      win.isDestroyed() ||
      !win.isFocused() ||
      !frame ||
      frame !== win.webContents.mainFrame ||
      !request.userGesture ||
      !request.videoRequested ||
      request.audioRequested ||
      !isTrustedUrl(request.securityOrigin) ||
      !isTrustedUrl(frame.url) ||
      whiteboardVideoPage(frame.url) !== 'start'
    ) {
      callback({});
      return;
    }

    const requestUrl = frame.url;
    let streams: Electron.Streams = {};
    awaitingConfirmation = true;
    try {
      const { response } = await dialog.showMessageBox(win, {
        buttons: ['分享此窗口', '取消'],
        cancelId: 1,
        defaultId: 1,
        detail: '直播期间，观众将看到此应用窗口。你可以在课堂演示页面停止直播。',
        message: '是否分享当前应用窗口？',
        title: '白板视频直播',
        type: 'question',
      });
      if (
        response === 0 &&
        !win.isDestroyed() &&
        win.isVisible() &&
        !win.isMinimized() &&
        frame === win.webContents.mainFrame &&
        frame.url === requestUrl &&
        isTrustedUrl(frame.url)
      ) {
        streams = { video: { id: win.getMediaSourceId(), name: win.getTitle() } };
      }
    } catch (error) {
      console.warn('[desktop] 白板窗口共享授权失败', error);
    } finally {
      awaitingConfirmation = false;
    }

    try {
      if (!frame.isDestroyed()) {
        callback(streams);
      }
    } catch {
      // Electron can invalidate the pending request while the dialog is open.
    }
  }, { useSystemPicker: false });
}

export function parseWhiteboardVideoChallenge(value: unknown): DesktopWhiteboardVideoChallenge {
  const challenge = value as Partial<DesktopWhiteboardVideoChallenge> | null;
  if (
    !challenge ||
    typeof challenge.nonce !== 'string' ||
    !TOKEN_PATTERN.test(challenge.nonce) ||
    (challenge.purpose !== 'start' && challenge.purpose !== 'playback') ||
    typeof challenge.resourceId !== 'number' ||
    !Number.isSafeInteger(challenge.resourceId) ||
    challenge.resourceId <= 0
  ) {
    throw new Error('白板视频身份验证请求格式错误');
  }
  return { nonce: challenge.nonce, purpose: challenge.purpose, resourceId: challenge.resourceId };
}

export async function signWhiteboardVideoChallenge(
  challenge: DesktopWhiteboardVideoChallenge,
  userDataPath: string,
): Promise<DesktopWhiteboardVideoProof> {
  const { nonce, purpose, resourceId } = challenge;
  const signature = await signInstallationProof(
    `whiteboard-video:v1\n${nonce}\n${purpose}\n${resourceId}`,
    userDataPath,
  );
  return { signature };
}

export function whiteboardHighPlaybackTicket(url: string, serverBase: string): string | null {
  const endpoint = new URL(`${serverBase}/admin-api/education/whiteboard-video/playback`);
  const request = new URL(url);
  if (
    request.origin !== endpoint.origin ||
    request.pathname !== endpoint.pathname ||
    request.username ||
    request.password ||
    request.searchParams.size !== 3
  ) {
    return null;
  }
  const recordingId = request.searchParams.get('recordingId');
  const quality = request.searchParams.get('quality');
  const ticket = request.searchParams.get('ticket');
  return recordingId && /^[1-9]\d*$/.test(recordingId) &&
    quality && HIGH_PLAYBACK_QUALITIES.has(quality) &&
    ticket && TOKEN_PATTERN.test(ticket) ? ticket : null;
}

export function signWhiteboardMediaTicket(ticket: string, userDataPath: string): Promise<string> {
  return signInstallationProof(`whiteboard-video:media:v1\n${ticket}`, userDataPath);
}

async function signInstallationProof(message: string, userDataPath: string): Promise<string> {
  const keyPath = process.env.AGENT_DESKTOP_WHITEBOARD_PRIVATE_KEY_PATH?.trim() ||
    path.join(userDataPath, KEY_FILE_NAME);
  try {
    const file = await open(keyPath, 'r');
    try {
      const stat = await file.stat();
      if (!stat.isFile() || stat.size > 4096 || (process.platform !== 'win32' && (stat.mode & 0o077) !== 0)) {
        throw new Error('Invalid installation key file');
      }
      const key = createPrivateKey(await file.readFile());
      if (key.asymmetricKeyType !== 'ed25519') {
        throw new Error('Invalid installation key algorithm');
      }
      return sign(null, Buffer.from(message, 'utf8'), key).toString('base64url');
    } finally {
      await file.close();
    }
  } catch {
    throw new Error('桌面客户端身份密钥不可用，请联系管理员配置');
  }
}
