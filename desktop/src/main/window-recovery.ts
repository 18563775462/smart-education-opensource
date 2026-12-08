import { dialog, type BrowserWindow } from 'electron';

const RESTART_WINDOW_MS = 30_000;

export function registerWindowRecovery(
  win: BrowserWindow,
  options: {
    isQuitting: () => boolean;
    reload: () => void;
    showFallback: (reason: string) => void;
  },
): void {
  let lastCrashAt = -Infinity;
  let showingFallback = false;
  let unresponsive = false;
  let dialogOpen = false;
  let restartRequested = false;

  const canRecover = () => !options.isQuitting() && !win.isDestroyed();

  win.webContents.on('did-finish-load', () => {
    if (!win.webContents.getURL().startsWith('data:')) {
      showingFallback = false;
    }
  });

  win.webContents.on('render-process-gone', (_event, details) => {
    unresponsive = false;
    const restart = restartRequested;
    restartRequested = false;
    if (!canRecover() || details.reason === 'clean-exit') {
      return;
    }
    console.warn('[desktop] 页面进程退出', details.reason, details.exitCode);
    const now = Date.now();
    const repeated = now - lastCrashAt < RESTART_WINDOW_MS;
    lastCrashAt = now;
    if (restart || !repeated) {
      options.reload();
    } else if (!showingFallback) {
      showingFallback = true;
      options.showFallback('页面连续退出。请重试，或重新打开客户端。');
    }
  });

  win.on('responsive', () => {
    unresponsive = false;
  });
  win.on('unresponsive', async () => {
    unresponsive = true;
    if (!canRecover() || !win.isVisible() || dialogOpen) {
      return;
    }

    dialogOpen = true;
    try {
      const { response } = await dialog.showMessageBox(win, {
        buttons: ['继续等待', '重新加载'],
        cancelId: 0,
        defaultId: 0,
        message: '页面暂时无响应',
        detail: '重新加载可能会丢失尚未保存的内容。',
        type: 'warning',
      });
      if (response === 1 && unresponsive && canRecover()) {
        restartRequested = true;
        win.webContents.forcefullyCrashRenderer();
      }
    } catch (error) {
      console.warn('[desktop] 未能显示页面恢复提示', error);
    } finally {
      dialogOpen = false;
    }
  });
}
