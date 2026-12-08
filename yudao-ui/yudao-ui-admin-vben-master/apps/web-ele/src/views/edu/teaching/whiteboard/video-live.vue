<script lang="ts" setup>
import type { WhiteboardVideo } from './video-api';

import { onBeforeUnmount, ref, shallowRef, watch } from 'vue';

import { ElButton, ElTag } from 'element-plus';

import { getWhiteboardLiveChunk, getWhiteboardLiveInit, getWhiteboardVideoStatus } from './video-api';

const props = defineProps<{ sessionId: number }>();
const live = shallowRef<WhiteboardVideo>();
const video = ref<HTMLVideoElement>();
const watching = ref(false);
const connecting = ref(false);
const playerError = ref('');
let stream: AbortController | undefined;
let mediaUrl = '';

function waitForEvent(target: EventTarget, event: string, signal: AbortSignal, action?: () => void) {
  return new Promise<void>((resolve, reject) => {
    function finish(error?: unknown) {
      target.removeEventListener(event, success);
      target.removeEventListener('error', failed);
      signal.removeEventListener('abort', aborted);
      if (error) reject(error);
      else resolve();
    }
    const success = () => finish();
    const failed = () => finish(new Error('直播视频解码失败'));
    const aborted = () => finish(signal.reason);
    if (signal.aborted) return aborted();
    target.addEventListener(event, success, { once: true });
    target.addEventListener('error', failed, { once: true });
    signal.addEventListener('abort', aborted, { once: true });
    try { action?.(); } catch (error) { finish(error); }
  });
}

function reportPlayerError() {
  if (!watching.value) return;
  closePlayer();
  playerError.value = '直播视频暂时无法播放，请重试或继续观看同步白板。';
}

function closePlayer() {
  stream?.abort();
  stream = undefined;
  watching.value = false;
  connecting.value = false;
  if (mediaUrl) {
    video.value?.removeAttribute('src');
    video.value?.load();
    URL.revokeObjectURL(mediaUrl);
    mediaUrl = '';
  }
}

async function watchVideo() {
  const current = live.value;
  const player = video.value;
  if (!current || !player || watching.value) return;
  playerError.value = '';
  if (!globalThis.MediaSource?.isTypeSupported(current.mimeType)) {
    playerError.value = '当前浏览器无法播放实时视频，可继续观看同步白板。';
    return;
  }
  const controller = new AbortController();
  stream = controller;
  const { signal } = controller;
  const source = new MediaSource();
  mediaUrl = URL.createObjectURL(source);
  watching.value = true;
  connecting.value = true;
  try {
    player.muted = true;
    await waitForEvent(source, 'sourceopen', signal, () => { player.src = mediaUrl; });
    const buffer = source.addSourceBuffer(current.mimeType);
    async function append(blob: Blob) {
      const bytes = await blob.arrayBuffer();
      await waitForEvent(buffer, 'updateend', signal, () => buffer.appendBuffer(bytes));
    }
    let index = current.liveStartIndex ?? 0;
    let offset = current.liveStartOffset ?? 0;
    if (current.liveStartIndex != null) {
      await append(await getWhiteboardLiveInit(current.id, signal));
    }
    let beganPlayback = false;
    while (!signal.aborted && live.value?.id === current.id) {
      if (index >= live.value.chunkCount) {
        await new Promise((resolve) => setTimeout(resolve, 350));
        continue;
      }
      const chunk = await getWhiteboardLiveChunk(current.id, index, signal);
      await append(chunk.slice(offset));
      index += 1;
      offset = 0;
      const ranges = player.buffered;
      if (!ranges.length) continue;
      const start = ranges.start(ranges.length - 1);
      const end = ranges.end(ranges.length - 1);
      if (player.currentTime < start || end - player.currentTime > 8) {
        player.currentTime = Math.max(start, end - 2);
      }
      if (!beganPlayback) {
        beganPlayback = true;
        connecting.value = false;
        void player.play().catch(() => undefined);
      }
      const keepFrom = player.currentTime - 20;
      if (ranges.start(0) < keepFrom - 5) {
        await waitForEvent(buffer, 'updateend', signal, () => buffer.remove(0, keepFrom));
      }
    }
  } catch {
    if (!signal.aborted) reportPlayerError();
  }
}

watch(() => props.sessionId, (sessionId, _, onCleanup) => {
  live.value = undefined;
  playerError.value = '';
  let timer: ReturnType<typeof setTimeout>;
  const controller = new AbortController();
  const { signal } = controller;
  async function poll() {
    try {
      const status = await getWhiteboardVideoStatus(sessionId, signal);
      if (signal.aborted) return;
      const next = status?.status === 'LIVE' && status.chunkCount > 0 ? status : undefined;
      if (live.value?.id !== next?.id) {
        closePlayer();
        playerError.value = '';
      }
      live.value = next;
    } catch {
      // A temporary status error does not interrupt buffered playback.
    } finally {
      if (!signal.aborted) timer = setTimeout(poll, live.value ? 1000 : 3500);
    }
  }
  void poll();
  onCleanup(() => {
    controller.abort();
    clearTimeout(timer);
    closePlayer();
  });
}, { immediate: true });
onBeforeUnmount(closePlayer);
</script>

<template>
  <div v-if="live" class="classroom-video-entry">
    <ElTag type="danger" effect="dark">视频直播中</ElTag>
    <ElButton :type="watching ? 'default' : 'primary'" @click="watching ? closePlayer() : watchVideo()">
      {{ watching ? '返回同步白板' : '观看视频直播' }}
    </ElButton>
    <p v-if="playerError" role="alert">{{ playerError }}</p>
  </div>
  <div v-show="watching" class="classroom-video-player">
    <video ref="video" controls playsinline aria-label="课堂视频直播" @error="reportPlayerError" />
    <div v-if="connecting" class="connecting" role="status">正在连接视频直播…</div>
  </div>
</template>

<style scoped>
.classroom-video-entry { position: fixed; z-index: 1003; top: 18px; right: 18px; display: flex; flex-wrap: wrap; align-items: center; justify-content: flex-end; gap: 8px; max-width: min(330px, 42vw); }
.classroom-video-entry p { flex: 1 0 100%; padding: 8px; color: white; background: #111827; border-radius: 8px; }
.classroom-video-player { position: fixed; z-index: 1002; inset: 68px 12px; display: grid; place-items: center; background: #111827; }
.classroom-video-player video { width: 100%; height: 100%; min-height: 0; object-fit: contain; background: #0b1220; }
.connecting { position: absolute; left: 50%; top: 50%; transform: translate(-50%, -50%); padding: 12px 18px; color: white; background: #111827; border-radius: 8px; }
@media (max-width: 760px) {
  .classroom-video-entry { top: 65px; right: 10px; max-width: 56vw; }
  .classroom-video-player { top: 108px; }
}
</style>
