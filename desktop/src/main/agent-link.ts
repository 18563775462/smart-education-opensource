import type { AgentLinkStatus, DesktopToolInvokeResult } from '../shared/ipc';

import type { ToolHost } from './tools/registry';

const PING_INTERVAL_MS = 25_000;
const INACTIVITY_LIMIT_MS = 75_000;
const AUTH_TIMEOUT_MS = 45_000;
const RECONNECT_BASE_MS = 2_000;
const RECONNECT_MAX_MS = 30_000;

const CATALOG_FALLBACK_URL = 'wss://edu.example.com/agent-v2-api/api/v2/education-agent/desktop-ws';

export interface AgentLinkCredentials {
  token: string;
  tenantId: number;
}

export interface AgentLinkOptions {
  clientVersion: string;
  toolHost: ToolHost;
  getServerBase: () => string;
  getStatus?: () => AgentLinkStatus;
  onStatus?: (status: AgentLinkStatus) => void;
  /** 冒烟/本地联调专用：直接指定 ws(s):// 端点，覆盖 serverBase 推导 */
  overrideUrl?: () => string | undefined;
}

interface PendingInvoke {
  callId: string;
}

type LinkState = AgentLinkStatus['state'];

/**
 * 端侧工具反向回调客户端（P2）：main 进程主动外连 agent-v2 云端编排器，
 * 接收 tool.invoke 并经本地 ToolHost（校验 → PROPOSE 授权弹窗 → 审计 → 执行）
 * 处理后回传 tool.result。断线指数退避重连；凭据失效时停止重试等待更新。
 */
export class AgentLink {
  private credentials: AgentLinkCredentials | null = null;
  private socket: WebSocket | null = null;
  private state: LinkState = 'offline';
  private lastDetail: string | undefined;
  private lastStatus: AgentLinkStatus | null = null;
  private reconnectTimer: NodeJS.Timeout | null = null;
  private pingTimer: NodeJS.Timeout | null = null;
  private inactivityTimer: NodeJS.Timeout | null = null;
  private authTimer: NodeJS.Timeout | null = null;
  private reconnectDelay = RECONNECT_BASE_MS;
  private stopped = true;
  private readonly pending = new Map<string, PendingInvoke>();

  constructor(private readonly options: AgentLinkOptions) {}

  // ------------------------------------------------------------------
  // 生命周期
  // ------------------------------------------------------------------

  start(): void {
    if (!this.stopped) {
      return;
    }
    this.stopped = false;
    this.scheduleConnect(0);
  }

  stop(): void {
    this.stopped = true;
    this.clearTimers();
    this.closeSocket(1000, 'client stopped');
    this.setState('offline', '链路已停止');
  }

  /** 更新凭据（token 变化时重连）；传 null 表示登出并断开。 */
  setCredentials(credentials: AgentLinkCredentials | null): void {
    const changed =
      (!credentials && this.credentials) ||
      (credentials && (!this.credentials ||
        this.credentials.token !== credentials.token ||
        this.credentials.tenantId !== credentials.tenantId));
    this.credentials = credentials;
    if (!credentials) {
      this.clearTimers();
      this.closeSocket(1000, 'credentials cleared');
      this.setState('offline', '未获得登录凭据');
      return;
    }
    if (changed && !this.stopped) {
      this.clearTimers();
      this.closeSocket(1000, 'credentials changed');
      this.scheduleConnect(0);
    }
    if (this.stopped) {
      this.start();
    }
  }

  captureCredentials(headers: Headers | Record<string, string>): void {
    const resolve = (name: string): string | undefined =>
      headers instanceof Headers ? headers.get(name) ?? undefined : headers[name];
    // 云端网关会补上 Bearer 前缀。
    const token = resolve('authorization')?.trim().replace(/^Bearer\s+/i, '');
    if (!token) {
      return;
    }
    const tenant = resolve('tenant-id')?.trim();
    const tenantId = tenant && /^\d+$/.test(tenant) ? Number(tenant) : 1;
    this.setCredentials({ token: token.trim(), tenantId });
  }

  getStatus(): AgentLinkStatus {
    if (this.lastStatus) {
      return this.lastStatus;
    }
    return {
      state: 'offline',
      detail: '尚未连接',
      server: this.serverUrl() ?? undefined,
      updatedAt: new Date().toISOString(),
    };
  }

