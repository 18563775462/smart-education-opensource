import type { DesktopUpdateCheckResult } from '../shared/ipc';

export interface UpdateManifest {
  downloadUrl?: string;
  downloads?: Record<string, string>;
  notes?: string;
  publishedAt?: string;
  version: string;
}

export type UpdateFetcher = (
  url: string,
  init?: RequestInit,
) => Promise<Response>;

/** 比较两段版本号，返回 1 表示 left 更新，-1 表示 right 更新，0 表示相同 */
export function compareVersions(left: string, right: string): number {
  const normalize = (value: string): number[] =>
    value
      .trim()
      .replace(/^v/i, '')
      .split('-')[0]!
      .split('.')
      .map((part) => {
        const matched = part.match(/^\d+/);
        return matched ? Number(matched[0]) : 0;
      });
  const a = normalize(left);
  const b = normalize(right);
  const length = Math.max(a.length, b.length);
  for (let index = 0; index < length; index += 1) {
    const leftValue = a[index] ?? 0;
    const rightValue = b[index] ?? 0;
    if (leftValue !== rightValue) {
      return leftValue > rightValue ? 1 : -1;
    }
  }
  return 0;
}

export function parseUpdateManifest(value: unknown): UpdateManifest {
  if (!value || typeof value !== 'object') {
    throw new Error('更新清单格式不正确');
  }
  const record = value as Record<string, unknown>;
  const version =
    typeof record.version === 'string' ? record.version.trim() : '';
  if (!version) {
    throw new Error('更新清单缺少版本号');
  }
  const downloads: Record<string, string> = {};
  if (record.downloads && typeof record.downloads === 'object') {
    for (const [key, item] of Object.entries(
      record.downloads as Record<string, unknown>,
    )) {
      if (typeof item === 'string' && /^https?:\/\//i.test(item)) {
        downloads[key] = item;
      }
    }
  }
  const downloadUrl =
    typeof record.downloadUrl === 'string' &&
    /^https?:\/\//i.test(record.downloadUrl)
      ? record.downloadUrl
      : undefined;
  return {
    downloadUrl,
    downloads,
    notes:
      typeof record.notes === 'string'
        ? record.notes.slice(0, 4000)
        : undefined,
    publishedAt:
      typeof record.publishedAt === 'string' ? record.publishedAt : undefined,
    version,
  };
}

/** 按平台与架构挑选安装包地址，找不到时回退到通用下载地址 */
export function pickDownloadUrl(
  manifest: UpdateManifest,
  platform = process.platform,
  arch = process.arch,
): string | undefined {
  const candidates = [
    `${platform}-${arch}`,
    platform === 'darwin' ? 'mac' : platform,
    platform,
  ];
  for (const key of candidates) {
    const value = manifest.downloads?.[key];
    if (value) {
      return value;
    }
  }
  return manifest.downloadUrl;
}

export async function fetchUpdateManifest(
  url: string,
  fetcher: UpdateFetcher,
  timeoutMs = 8000,
): Promise<UpdateManifest> {
  const response = await fetcher(url, {
    headers: {
      accept: 'application/json',
      'cache-control': 'no-cache',
    },
    signal: AbortSignal.timeout(timeoutMs),
  });
  if (!response.ok) {
    throw new Error(`更新服务返回 ${response.status}`);
  }
  return parseUpdateManifest(await response.json());
}

export function buildUpdateResult(
  manifest: UpdateManifest,
  currentVersion: string,
): DesktopUpdateCheckResult {
  return {
    checkedAt: Date.now(),
    currentVersion,
    downloadUrl: pickDownloadUrl(manifest),
    hasUpdate: compareVersions(manifest.version, currentVersion) > 0,
    latestVersion: manifest.version,
    notes: manifest.notes,
    publishedAt: manifest.publishedAt,
  };
}
