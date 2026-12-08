import { app, dialog, net, Notification, shell } from 'electron';
import type { AppUpdater } from 'electron-updater';

import type { DesktopUpdateCheckResult, DesktopUpdateStatus } from '../shared/ipc';
import { APP_TITLE } from './config';
import { buildUpdateResult, fetchUpdateManifest, type UpdateFetcher } from './update';

export function createUpdateClient(
  getServerBase: () => string,
  showMainWindow: () => void,
  onStatus: (status: DesktopUpdateStatus) => void,
) {
  let updater: AppUpdater | undefined;
  let status: DesktopUpdateStatus = { state: 'idle' };
  let available: DesktopUpdateCheckResult | undefined;
  let checking: Promise<DesktopUpdateCheckResult> | undefined;
  let downloading: Promise<void> | undefined;
  let installDialogOpen = false;
  let installing = false;
  let updateDialogVisible = false;

  function setStatus(next: DesktopUpdateStatus): void {
    status = next;
    onStatus(next);
  }

  function getUpdater(): AppUpdater | undefined {
    const supported = (process.platform === 'win32' && process.arch === 'x64') ||
      (process.platform === 'darwin' && ['arm64', 'x64'].includes(process.arch));
    if (!app.isPackaged || !supported) {
      return undefined;
    }
    if (!updater) {
      const { autoUpdater } = require('electron-updater') as typeof import('electron-updater');
      updater = autoUpdater;
      updater.autoDownload = false;
      updater.autoInstallOnAppQuit = false;
      updater.allowDowngrade = false;
      updater.on('error', (error) => {
        console.warn('[desktop] 更新失败', error.message);
        if (installing) {
          installing = false;
          dialog.showErrorBox('更新安装失败', error.message);
        }
      });
      updater.on('download-progress', (progress) => {
        if (status.state === 'downloading') {
          setStatus({ ...status, percent: Math.min(100, Math.round(progress.percent)) });
        }
      });
      updater.on('update-downloaded', ({ version }) => {
        setStatus({ state: 'ready', version });
      });
    }
    return updater;
  }

  function downloadUpdate(): Promise<void> {
    if (downloading) {
      return downloading;
    }
    if (status.state === 'ready') {
      return Promise.resolve();
    }
    const client = getUpdater();
    const version = available?.latestVersion;
    if (!client || !available?.downloadInApp || !version) {
      return Promise.reject(new Error('请先检查可用更新'));
    }
    setStatus({ state: 'downloading', version });
    downloading = client.downloadUpdate().then(() => {
      // macOS 需要等系统更新器确认已暂存，才能调用 quitAndInstall。
      if (process.platform === 'win32' && status.state !== 'ready') {
        setStatus({ state: 'ready', version });
      }
    }).catch((error: unknown) => {
      setStatus({ state: 'error', message: error instanceof Error ? error.message : String(error) });
      throw error;
    }).finally(() => {
      downloading = undefined;
    });
    return downloading;
  }

  async function installUpdate(): Promise<void> {
    if (!updater || status.state !== 'ready' || installDialogOpen || installing) {
      return;
    }
    installDialogOpen = true;
    try {
      const { response } = await dialog.showMessageBox({
        buttons: ['稍后', '重启安装'],
        cancelId: 0,
        defaultId: 0,
        title: '软件更新',
        message: `v${status.version} 已下载`,
        detail: '请保存工作并结束正在进行的直播或扫描，应用将重启完成安装。',
        type: 'info',
      });
      if (response === 1 && status.state === 'ready') {
        installing = true;
        updater.quitAndInstall(false, true);
      }
    } catch (error) {
      installing = false;
      throw error;
    } finally {
      installDialogOpen = false;
    }
  }

  function updateManifestUrl(): string {
    const override = process.env.AGENT_DESKTOP_UPDATE_URL?.trim();
    return override || `${getServerBase()}/desktop/update.json`;
  }

  async function showUpdateDialog(result: DesktopUpdateCheckResult): Promise<void> {
    if (updateDialogVisible) {
      return;
    }
    updateDialogVisible = true;
    try {
      if (status.state === 'ready') {
        await installUpdate();
        return;
      }
      if (status.state === 'downloading') {
        await dialog.showMessageBox({
          title: '软件更新',
          message: `正在下载 v${status.version}`,
          type: 'info',
        });
        return;
      }
      const lines = [
        `当前版本：v${result.currentVersion}`,
        `最新版本：v${result.latestVersion}`,
      ];
      if (result.publishedAt) {
        lines.push(`发布时间：${result.publishedAt}`);
      }
      if (result.notes) {
        lines.push('', '更新内容：', result.notes);
      }
      const canDownload = Boolean(result.downloadInApp || result.downloadUrl);
      const { response } = await dialog.showMessageBox({
        buttons: canDownload ? ['立即下载', '稍后'] : ['知道了'],
        cancelId: canDownload ? 1 : 0,
        defaultId: 0,
        detail: lines.join('\n'),
        message: `${APP_TITLE} v${result.latestVersion} 已发布`,
        title: '发现新版本',
        type: 'info',
      });
      if (response === 0) {
        if (result.downloadInApp) {
          await downloadUpdate();
          await installUpdate();
        } else if (result.downloadUrl) {
          await shell.openExternal(result.downloadUrl);
        }
      }
    } catch (error) {
      await dialog.showMessageBox({
        title: '软件更新',
        message: '暂时无法完成更新',
        detail: error instanceof Error ? error.message : String(error),
        type: 'warning',
      });
    } finally {
      updateDialogVisible = false;
    }
  }

  function loadUpdate(): Promise<DesktopUpdateCheckResult> {
    if (available && (status.state === 'ready' || status.state === 'downloading')) {
      return Promise.resolve(available);
    }
    checking ??= (async () => {
      const currentVersion = app.getVersion();
      const client = getUpdater();
      if (!client) {
        const fetcher: UpdateFetcher = (url, init) => net.fetch(url, init);
        const manifest = await fetchUpdateManifest(updateManifestUrl(), fetcher);
        return buildUpdateResult(manifest, currentVersion);
      }
      const result = await client.checkForUpdates();
      const hasUpdate = result?.isUpdateAvailable === true;
      const info = result?.updateInfo;
      const next: DesktopUpdateCheckResult = {
        checkedAt: Date.now(),
        currentVersion,
        hasUpdate,
        downloadInApp: hasUpdate,
        latestVersion: info?.version,
        notes: typeof info?.releaseNotes === 'string' ? info.releaseNotes : undefined,
        publishedAt: info?.releaseDate,
      };
      available = hasUpdate ? next : undefined;
      if (status.state === 'error') {
        setStatus({ state: 'idle' });
      }
      return next;
    })().finally(() => {
      checking = undefined;
    });
    return checking;
  }

  async function checkForUpdates(
    mode: 'menu' | 'renderer' | 'silent',
  ): Promise<DesktopUpdateCheckResult> {
    const currentVersion = app.getVersion();
    const checkedAt = Date.now();
    try {
      const result = await loadUpdate();
      if (mode === 'menu') {
        if (result.hasUpdate) {
          await showUpdateDialog(result);
        } else {
          await dialog.showMessageBox({
            buttons: ['好'],
            detail: `当前版本 v${currentVersion}`,
            message: '当前已是最新版本',
            title: '检查更新',
            type: 'info',
          });
        }
      } else if (mode === 'silent' && result.hasUpdate && Notification.isSupported()) {
        const notification = new Notification({
          body: `v${result.latestVersion} 已发布，点击查看更新内容`,
          title: '发现新版本',
        });
        notification.on('click', () => {
          showMainWindow();
          void showUpdateDialog(result);
        });
        notification.show();
      }
      return result;
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error);
      if (mode === 'menu') {
        await dialog.showMessageBox({
          buttons: ['好'],
          detail: message,
          message: '暂时无法检查更新',
          title: '检查更新',
          type: 'warning',
        });
      }
      return { checkedAt, currentVersion, error: message, hasUpdate: false };
    }
  }

  return { checkForUpdates, downloadUpdate, getStatus: () => status, installUpdate };
}