  // ------------------------------------------------------------------
  // 连接管理
  // ------------------------------------------------------------------

  private serverUrl(): string | null {
    const override = this.options.overrideUrl?.();
    if (override) {
      return override;
    }
    const base = this.options.getServerBase().replace(/\/+$/, '');
    if (!base) {
      return null;
    }
    const wsBase = base.startsWith('https://')
      ? `wss://${base.slice('https://'.length)}`
      : base.startsWith('http://')
        ? `ws://${base.slice('http://'.length)}`
        : base;
    if (!/^wss?:\/\//.test(wsBase)) {
      return null;
    }
    return `${wsBase}/agent-v2-api/api/v2/education-agent/desktop-ws`;
  }

  private scheduleConnect(delayMs: number): void {
    this.clearTimers();
    this.reconnectTimer = setTimeout(() => void this.connect(), delayMs);
  }

  private async connect(): Promise<void> {
    if (this.stopped || !this.credentials) {
      return;
    }
    if (typeof WebSocket === 'undefined') {
      this.setState('error', '当前运行时不支持 WebSocket');
      return;
    }
    const url = this.serverUrl() ?? CATALOG_FALLBACK_URL;
    if (!this.credentials.token.trim()) {
      this.setState('offline', '登录凭据为空，等待 renderer 同步');
      return;
    }
    this.setState('connecting');
    let socket: WebSocket;
    try {
      socket = new WebSocket(url);
    } catch (error) {
      this.scheduleReconnect(`无法创建连接：${describe(error)}`);
      return;
    }
    this.socket = socket;
    socket.onopen = () => {
      this.send(socket, {
        type: 'auth',
        token: this.credentials?.token ?? '',
        tenantId: this.credentials?.tenantId ?? 1,
        client: {
          name: 'education-agent-desktop',
          version: this.options.clientVersion,
        },
      });
      this.authTimer = setTimeout(() => {
        if (socket === this.socket && socket.readyState === WebSocket.OPEN) {
          socket.close(4000, 'auth timeout');
        }
      }, AUTH_TIMEOUT_MS);
      this.armInactivity();
    };
    socket.onmessage = (event) => {
      if (socket !== this.socket) {
        return;
      }
      this.armInactivity();
      void this.handleMessage(socket, event.data);
    };
    socket.onclose = (event) => {
      if (socket !== this.socket) {
        return;
      }
      this.socket = null;
      this.clearHeartbeat();
      if (this.stopped) {
        return;
      }
      if (event.code === 4401) {
        this.setState('error', this.lastDetail || '云端身份校验失败，等待新凭据');
        return;
      }
      this.scheduleReconnect(`连接关闭（${event.code || 'n/a'}）`);
    };
    socket.onerror = () => {
      if (socket === this.socket) {
        this.lastDetail = '网络错误';
      }
    };
  }

  private scheduleReconnect(reason: string): void {
    this.setState('connecting', reason);
    this.scheduleConnect(this.reconnectDelay);
    this.reconnectDelay = Math.min(this.reconnectDelay * 2, RECONNECT_MAX_MS);
  }

  private closeSocket(code: number, reason: string): void {
    const socket = this.socket;
    this.socket = null;
    this.clearHeartbeat();
    if (socket && (socket.readyState === WebSocket.OPEN || socket.readyState === WebSocket.CONNECTING)) {
      try {
        socket.close(code, reason);
      } catch {
        // CONNECTING 状态下 close 可能抛 InvalidStateError，忽略即可
      }
    }
  }

  private clearTimers(): void {
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
    this.clearHeartbeat();
    if (this.authTimer) {
      clearTimeout(this.authTimer);
      this.authTimer = null;
    }
  }

  private clearHeartbeat(): void {
    if (this.pingTimer) {
      clearInterval(this.pingTimer);
      this.pingTimer = null;
    }
    if (this.inactivityTimer) {
      clearTimeout(this.inactivityTimer);
      this.inactivityTimer = null;
    }
  }

