import { BrowserWindow } from 'electron';
import type { WebContents } from 'electron';

import type {
  DesktopPrintOptions,
  DesktopPrintResult,
  DesktopPrinter,
} from '../shared/ipc';

interface RawPrinterInfo {
  description?: string;
  displayName?: string;
  isDefault?: boolean;
  name: string;
}

export async function listPrinters(
  contents: WebContents,
): Promise<DesktopPrinter[]> {
  const printers = (await contents.getPrintersAsync()) as RawPrinterInfo[];
  return printers
    .map((printer) => ({
      description: printer.description ?? '',
      displayName: printer.displayName || printer.name,
      isDefault: Boolean(printer.isDefault),
      name: printer.name,
    }))
    .sort(
      (left, right) =>
        Number(right.isDefault) - Number(left.isDefault) ||
        left.displayName.localeCompare(right.displayName, 'zh-CN'),
    );
}

export function printCurrentPage(
  contents: WebContents,
  options: DesktopPrintOptions = {},
): Promise<DesktopPrintResult> {
  return new Promise((resolve) => {
    contents.print(
      {
        deviceName: options.deviceName,
        printBackground: true,
        silent: options.silent === true,
      },
      (success, failureReason) => resolve({ failureReason, success }),
    );
  });
}

function testPageHtml(): string {
  return `<!doctype html>
<html lang="zh-CN">
<head><meta charset="utf-8" /><title>打印测试页</title></head>
<body style="margin:24px;font-family:'Microsoft YaHei','PingFang SC',sans-serif;color:#111827">
  <h1 style="font-size:20px;margin:0 0 12px">智慧教育 Agent 打印测试页</h1>
  <p style="font-size:13px;line-height:1.8;margin:0 0 8px">如果您能看到本页，说明当前打印机连接正常。</p>
  <p style="font-size:12px;color:#6b7280;margin:0">打印时间：${new Date().toLocaleString('zh-CN')}</p>
</body>
</html>`;
}

export async function printTestPage(
  deviceName?: string,
): Promise<DesktopPrintResult> {
  const testWindow = new BrowserWindow({
    show: false,
    webPreferences: {
      sandbox: true,
    },
  });
  try {
    await testWindow.loadURL(
      `data:text/html;charset=utf-8,${encodeURIComponent(testPageHtml())}`,
    );
    return await new Promise<DesktopPrintResult>((resolve) => {
      testWindow.webContents.print(
        {
          deviceName,
          printBackground: true,
          silent: true,
        },
        (success, failureReason) => resolve({ failureReason, success }),
      );
    });
  } finally {
    if (!testWindow.isDestroyed()) {
      testWindow.destroy();
    }
  }
}
