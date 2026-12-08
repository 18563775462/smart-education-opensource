import type {
  DesktopSerialPort,
  DesktopSerialStatus,
} from '../shared/ipc';

interface SerialPortCandidate {
  portId: string;
  portName: string;
}

function normalizePortName(value: string): string {
  return value.replace(/^\/dev\//i, '').toLowerCase();
}

export function findSerialPort<T extends SerialPortCandidate>(
  ports: readonly T[],
  preferredPath: string,
): T | undefined {
  const preferred = normalizePortName(preferredPath);
  return ports.find(
    (port) =>
      port.portId === preferredPath ||
      normalizePortName(port.portName) === preferred,
  );
}

function serialHint(): string {
  if (process.platform === 'win32') {
    return '未检测到串口设备。请确认 USB 转串口驱动已安装（CH340/CP210x/FTDI），并在设备管理器的“端口 (COM 和 LPT)”中可见。';
  }
  if (process.platform === 'darwin') {
    return '未检测到串口设备。请确认 USB 转串口驱动已安装，并在 /dev 下可见 tty.* 或 cu.* 设备。';
  }
  return '未检测到串口设备，请确认驱动已安装且当前用户有串口访问权限。';
}

function describeError(error: unknown): string {
  const message = error instanceof Error ? error.message : String(error);
  return message.trim().slice(0, 300) || '串口组件加载失败';
}

export async function listSerialPorts(): Promise<DesktopSerialStatus> {
  try {
    // 延迟加载原生插件，缺少对应平台二进制时只影响设备面板，不影响其它功能。
    const { SerialPort } = await import('serialport');
    const ports = await SerialPort.list();
    return {
      available: true,
      ports: ports.map(
        (port): DesktopSerialPort => ({
          locationId: port.locationId,
          manufacturer: port.manufacturer,
          path: port.path,
          pnpId: port.pnpId,
          productId: port.productId,
          serialNumber: port.serialNumber,
          vendorId: port.vendorId,
        }),
      ),
      hint: ports.length ? undefined : serialHint(),
    };
  } catch (error) {
    return {
      available: false,
      error: describeError(error),
      hint: serialHint(),
      ports: [],
    };
  }
}
