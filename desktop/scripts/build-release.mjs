import { Arch, Platform, build } from 'electron-builder';

const target = process.argv[2];
const arch = process.arch;
const mac = target === 'darwin';
const supported = mac ? arch === 'arm64' || arch === 'x64' : target === 'win32' && arch === 'x64';

if (process.platform !== target || !supported) {
  throw new Error(`请在 ${target} 的目标架构环境中打包，当前为 ${process.platform}/${arch}`);
}

await build({
  config: {
    directories: { output: `release/${target}/${arch}` },
    ...(mac ? { forceCodeSigning: true } : {}),
  },
  targets: (mac ? Platform.MAC : Platform.WINDOWS).createTarget(
    mac ? ['dmg', 'zip'] : ['nsis'],
    Arch[arch],
  ),
  // Generic provider 只生成更新元数据，文件由发布环境统一上传。
  publish: 'always',
});
