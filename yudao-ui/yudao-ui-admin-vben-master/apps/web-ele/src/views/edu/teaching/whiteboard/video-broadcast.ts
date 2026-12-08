import { onBeforeUnmount, ref } from 'vue';

import {
  finishWhiteboardVideo,
  startWhiteboardVideo,
  uploadWhiteboardVideoChunk,
  videoErrorMessage,
} from './video-api';

const CHUNK_LIMIT = 4 * 1024 * 1024;
const QUEUE_LIMIT = 48 * 1024 * 1024;

async function retry<T>(operation: () => Promise<T>): Promise<T> {
  for (let attempt = 1; ; attempt += 1) {
    try {
      return await operation();
    } catch (error) {
      if (attempt === 3) throw error;
      await new Promise((resolve) => setTimeout(resolve, attempt * 500));
    }
  }
}

export function useWhiteboardVideoBroadcast() {
  const phase = ref<'idle' | 'live' | 'starting' | 'stopping'>('idle');
  const error = ref('');
  const saved = ref(false);
  const transmittingAudio = ref(false);
  let display: MediaStream | undefined;
  let microphone: MediaStream | undefined;
  let recorder: MediaRecorder | undefined;
  let recordingId: number | undefined;
  let uploaded = 0;
  let queuedBytes = 0;
  let queue = Promise.resolve();
  let recorderStopped = Promise.resolve();
  let starting: Promise<void> | undefined;
  let stopping: Promise<boolean> | undefined;
  let uploadFailed = false;
  let dropChunks = false;
  let disposed = false;

  function releaseTracks() {
    for (const stream of [display, microphone]) {
      stream?.getTracks().forEach((track) => track.stop());
    }
    display = undefined;
    microphone = undefined;
    transmittingAudio.value = false;
  }

  function addChunk(event: BlobEvent) {
    const { data } = event;
    if (!data.size || uploadFailed || dropChunks) return;
    if (queuedBytes + data.size > QUEUE_LIMIT) {
      dropChunks = true;
      error.value = '上传速度低于直播所需速度，已停止采集';
      void stop();
      return;
    }
    queuedBytes += data.size;
    queue = queue.then(async () => {
      if (uploadFailed || recordingId === undefined) return;
      const id = recordingId;
      for (let offset = 0; offset < data.size; offset += CHUNK_LIMIT) {
        const chunk = data.slice(offset, offset + CHUNK_LIMIT, 'video/webm');
        await retry(() => uploadWhiteboardVideoChunk(id, uploaded, chunk));
        uploaded += 1;
      }
    }).catch((cause) => {
      uploadFailed = true;
      error.value = videoErrorMessage(cause, '直播上传失败，已停止采集');
      void stop();
    }).finally(() => {
      queuedBytes -= data.size;
    });
  }

  async function capture(sessionId: number, withMicrophone: boolean) {
    try {
      if (!navigator.mediaDevices?.getDisplayMedia || !globalThis.MediaRecorder) {
        throw new Error('当前客户端不支持白板画面采集，请更新桌面端');
      }
      // getDisplayMedia 必须在用户点击时立即调用。
      // 限制在 1080p：白板板书不需要 2K/4K，Retina 屏按物理像素采集会让上传量翻倍，
      // 服务端还要为 1440/2160 档位额外转码（3G 内存的机器会卡死）。
      display = await navigator.mediaDevices.getDisplayMedia({
        audio: false,
        video: {
          displaySurface: 'window',
          // 白板板书是低动态画面，20fps 足够跟手；帧率越低调色越省。
          frameRate: { ideal: 20, max: 24 },
          height: { max: 1080 },
          width: { max: 1920 },
        },
      });
      if (disposed) return;
      if (withMicrophone) {
        microphone = await navigator.mediaDevices.getUserMedia({ audio: true, video: false });
        if (disposed) return;
      }
      const track = display.getVideoTracks()[0];
      if (!track || track.readyState !== 'live') throw new Error('白板窗口共享已结束');
      const audioTracks = microphone?.getAudioTracks() ?? [];
      const mimeType = audioTracks.length ? 'video/webm;codecs=vp8,opus' : 'video/webm;codecs=vp8';
      if (!MediaRecorder.isTypeSupported(mimeType)) throw new Error('当前客户端不支持课堂视频编码');
      track.contentHint = 'detail';
      const { height = 1080 } = track.getSettings();
      // 白板画面变化少，6Mbps 是纯浪费：码率直接决定学生端拉流带宽与录像体积。
      // 1080p/3.5Mbps、720p/2Mbps、更低/1.5Mbps，板书文字依然清晰。
      const options: MediaRecorderOptions & { videoKeyFrameIntervalDuration: number } = {
        mimeType,
        videoBitsPerSecond: height >= 1080 ? 3_500_000 : height >= 720 ? 2_000_000 : 1_500_000,
        videoKeyFrameIntervalDuration: 2000,
      };
      recorder = new MediaRecorder(new MediaStream([track, ...audioTracks]), options);
      const started = await startWhiteboardVideo(sessionId, mimeType);
      recordingId = started.id;
      if (disposed || track.readyState !== 'live') return;
      track.addEventListener('ended', () => { void stop(); }, { once: true });
      for (const audio of audioTracks) {
        audio.addEventListener('ended', () => { transmittingAudio.value = false; }, { once: true });
      }
      recorder.addEventListener('dataavailable', addChunk);
      recorder.addEventListener('error', () => {
        error.value = '视频采集发生错误，正在结束直播';
        void stop();
      }, { once: true });
      recorder.start(1000);
      recorderStopped = new Promise((resolve) => recorder?.addEventListener('stop', () => resolve(), { once: true }));
      transmittingAudio.value = audioTracks.some((audio) => audio.readyState === 'live');
      phase.value = 'live';
    } catch (cause) {
      error.value = cause instanceof DOMException && ['AbortError', 'NotAllowedError'].includes(cause.name)
        ? '窗口共享或麦克风请求已取消或被拒绝'
        : videoErrorMessage(cause, '无法开始直播，请检查窗口共享和麦克风权限');
    } finally {
      if (phase.value !== 'live') {
        releaseTracks();
        if (recordingId !== undefined) void stop();
        else phase.value = 'idle';
      }
    }
  }

  function start(sessionId: number, withMicrophone: boolean) {
    if (phase.value !== 'idle') return;
    error.value = '';
    saved.value = false;
    phase.value = 'starting';
    uploaded = 0;
    uploadFailed = false;
    dropChunks = false;
    starting = capture(sessionId, withMicrophone);
  }

  async function finalize() {
    await starting;
    if (recorder && recorder.state !== 'inactive') recorder.stop();
    releaseTracks();
    await recorderStopped;
    await queue;
    if (recordingId === undefined) return;
    const id = recordingId;
    const result = await retry(() => finishWhiteboardVideo(id, uploaded));
    saved.value = result.status === 'PROCESSING' || result.status === 'READY';
    if (!saved.value && !error.value) error.value = '未生成可用的直播录像';
    recordingId = undefined;
  }

  function stop() {
    if (stopping) return stopping;
    if (phase.value === 'idle') return Promise.resolve(true);
    phase.value = 'stopping';
    stopping = finalize().then(() => {
      phase.value = 'idle';
      return true;
    }).catch((cause) => {
      error.value = videoErrorMessage(cause, '录像提交失败，请重试结束直播');
      return false;
    }).finally(() => {
      stopping = undefined;
    });
    return stopping;
  }

  function beforeUnload(event: BeforeUnloadEvent) {
    if (phase.value === 'idle') return;
    event.preventDefault();
    event.returnValue = true;
  }

  window.addEventListener('beforeunload', beforeUnload);
  onBeforeUnmount(() => {
    disposed = true;
    window.removeEventListener('beforeunload', beforeUnload);
    void stop();
    releaseTracks();
  });

  return { error, phase, saved, start, stop, transmittingAudio };
}
