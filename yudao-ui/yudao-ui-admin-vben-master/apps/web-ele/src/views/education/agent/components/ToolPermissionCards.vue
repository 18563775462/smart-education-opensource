<script lang="ts" setup>
import type { DesktopToolPermissionRequest } from '#/desktop';

import { onMounted, onUnmounted, ref } from 'vue';

import { IconifyIcon } from '@vben/icons';

import { ElButton } from 'element-plus';

import { getDesktopToolsBridge } from '#/desktop';

/**
 * 应用内工具授权卡片（P3）：主进程 PROPOSE 级工具调用推送的授权请求，
 * 在 Agent 会话页内以卡片形式呈现，允许/拒绝/超时均回传主进程。
 * 主进程侧 60 秒无响应会自动拒绝，这里只负责展示与提前收敛。
 */

interface PendingItem {
  deadline: number;
  request: DesktopToolPermissionRequest;
  total: number;
}

const DEFAULT_TOTAL_MS = 60_000;
const pending = ref<PendingItem[]>([]);
const now = ref(Date.now());
let ticker: ReturnType<typeof setInterval> | undefined;
let unsubscribe: (() => void) | undefined;

function deadlineOf(request: DesktopToolPermissionRequest): number {
  const parsed = request.expiresAt ? Date.parse(request.expiresAt) : Number.NaN;
  return Number.isFinite(parsed) ? parsed : Date.now() + DEFAULT_TOTAL_MS;
}

function respond(item: PendingItem, approved: boolean) {
  pending.value = pending.value.filter((entry) => entry !== item);
  void getDesktopToolsBridge()
    ?.resolvePermission(item.request.callId, approved)
    .catch(() => undefined);
}

function remainingSeconds(item: PendingItem): number {
  return Math.max(0, Math.ceil((item.deadline - now.value) / 1000));
}

function remainingPercent(item: PendingItem): number {
  if (item.total <= 0) return 0;
  const ratio = Math.max(0, Math.min(1, (item.deadline - now.value) / item.total));
  return Math.round(ratio * 100);
}

onMounted(() => {
  const bridge = getDesktopToolsBridge();
  if (!bridge) return;
  unsubscribe = bridge.onPermissionRequest((request) => {
    if (
      !request?.callId ||
      pending.value.some((entry) => entry.request.callId === request.callId)
    ) {
      return;
    }
    const deadline = deadlineOf(request);
    pending.value.push({
      deadline,
      request,
      total: Math.max(1000, deadline - Date.now()),
    });
  });
  ticker = setInterval(() => {
    now.value = Date.now();
    const expired = pending.value.filter((entry) => entry.deadline <= now.value);
    if (!expired.length) return;
    pending.value = pending.value.filter((entry) => entry.deadline > now.value);
    // 卡片到期先于主进程兜底计时器时，主动回传拒绝，保持双端一致
    for (const entry of expired) {
      void bridge.resolvePermission(entry.request.callId, false).catch(() => undefined);
    }
  }, 250);
});

onUnmounted(() => {
  unsubscribe?.();
  unsubscribe = undefined;
  if (ticker) {
    clearInterval(ticker);
    ticker = undefined;
  }
});
</script>

<template>
  <TransitionGroup name="perm" tag="div" class="perm-stack">
    <div
      v-for="item in pending"
      :key="item.request.callId"
      class="perm-card"
      role="alertdialog"
      aria-label="工具授权确认"
    >
      <div class="perm-head">
        <span class="perm-shield">
          <IconifyIcon icon="lucide:shield-alert" />
        </span>
        <div class="perm-title">
          <strong>Agent 请求执行工具</strong>
          <small>{{ item.request.tool }} · 需要你的授权</small>
        </div>
        <span class="perm-countdown">{{ remainingSeconds(item) }}s</span>
      </div>
      <p class="perm-summary">{{ item.request.summary }}</p>
      <div class="perm-bar">
        <i :style="{ width: `${remainingPercent(item)}%` }"></i>
      </div>
      <div class="perm-actions">
        <ElButton size="small" @click="respond(item, false)">拒绝</ElButton>
        <ElButton size="small" type="primary" @click="respond(item, true)">
          允许本次
        </ElButton>
      </div>
    </div>
  </TransitionGroup>
</template>

<style scoped>
.perm-stack {
  position: absolute;
  top: 52px;
  right: 16px;
  z-index: 60;
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: 320px;
  pointer-events: none;
}

.perm-card {
  pointer-events: auto;
  padding: 14px 16px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 14px;
  background: var(--el-bg-color-overlay, #fff);
  box-shadow: 0 16px 36px -18px rgb(31 41 55 / 45%);
}

.perm-head {
  display: flex;
  align-items: center;
  gap: 10px;
}

.perm-shield {
  display: inline-flex;
  width: 34px;
  height: 34px;
  flex: none;
  align-items: center;
  justify-content: center;
  border-radius: 10px;
  color: var(--el-color-warning);
  background: color-mix(in srgb, var(--el-color-warning) 12%, transparent);
  font-size: 18px;
}

.perm-title {
  flex: 1;
  min-width: 0;
}

.perm-title strong {
  display: block;
  font-size: 13.5px;
  color: var(--el-text-color-primary);
}

.perm-title small {
  display: block;
  margin-top: 2px;
  color: var(--el-text-color-secondary);
  font-size: 11.5px;
}

.perm-countdown {
  flex: none;
  padding: 1px 8px;
  border-radius: 999px;
  color: var(--el-color-warning);
  background: color-mix(in srgb, var(--el-color-warning) 10%, transparent);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.perm-summary {
  margin: 10px 0 0;
  padding: 8px 10px;
  border-radius: 8px;
  color: var(--el-text-color-regular);
  background: var(--el-fill-color-light);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 11px;
  line-height: 1.5;
  word-break: break-all;
}

.perm-bar {
  height: 3px;
  margin-top: 10px;
  border-radius: 999px;
  background: var(--el-fill-color);
  overflow: hidden;
}

.perm-bar i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: linear-gradient(90deg, var(--el-color-warning), var(--el-color-danger));
  transition: width 0.25s linear;
}

.perm-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 12px;
}

.perm-enter-active,
.perm-leave-active {
  transition: opacity 0.18s ease, transform 0.18s ease;
}

.perm-enter-from,
.perm-leave-to {
  opacity: 0;
  transform: translateY(-6px) scale(0.98);
}
</style>
