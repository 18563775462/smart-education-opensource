import { requestClient } from '#/api/request';
import { getDesktopBridge } from '#/desktop';

const API = '/education/whiteboard-video';
export const WEB_REPLAY_QUALITY = 360;

export interface WhiteboardVideo {
  chunkCount: number;
  finishedAt?: string;
  id: number;
  liveStartIndex?: number | null;
  liveStartOffset?: number | null;
  mimeType: string;
  qualities: number[];
  sessionId: number;
  startedAt: string;
  status: 'FAILED' | 'LIVE' | 'PROCESSING' | 'READY';
  whiteboardId: number;
}

export function videoErrorMessage(error: unknown, fallback: string) {
  if (error && typeof error === 'object') {
    if ('msg' in error && typeof error.msg === 'string') return error.msg;
    if ('message' in error && typeof error.message === 'string') return error.message;
  }
  return fallback;
}

async function desktopProof(purpose: 'playback' | 'start', resourceId: number) {
  const bridge = getDesktopBridge();
  if (!bridge?.signWhiteboardVideoChallenge) {
    throw new Error('请安装支持白板视频直播的新版桌面端');
  }
  const { nonce } = await requestClient.get<{ nonce: string }>(`${API}/desktop-challenge`, {
    params: { purpose, resourceId },
  });
  const { signature } = await bridge.signWhiteboardVideoChallenge({ nonce, purpose, resourceId });
  return { nonce, signature };
}

export async function startWhiteboardVideo(sessionId: number, mimeType: string) {
  return requestClient.post<WhiteboardVideo>(`${API}/start`, {
    ...await desktopProof('start', sessionId), mimeType, sessionId,
  });
}

export function uploadWhiteboardVideoChunk(recordingId: number, index: number, file: Blob) {
  const body = new FormData();
  body.append('recordingId', String(recordingId));
  body.append('index', String(index));
  body.append('file', file, `segment-${index}.webm`);
  return requestClient.post<boolean>(`${API}/chunk`, body, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 12_000,
  });
}

export function finishWhiteboardVideo(recordingId: number, chunkCount: number) {
  return requestClient.post<WhiteboardVideo>(`${API}/finish`, { chunkCount, recordingId });
}

export function getWhiteboardVideoStatus(sessionId: number, signal?: AbortSignal) {
  return requestClient.get<WhiteboardVideo | null>(`${API}/status`, {
    params: { sessionId }, signal, timeout: 10_000,
  });
}

export function getWhiteboardLiveInit(recordingId: number, signal: AbortSignal) {
  return requestClient.download(`${API}/live-init`, { params: { recordingId }, signal });
}

export function getWhiteboardLiveChunk(recordingId: number, index: number, signal: AbortSignal) {
  return requestClient.download(`${API}/chunk`, { params: { index, recordingId }, signal });
}

export function getWhiteboardVideoReplays(whiteboardId: number, signal: AbortSignal) {
  return requestClient.get<WhiteboardVideo[]>(`${API}/replays`, { params: { whiteboardId }, signal });
}

export async function getWhiteboardReplayCounts(whiteboardIds: number[]) {
  if (!whiteboardIds.length) return {};
  return requestClient.post<Record<number, number>>(`${API}/replay-availability`, { whiteboardIds });
}

export async function getWhiteboardPlaybackUrl(recordingId: number, quality: number) {
  const proof = quality > WEB_REPLAY_QUALITY ? await desktopProof('playback', recordingId) : {};
  const { ticket } = await requestClient.post<{ ticket: string }>(`${API}/playback-ticket`, {
    ...proof, quality, recordingId,
  });
  return requestClient.instance.getUri({ url: `${API}/playback`, params: { quality, recordingId, ticket } });
}