  private armInactivity(): void {
    if (this.inactivityTimer) {
      clearTimeout(this.inactivityTimer);
    }
    this.inactivityTimer = setTimeout(() => {
      this.lastDetail = '链路空闲超时';
      this.closeSocket(4008, 'inactivity');
    }, INACTIVITY_LIMIT_MS);
    if (!this.pingTimer) {
      this.pingTimer = setInterval(() => {
        const socket = this.socket;
        if (socket && socket.readyState === WebSocket.OPEN) {
          this.send(socket, { type: 'ping' });
        }
      }, PING_INTERVAL_MS);
    }
  }

  // ------------------------------------------------------------------
  // 消息处理
  // ------------------------------------------------------------------

  private async handleMessage(socket: WebSocket, raw: unknown): Promise<void> {
    if (typeof raw !== 'string') {
      return;
    }
    let message: Record<string, unknown>;
    try {
      message = JSON.parse(raw) as Record<string, unknown>;
    } catch {
      return;
    }
    switch (message.type) {
      case 'auth.ok': {
        clearTimeout(this.authTimer ?? undefined);
        this.authTimer = null;
        this.reconnectDelay = RECONNECT_BASE_MS;
        this.setState('online');
        this.send(socket, { type: 'tool.catalog', tools: this.catalog() });
        return;
      }
      case 'auth.error': {
        this.lastDetail = typeof message.message === 'string' ? message.message : '身份校验失败';
        this.setState('error', this.lastDetail);
        this.closeSocket(1000, 'auth error');
        return;
      }
      case 'tool.invoke': {
        await this.runInvoke(socket, message);
        return;
      }
      case 'pong':
        return;
      default:
        return;
    }
  }

  private async runInvoke(socket: WebSocket, message: Record<string, unknown>): Promise<void> {
    const callId = typeof message.callId === 'string' ? message.callId : '';
    const tool = typeof message.tool === 'string' ? message.tool : '';
    if (!callId || !tool || !this.options.toolHost.hasTool(tool)) {
      this.send(socket, {
        callId: callId || 'unknown',
        error: `桌面端未注册工具：${tool || '(空)'}`,
        ok: false,
        type: 'tool.result',
      });
      return;
    }
    if (this.pending.has(callId)) {
      this.send(socket, {
        callId,
        error: '同一 callId 的调用正在进行中',
        ok: false,
        type: 'tool.result',
      });
      return;
    }
    this.pending.set(callId, { callId });
    let result: DesktopToolInvokeResult;
    try {
      result = await this.options.toolHost.invoke({
        args: message.args,
        callId,
        tool,
      });
    } catch (error) {
      result = {
        callId,
        durationMs: 0,
        error: describe(error),
        ok: false,
      };
    } finally {
      this.pending.delete(callId);
    }
    this.send(socket, {
      callId,
      canceled: result.canceled === true ? true : undefined,
      data: result.ok ? result.data : undefined,
      durationMs: result.durationMs,
      error: result.ok ? undefined : result.error,
      ok: result.ok,
      type: 'tool.result',
    });
  }

  private catalog(): Array<Record<string, unknown>> {
    try {
      return this.options.toolHost.listTools().tools.map((spec) => ({
        category: spec.category,
        code: spec.code,
        description: spec.description,
        parameters: spec.parameters,
        risk: spec.risk,
        timeoutMs: spec.timeoutMs,
        cancellable: spec.cancellable,
      }));
    } catch {
      return [];
    }
  }

  private send(socket: WebSocket, payload: Record<string, unknown>): void {
    if (socket.readyState !== WebSocket.OPEN) {
      return;
    }
    try {
      socket.send(JSON.stringify(payload));
    } catch (error) {
      this.lastDetail = `发送失败：${describe(error)}`;
    }
  }

  // ------------------------------------------------------------------

  private setState(state: LinkState, detail?: string): void {
    if (detail !== undefined) {
      this.lastDetail = detail;
    }
    this.state = state;
    this.lastStatus = {
      state,
      detail: this.lastDetail,
      server: this.serverUrl() ?? undefined,
      updatedAt: new Date().toISOString(),
    };
    this.options.onStatus?.(this.lastStatus);
  }
}

function describe(error: unknown): string {
  return error instanceof Error ? error.message : String(error);
}

export function createAgentLink(options: AgentLinkOptions): AgentLink {
  return new AgentLink(options);
}
