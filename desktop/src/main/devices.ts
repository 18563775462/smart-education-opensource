// 扫描、串口、打印属于低频设备能力，改为首次使用时动态加载，
// 避免启动阶段解析它们的依赖（scanner 会引入 child_process 等模块）。
type ScannerModule = typeof import('./scanner.js');
type SerialModule = typeof import('./serial.js');
type PrinterModule = typeof import('./printer.js');

let scannerModule: Promise<ScannerModule> | undefined;
let serialModule: Promise<SerialModule> | undefined;
let printerModule: Promise<PrinterModule> | undefined;

export function loadScanner(): Promise<ScannerModule> {
  scannerModule ??= import('./scanner.js');
  return scannerModule;
}

export function loadSerial(): Promise<SerialModule> {
  serialModule ??= import('./serial.js');
  return serialModule;
}

export function loadPrinter(): Promise<PrinterModule> {
  printerModule ??= import('./printer.js');
  return printerModule;
}
