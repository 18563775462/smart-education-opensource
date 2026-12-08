<script lang="ts" setup>
import type { WhiteboardVideo } from './video-api';

import { computed, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { Page } from '@vben/common-ui';
import { IconifyIcon } from '@vben/icons';

import { ElButton, ElEmpty, ElOption, ElSelect, ElSkeleton, ElTag } from 'element-plus';

import { getDesktopBridge, isDesktopClient } from '#/desktop';

import {
  getWhiteboardPlaybackUrl,
  getWhiteboardVideoReplays,
  videoErrorMessage,
  WEB_REPLAY_QUALITY,
} from './video-api';
import WhiteboardVideoDownload from './video-download.vue';

defineOptions({ name: 'EduWhiteboardVideoReplay' });
const route = useRoute();
const router = useRouter();
const replays = ref<WhiteboardVideo[]>([]);
const activeId = ref<number>();
const activeReplay = computed(() => replays.value.find((item) => item.id === activeId.value));
const desktopQuality = Boolean(isDesktopClient && getDesktopBridge()?.signWhiteboardVideoChallenge);
const qualities = computed(() => (activeReplay.value?.qualities ?? []).filter((height) =>
  height === WEB_REPLAY_QUALITY || desktopQuality,
));
const quality = ref(WEB_REPLAY_QUALITY);
const video = ref<HTMLVideoElement>();
const source = ref('');
const loading = ref(true);
const changing = ref(false);
const listError = ref('');
const mediaError = ref('');
const downloadVisible = ref(false);
const reloadCount = ref(0);
const thumbnails = ref<Record<number, string>>({});
let seekTo = 0;
let resume = false;
let request = 0;

function qualityLabel(height: number) {
  const labels: Record<number, string> = { 360: '流畅', 720: '高清', 1080: '全高清', 1440: '2K', 2160: '4K' };
  return `${height}p${labels[height] ? ` · ${labels[height]}` : ''}`;
}

function replayLabel(item: WhiteboardVideo) {
  const date = new Date(item.startedAt);
  return Number.isNaN(date.getTime()) ? `课堂录像 #${item.id}` : date.toLocaleString('zh-CN', { hour12: false });
}

/**
 * 用录像自身生成缩略图：加载 360p 源 → seek 到约 1/4 处 → canvas 抓一帧。
 * 同源播放地址不会污染 canvas；失败时保留渐变占位，不影响播放。
 */
async function loadThumbnail(item: WhiteboardVideo) {
  if (thumbnails.value[item.id]) return;
  try {
    const url = await getWhiteboardPlaybackUrl(item.id, WEB_REPLAY_QUALITY);
    const el = document.createElement('video');
    el.src = url;
    el.muted = true;
    el.preload = 'auto';
    await new Promise<void>((resolve, reject) => {
      el.addEventListener('loadeddata', () => resolve(), { once: true });
      el.addEventListener('error', () => reject(new Error('thumbnail')), { once: true });
    });
    const duration = Number.isFinite(el.duration) && el.duration > 0 ? el.duration : 4;
    el.currentTime = Math.min(1, duration * 0.25);
    await new Promise<void>((resolve) => {
      el.addEventListener('seeked', () => resolve(), { once: true });
      // 某些容器不触发 seeked，兜底继续抓当前帧
      setTimeout(resolve, 1200);
    });
    const width = 360;
    const ratio = el.videoWidth > 0 && el.videoHeight > 0 ? el.videoHeight / el.videoWidth : 0.5;
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = Math.max(90, Math.round(width * ratio));
    const context = canvas.getContext('2d');
    if (!context) return;
    context.drawImage(el, 0, 0, canvas.width, canvas.height);
    thumbnails.value = { ...thumbnails.value, [item.id]: canvas.toDataURL('image/jpeg', 0.72) };
  } catch {
    // 缩略图失败时使用渐变占位
  }
}

function loadThumbnails(items: WhiteboardVideo[]) {
  for (const item of items) void loadThumbnail(item);
}

async function playReplay(height: number, fromBeginning = false) {
  const id = activeId.value;
  if (!id || !qualities.value.includes(height)) return;
  const currentRequest = ++request;
  changing.value = true;
  mediaError.value = '';
  try {
    const url = await getWhiteboardPlaybackUrl(id, height);
    if (currentRequest !== request) return;
    seekTo = fromBeginning ? 0 : video.value?.currentTime ?? 0;
    resume = !fromBeginning && video.value?.paused === false;
    quality.value = height;
    source.value = url;
  } catch (error) {
    if (currentRequest === request) {
      mediaError.value = videoErrorMessage(error, '无法取得回放，请重新加载');
    }
  } finally {
    if (currentRequest === request) changing.value = false;
  }
}

function onMetadata() {
  if (!video.value) return;
  if (seekTo > 0) video.value.currentTime = Math.min(seekTo, video.value.duration);
  if (resume) void video.value.play().catch(() => undefined);
}

function selectReplay(id: number) {
  activeId.value = id;
  source.value = '';
  quality.value = WEB_REPLAY_QUALITY;
  void playReplay(WEB_REPLAY_QUALITY, true);
}

function goBack() {
  if (window.history.state?.back) router.back();
  else void router.push('/edu/teaching/whiteboard');
}

watch(() => [route.params.id, reloadCount.value] as const, ([id], _, onCleanup) => {
  const controller = new AbortController();
  const { signal } = controller;
  onCleanup(() => {
    controller.abort();
    request += 1;
  });
  replays.value = [];
  source.value = '';
  activeId.value = undefined;
  listError.value = '';
  mediaError.value = '';
  changing.value = false;
  loading.value = true;
  void getWhiteboardVideoReplays(Number(id), signal).then((items) => {
    if (signal.aborted) return;
    replays.value = items;
    if (items[0]) selectReplay(items[0].id);
    loadThumbnails(items);
  }).catch((error) => {
    if (!signal.aborted) listError.value = videoErrorMessage(error, '无法加载直播回放');
  }).finally(() => {
    if (!signal.aborted) loading.value = false;
  });
}, { immediate: true });
</script>

<template>
  <Page auto-content-height content-class="p-0">
    <div class="replay-page edu-desktop-safe">
      <header class="replay-hero">
        <div class="hero-copy">
          <ElButton class="hero-back" @click="goBack">
            <IconifyIcon icon="lucide:arrow-left" class="mr-1" />返回
          </ElButton>
          <div class="hero-badge">
            <IconifyIcon icon="lucide:circle-play" />
          </div>
          <div class="hero-text">
            <div class="eyebrow">CLASS REPLAY</div>
            <h1>直播回放</h1>
            <p>按课堂录像回看板书与讲解，可切换画质；高清档需在桌面端播放。</p>
          </div>
        </div>
        <div class="hero-actions">
          <span v-if="activeReplay" class="replay-count">共 {{ replays.length }} 场录像</span>
        </div>
      </header>

      <section class="replay-panel">
        <ElSkeleton v-if="loading" :rows="6" animated />
        <ElEmpty v-else-if="listError" :description="listError">
          <ElButton type="primary" @click="reloadCount += 1">重新加载</ElButton>
        </ElEmpty>
        <ElEmpty v-else-if="!activeReplay" description="这块白板暂无可播放的直播录像" />
        <template v-else>
          <div class="replay-toolbar">
            <div v-if="desktopQuality" class="replay-picker">
              <label for="whiteboard-video-quality">回放画质</label>
              <ElSelect id="whiteboard-video-quality" :model-value="quality" :disabled="changing" @update:model-value="playReplay">
                <ElOption v-for="height in qualities" :key="height" :label="qualityLabel(height)" :value="height" />
              </ElSelect>
            </div>
            <div v-else class="replay-picker">
              <label>回放画质</label>
              <div class="replay-quality-hint">
                <ElTag type="info">360p · 流畅</ElTag>
                <ElButton type="primary" link @click="downloadVisible = true">下载桌面端看高清</ElButton>
              </div>
            </div>
            <div v-if="activeReplay" class="replay-meta">
              <ElTag size="small" effect="plain">
                {{ activeReplay.qualities.map((height) => `${height}p`).join(' / ') }}
              </ElTag>
              <span>{{ replayLabel(activeReplay) }}</span>
            </div>
          </div>
          <div class="replay-screen" :aria-busy="changing">
            <video
              v-if="source" ref="video" :src="source" controls playsinline preload="metadata" aria-label="白板直播回放"
              @loadedmetadata="onMetadata" @error="mediaError = '视频加载失败，请重新加载'"
            />
            <p v-else-if="changing" class="replay-loading" role="status">正在加载录像…</p>
          </div>
          <div v-if="mediaError" class="replay-error" role="alert">
            {{ mediaError }} <ElButton link type="primary" @click="playReplay(quality)">重新加载</ElButton>
          </div>
          <div class="replay-strip" role="tablist" aria-label="课堂录像">
            <button
              v-for="item in replays"
              :key="item.id"
              class="replay-thumb"
              :class="{ active: item.id === activeId }"
              type="button"
              role="tab"
              :aria-selected="item.id === activeId"
              @click="selectReplay(item.id)"
            >
              <span class="thumb-media">
                <img v-if="thumbnails[item.id]" :src="thumbnails[item.id]" alt="" />
                <span v-else class="thumb-fallback">
                  <IconifyIcon icon="lucide:presentation" />
                </span>
                <span class="thumb-play">
                  <IconifyIcon icon="lucide:play" />
                </span>
              </span>
              <span class="thumb-meta">
                <strong>{{ replayLabel(item) }}</strong>
                <small>{{ item.qualities.map((height) => `${height}p`).join(' · ') }}</small>
              </span>
            </button>
          </div>
        </template>
      </section>
      <WhiteboardVideoDownload v-model="downloadVisible" reason="网页端提供 360p 回放。桌面端可观看录像已有的高清及更高画质。" />
    </div>
  </Page>
</template>

<style scoped>
.replay-page {
  --rp-brand: #4d6bfe;
  --rp-brand-deep: #3448d8;
  --rp-accent: #7a4dff;
  --rp-text: #0f172a;
  --rp-muted: #64748b;
  display: flex;
  height: 100%;
  min-height: 0;
  flex-direction: column;
  gap: 12px;
  overflow: auto;
  padding: 12px 18px 18px;
  color: var(--rp-text);
  background:
    radial-gradient(1100px 520px at 104% -12%, rgb(122 77 255 / 9%), transparent 62%),
    radial-gradient(900px 480px at -8% 4%, rgb(77 107 254 / 8%), transparent 58%),
    #f4f6fb;
}
.replay-hero {
  position: relative;
  display: flex;
  flex: none;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  overflow: hidden;
  padding: 14px 20px;
  border-radius: 18px;
  color: #fff;
  background:
    radial-gradient(560px 240px at 92% -20%, rgb(255 255 255 / 38%), transparent 65%),
    radial-gradient(520px 320px at 8% 120%, rgb(103 232 249 / 26%), transparent 60%),
    linear-gradient(125deg, #3346c4 0%, #4d6bfe 46%, #7a4dff 100%);
  box-shadow: 0 26px 52px -34px rgb(51 70 196 / 65%);
}
.replay-hero::after {
  position: absolute;
  background-image:
    linear-gradient(rgb(255 255 255 / 6%) 1px, transparent 1px),
    linear-gradient(90deg, rgb(255 255 255 / 6%) 1px, transparent 1px);
  background-size: 32px 32px;
  content: '';
  inset: 0;
  pointer-events: none;
  mask-image: radial-gradient(700px 300px at 82% 0%, #000, transparent 78%);
  -webkit-mask-image: radial-gradient(700px 300px at 82% 0%, #000, transparent 78%);
}
.hero-copy {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  gap: 13px;
  min-width: 0;
}
.hero-back {
  height: 32px;
  flex: none;
  padding: 0 14px;
  border: 1px solid rgb(255 255 255 / 28%);
  border-radius: 10px;
  color: #fff;
  background: rgb(255 255 255 / 14%);
  backdrop-filter: blur(6px);
  font-weight: 600;
}
.hero-back:hover {
  border-color: rgb(255 255 255 / 55%);
  color: #fff;
  background: rgb(255 255 255 / 24%);
}
.hero-badge {
  display: grid;
  width: 42px;
  height: 42px;
  flex: none;
  place-items: center;
  border: 1px solid rgb(255 255 255 / 25%);
  border-radius: 13px;
  background: rgb(255 255 255 / 16%);
  backdrop-filter: blur(8px);
}
.hero-badge svg {
  width: 22px;
  height: 22px;
}
.hero-text {
  min-width: 0;
}
.eyebrow {
  color: rgb(255 255 255 / 68%);
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.18em;
}
.hero-text h1 {
  margin: 2px 0 4px;
  color: #fff;
  font-size: 24px;
  line-height: 1.15;
  letter-spacing: -0.03em;
}
.hero-text p {
  max-width: 700px;
  margin: 0;
  color: rgb(255 255 255 / 78%);
  font-size: 12px;
  line-height: 1.55;
}
.hero-actions {
  position: relative;
  z-index: 1;
  display: flex;
  flex: none;
  align-items: center;
}
.replay-count {
  padding: 5px 12px;
  border: 1px solid rgb(255 255 255 / 30%);
  border-radius: 999px;
  color: #fff;
  background: rgb(255 255 255 / 12%);
  font-size: 12px;
  font-weight: 600;
}
.replay-panel {
  display: flex;
  flex: 1;
  min-height: 0;
  flex-direction: column;
  gap: 14px;
  padding: 16px;
  overflow: auto;
  border: 1px solid rgb(15 23 42 / 7%);
  border-radius: 16px;
  background: #fff;
  box-shadow: 0 18px 40px -30px rgb(15 23 42 / 45%);
}
.replay-toolbar {
  display: flex;
  width: 100%;
  max-width: 1180px;
  flex: none;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: 14px;
  margin: 0 auto;
  padding-bottom: 12px;
  border-bottom: 1px solid #eef2f7;
}
.replay-picker {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.replay-picker label {
  color: var(--rp-muted);
  font-size: 12px;
  font-weight: 600;
}
.replay-picker :deep(.el-select) {
  width: 210px;
}
.replay-quality-hint {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 32px;
}
.replay-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
  color: #94a3b8;
  font-size: 12px;
}
.replay-screen {
  position: relative;
  display: grid;
  /* 课堂录像约 2:1 宽屏。按宽度反推高度，避免 16:9 容器里出现大片左右黑边；
     同时用 60vh 上限保证播放器一屏内完整可见。 */
  width: min(100%, 1180px, calc(66vh * 2));
  height: auto;
  aspect-ratio: 2 / 1;
  margin: 0 auto;
  min-height: 0;
  place-items: center;
  overflow: hidden;
  border-radius: 14px;
  color: #fff;
  background:
    radial-gradient(600px 300px at 50% 0%, rgb(77 107 254 / 18%), transparent 70%),
    #0b1220;
  box-shadow: inset 0 0 0 1px rgb(255 255 255 / 6%);
}
.replay-screen video {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: contain;
  background: #0b1220;
}
.replay-loading {
  padding: 12px 18px;
  border-radius: 10px;
  color: #fff;
  background: rgb(15 23 42 / 72%);
  font-size: 13px;
}
.replay-strip {
  display: flex;
  flex: none;
  gap: 12px;
  padding: 2px 2px 6px;
  overflow-x: auto;
  scroll-snap-type: x proximity;
}
.replay-thumb {
  display: flex;
  flex: 0 0 240px;
  flex-direction: column;
  gap: 8px;
  padding: 8px;
  border: 1px solid #eef2f7;
  border-radius: 12px;
  background: #fff;
  cursor: pointer;
  font: inherit;
  text-align: left;
  scroll-snap-align: start;
  transition:
    border-color 0.16s ease,
    box-shadow 0.16s ease,
    transform 0.16s ease;
}
.replay-thumb:hover {
  border-color: #c7d2fe;
  box-shadow: 0 12px 26px -20px rgb(51 70 196 / 60%);
  transform: translateY(-1px);
}
.replay-thumb.active {
  border-color: var(--rp-brand);
  box-shadow: 0 0 0 2px rgb(77 107 254 / 18%);
}
.thumb-media {
  position: relative;
  display: block;
  width: 100%;
  overflow: hidden;
  border-radius: 8px;
  aspect-ratio: 16 / 9;
  background: linear-gradient(135deg, #3346c4 0%, #4d6bfe 48%, #7a4dff 100%);
}
.thumb-media img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.thumb-fallback {
  position: absolute;
  display: grid;
  color: rgb(255 255 255 / 75%);
  inset: 0;
  place-items: center;
}
.thumb-fallback svg {
  width: 30px;
  height: 30px;
}
.thumb-play {
  position: absolute;
  display: grid;
  color: #fff;
  background: rgb(15 23 42 / 18%);
  inset: 0;
  opacity: 0;
  place-items: center;
  transition: opacity 0.16s ease;
}
.replay-thumb:hover .thumb-play,
.replay-thumb.active .thumb-play {
  opacity: 1;
}
.thumb-play svg {
  width: 30px;
  height: 30px;
}
.thumb-meta {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 2px;
}
.thumb-meta strong {
  overflow: hidden;
  color: #0f172a;
  font-size: 13px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.thumb-meta small {
  color: #94a3b8;
  font-size: 11px;
}
.replay-error {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  color: var(--el-color-danger);
  font-size: 13px;
}
@media (max-width: 900px) {
  .replay-hero {
    flex-direction: column;
    align-items: stretch;
  }
  .replay-meta {
    margin-left: 0;
  }
}
@media (max-width: 640px) {
  .replay-page {
    padding: 10px 12px 14px;
  }
  .hero-text h1 {
    font-size: 20px;
  }
  .replay-screen {
    border-radius: 12px;
  }
}
</style>
