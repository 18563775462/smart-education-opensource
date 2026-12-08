<script lang="ts" setup>
import { ElDialog } from 'element-plus';

const visible = defineModel<boolean>({ required: true });
defineProps<{ reason: string }>();

const installers = [
  { label: 'Windows（64 位）', url: '/downloads/education-agent-windows-x64.exe' },
  { label: 'macOS（Apple 芯片）', url: '/downloads/education-agent-macos-arm64.dmg' },
  { label: 'macOS（Intel 芯片）', url: '/downloads/education-agent-macos-x64.dmg' },
];
</script>

<template>
  <ElDialog v-model="visible" title="下载智慧教育桌面端" width="min(460px, 94vw)" append-to-body>
    <p class="download-reason">{{ reason }}</p>
    <div class="download-options">
      <a v-for="item in installers" :key="item.url" class="el-button" :href="item.url" download>
        {{ item.label }}
      </a>
    </div>
  </ElDialog>
</template>

<style scoped>
.download-reason { margin: 0 0 16px; }
.download-options { display: flex; flex-wrap: wrap; gap: 8px; }
.download-options .el-button { margin: 0; }
</style>
