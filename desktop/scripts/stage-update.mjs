import { copyFile, mkdir, readFile, rename, stat, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const desktop = fileURLToPath(new URL('..', import.meta.url));
const release = path.join(desktop, 'release');
const destination = path.join(release, 'site', 'desktop');
const { version } = JSON.parse(await readFile(path.join(desktop, 'package.json'), 'utf8'));
const publicBase = 'https://edu.example.com/desktop/releases';
const targets = [
  { platform: 'win32', arch: 'x64', installer: 'exe', payload: 'exe', manifest: 'latest.yml' },
  { platform: 'darwin', arch: 'arm64', installer: 'dmg', payload: 'zip', manifest: 'latest-mac.yml' },
  { platform: 'darwin', arch: 'x64', installer: 'dmg', payload: 'zip', manifest: 'latest-mac.yml' },
];

const downloads = {};
const batches = await Promise.all(targets.map(async (target) => {
  const { platform, arch, installer, payload, manifest } = target;
  const directory = path.join(platform, arch);
  const source = path.join(release, directory);
  const output = path.join(destination, 'releases', directory);
  const prefix = `education-agent-${version}-${arch}`;
  const installerName = `${prefix}.${installer}`;
  const payloadName = `${prefix}.${payload}`;
  const metadata = await readFile(path.join(source, manifest), 'utf8');
  if (metadata.match(/^version:\s+(\S+)\s*$/m)?.[1] !== version || !metadata.includes(payloadName)) {
    throw new Error(`${directory}/${manifest} 与当前版本或安装包不匹配`);
  }
  const files = [...new Set([installerName, payloadName, `${payloadName}.blockmap`])];
  await Promise.all(files.map(async (file) => {
    const info = await stat(path.join(source, file));
    if (!info.isFile() || info.size === 0) {
      throw new Error(`${directory}/${file} 缺失或为空`);
    }
  }));
  downloads[`${platform}-${arch}`] = `${publicBase}/${platform}/${arch}/${installerName}`;
  return { files, manifest, output, source };
}));

for (const { files, output, source } of batches) {
  await mkdir(output, { recursive: true });
  for (const file of files) {
    await copyFile(path.join(source, file), path.join(output, file));
  }
}
for (const { manifest, output, source } of batches) {
  const pending = path.join(output, `.${manifest}.tmp`);
  await copyFile(path.join(source, manifest), pending);
  await rename(pending, path.join(output, manifest));
}

const legacy = path.join(destination, '.update.json.tmp');
await writeFile(legacy, JSON.stringify({
  version,
  downloads,
  notes: process.env.EDU_DESKTOP_RELEASE_NOTES ?? '',
  publishedAt: new Date().toISOString().slice(0, 10),
}, null, 2) + '\n');
await rename(legacy, path.join(destination, 'update.json'));
console.log(`已暂存桌面端 v${version} 的更新产物：${destination}`);
