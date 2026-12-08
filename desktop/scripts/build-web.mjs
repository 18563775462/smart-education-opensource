import { execFileSync } from 'node:child_process';
import { cpSync, existsSync, rmSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const currentDir = path.dirname(fileURLToPath(import.meta.url));
const desktopDir = path.join(currentDir, '..');
const monorepoDir = path.join(
  desktopDir,
  '..',
  'yudao-ui',
  'yudao-ui-admin-vben-master',
);
const webAppDir = path.join(monorepoDir, 'apps', 'web-ele');
const webDistDir = path.join(webAppDir, 'dist');
const targetDir = path.join(desktopDir, 'dist', 'web');

if (!existsSync(path.join(webAppDir, 'package.json'))) {
  throw new Error(`未找到 web-ele 项目：${webAppDir}`);
}

execFileSync(process.execPath, [path.join(desktopDir, '..', 'deploy', 'education', 'apply-whiteboard-video.mjs')], {
  stdio: 'inherit',
});
// 课堂聊天补丁依赖 video 补丁的上下文，必须在其后应用
execFileSync(process.execPath, [path.join(desktopDir, '..', 'deploy', 'education', 'apply-whiteboard-chat.mjs')], {
  stdio: 'inherit',
});

console.log('[desktop] 构建内置 Web 前端 @vben/web-ele ...');
execFileSync(process.env.PNPM_BIN || 'pnpm', ['-F', '@vben/web-ele', 'run', 'build'], {
  cwd: monorepoDir,
  env: {
    ...process.env,
    NODE_OPTIONS: process.env.NODE_OPTIONS || '--max-old-space-size=8192',
  },
  stdio: 'inherit',
});

if (!existsSync(path.join(webDistDir, 'index.html'))) {
  throw new Error(`Web 构建产物不存在：${webDistDir}`);
}

rmSync(targetDir, { force: true, recursive: true });
cpSync(webDistDir, targetDir, { recursive: true });
console.log(`[desktop] 已复制 Web 前端到 ${targetDir}`);
