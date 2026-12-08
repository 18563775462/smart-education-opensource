import { createRequire } from 'node:module';
import path from 'node:path';

export interface NativeMemoryInfo {
  peakResidentBytes: number;
  residentBytes: number;
}

export interface NativeHashResult {
  bytes: number;
  sha256: string;
}

interface NativeBinding {
  abiVersion: number;
  hashBuffer: (buffer: Buffer) => string;
  hashFile: (filePath: string) => NativeHashResult;
  memoryInfo: () => NativeMemoryInfo;
  releaseFreePages: () => boolean;
}

let binding: NativeBinding | null | undefined;
let lastError: string | undefined;

function candidatePaths(): string[] {
  const relative = path.join('native', 'memory', 'build', 'Release', 'edu_memory.node');
  const fromDist = path.join(__dirname, '..', '..', relative);
  const candidates = [fromDist];
  // 打包后 asar 内的 .node 会被解包到 app.asar.unpacked，显式补一条兜底路径。
  if (fromDist.includes('app.asar')) {
    candidates.push(fromDist.replace('app.asar', 'app.asar.unpacked'));
  }
  if (process.resourcesPath) {
    candidates.push(path.join(process.resourcesPath, 'app.asar.unpacked', relative));
  }
  return candidates;
}

/**
 * 原生模块按需加载：缺少对应平台二进制时只关闭原生加速，
 * 不影响客户端其余功能（与 serialport 的降级策略一致）。
 */
export function loadNativeBinding(): NativeBinding | null {
  if (binding !== undefined) {
    return binding;
  }
  const require = createRequire(__filename);
  for (const candidate of candidatePaths()) {
    try {
      const loaded = require(candidate) as NativeBinding;
      if (loaded && typeof loaded.memoryInfo === 'function') {
        binding = loaded;
        lastError = undefined;
        return binding;
      }
    } catch (error) {
      lastError = error instanceof Error ? error.message : String(error);
    }
  }
  binding = null;
  if (lastError) {
    console.warn(`[desktop] 原生内存模块不可用：${lastError}`);
  }
  return binding;
}

export function nativeStatus(): {
  available: boolean;
  error?: string;
  version?: number;
} {
  const loaded = loadNativeBinding();
  return loaded
    ? { available: true, version: loaded.abiVersion }
    : { available: false, error: lastError };
}

export function nativeMemoryInfo(): NativeMemoryInfo | null {
  try {
    return loadNativeBinding()?.memoryInfo() ?? null;
  } catch {
    return null;
  }
}

/** 把分配器持有的空闲页归还操作系统；失败时静默忽略。 */
export function releaseFreePages(): boolean {
  try {
    return loadNativeBinding()?.releaseFreePages() ?? false;
  } catch {
    return false;
  }
}

/** 原生流式 SHA-256：不把文件内容读进 JS 堆，适合大附件去重。 */
export function nativeHashFile(filePath: string): NativeHashResult | null {
  try {
    return loadNativeBinding()?.hashFile(filePath) ?? null;
  } catch {
    return null;
  }
}

/** 原生摘要：对已有 Buffer 直接计算，不复制内容。 */
export function nativeHashBuffer(buffer: Buffer): string | null {
  try {
    return loadNativeBinding()?.hashBuffer(buffer) ?? null;
  } catch {
    return null;
  }
}
