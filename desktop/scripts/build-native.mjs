import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, readdirSync } from 'node:fs';
import { createRequire } from 'node:module';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

/**
 * 构建 Node-API 原生模块。
 *
 * 关键点：N-API 模块不依赖 Electron 的 ABI，因此不需要 electron-rebuild，
 * 也不需要下载 Electron 头文件；用本机 Node 头文件编译即可在 Electron 中加载。
 * 设置 EDU_NATIVE_FORCE=1 可强制重新编译。
 */
const currentDir = path.dirname(fileURLToPath(import.meta.url));
const desktopDir = path.join(currentDir, '..');
const moduleDir = path.join(desktopDir, 'native', 'memory');
const outputFile = path.join(moduleDir, 'build', 'Release', 'edu_memory.node');

if (process.env.EDU_NATIVE_SKIP === '1') {
  console.log('[native] 已按 EDU_NATIVE_SKIP=1 跳过原生模块编译');
  process.exit(0);
}

if (existsSync(outputFile) && process.env.EDU_NATIVE_FORCE !== '1') {
  console.log(`[native] 复用已编译模块：${outputFile}`);
  process.exit(0);
}

const require = createRequire(import.meta.url);

/**
 * 依次尝试：直接依赖 → pnpm 虚拟目录 → 全局 node-gyp。
 * pnpm 的依赖提升策略会让 node-gyp 不一定能被 require.resolve 解析到。
 */
function resolveNodeGyp() {
  try {
    return require.resolve('node-gyp/bin/node-gyp.js');
  } catch {
    // 继续尝试 pnpm 虚拟目录
  }
  const storeDir = path.join(desktopDir, 'node_modules', '.pnpm');
  if (existsSync(storeDir)) {
    const candidate = readdirSync(storeDir).find((entry) =>
      /^node-gyp@\d/.test(entry),
    );
    if (candidate) {
      const resolved = path.join(
        storeDir,
        candidate,
        'node_modules',
        'node-gyp',
        'bin',
        'node-gyp.js',
      );
      if (existsSync(resolved)) {
        return resolved;
      }
    }
  }
  try {
    // 全局安装（npm i -g node-gyp）时通过 npm 前缀定位
    const globalRoot = execFileSync('npm', ['root', '-g'], {
      encoding: 'utf8',
    }).trim();
    const resolved = path.join(globalRoot, 'node-gyp', 'bin', 'node-gyp.js');
    if (existsSync(resolved)) {
      return resolved;
    }
  } catch {
    // 忽略：下面统一报错
  }
  return null;
}

const nodeGyp = resolveNodeGyp();
if (!nodeGyp) {
  console.error(
    '[native] 未找到 node-gyp。请执行 `pnpm add -D node-gyp` 或 `npm i -g node-gyp`。',
  );
  process.exit(1);
}

const localNodeDir = path.resolve(path.dirname(process.execPath), '..');
const nodeDir = process.env.npm_config_nodedir ||
  (existsSync(path.join(localNodeDir, 'include', 'node', 'node_api.h')) ? localNodeDir : undefined);
mkdirSync(path.join(moduleDir, 'build'), { recursive: true });

console.log(`[native] 编译 ${path.relative(desktopDir, outputFile)} ...`);
const args = nodeDir ? [nodeGyp, 'rebuild', `--nodedir=${nodeDir}`] : [nodeGyp, 'rebuild'];
execFileSync(process.execPath, args, {
  cwd: moduleDir,
  stdio: 'inherit',
});

if (!existsSync(outputFile)) {
  console.error('[native] 编译结束但未生成 .node 文件');
  process.exit(1);
}
console.log(`[native] 完成：${outputFile}`);
