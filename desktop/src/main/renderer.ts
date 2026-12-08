import { app, net, protocol } from 'electron';
import { existsSync } from 'node:fs';
import { readFile } from 'node:fs/promises';
import path from 'node:path';

import type { DesktopRuntimeConfig } from '../shared/ipc';

const APP_SCHEME = 'app';
export const APP_ORIGIN = 'app://edu-agent';
const AGENT_V2_PROXY_PREFIX = '/agent-v2-proxy';
// 未登录时直接访问动态路由会命中 SPA 404，因此从登录页进入；登录成功后由路由守卫跳回 Agent
const LOGIN_HASH_ROUTE = '/#/auth/login?redirect=/edu/agent';
const LOGIN_DEV_ROUTE = '/auth/login?redirect=/edu/agent';
const DEFAULT_DEV_SERVER = 'http://127.0.0.1:5777';

// Vite 产物文件名带内容哈希，可安全长期缓存；HTML 与配置必须每次校验。
const CACHEABLE_EXTENSIONS = new Set([
  '.css',
  '.gif',
  '.ico',
  '.jpeg',
  '.jpg',
  '.js',
  '.mjs',
  '.png',
  '.svg',
  '.ttf',
  '.webp',
  '.woff',
  '.woff2',
]);
const MIME_TYPES: Record<string, string> = {
  '.css': 'text/css; charset=utf-8',
  '.gif': 'image/gif',
  '.html': 'text/html; charset=utf-8',
  '.ico': 'image/x-icon',
  '.jpeg': 'image/jpeg',
  '.jpg': 'image/jpeg',
  '.js': 'text/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.map': 'application/json; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.png': 'image/png',
  '.svg': 'image/svg+xml',
  '.ttf': 'font/ttf',
  '.txt': 'text/plain; charset=utf-8',
  '.webp': 'image/webp',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
};

export function registerRendererScheme(): void {
  protocol.registerSchemesAsPrivileged([
    {
      scheme: APP_SCHEME,
      privileges: {
        corsEnabled: true,
        secure: true,
        standard: true,
        stream: true,
        supportFetchAPI: true,
      },
    },
  ]);
}

export function isDevMode(): boolean {
  return !app.isPackaged && process.env.AGENT_DESKTOP_DEV === '1';
}

export function createRenderer(
  getServerBase: () => string,
  captureAgentLinkCredentials: (headers: Headers) => void,
) {
  function devServerBase(): string {
    return (process.env.AGENT_DESKTOP_DEV_SERVER || DEFAULT_DEV_SERVER).replace(
      /\/+$/,
      '',
    );
  }

  function localRendererRoot(): string {
    return path.join(__dirname, '../web');
  }

  function hasLocalRenderer(): boolean {
    return existsSync(path.join(localRendererRoot(), 'index.html'));
  }

  function useLocalRenderer(): boolean {
    if (app.isPackaged) {
      return true;
    }
    if (isDevMode() && process.env.AGENT_DESKTOP_LOCAL !== '1') {
      return false;
    }
    return hasLocalRenderer();
  }

  function targetUrl(): string {
    // 开发模式默认连接 vite dev server；打包或显式开启本地资源时使用内置前端
    if (isDevMode() && !useLocalRenderer()) {
      return `${devServerBase()}${LOGIN_DEV_ROUTE}`;
    }
    if (useLocalRenderer()) {
      return `${APP_ORIGIN}/index.html${LOGIN_HASH_ROUTE}`;
    }
    return `${getServerBase()}${LOGIN_HASH_ROUTE}`;
  }

  function trustedOrigin(): string {
    if (useLocalRenderer()) {
      return APP_ORIGIN;
    }
    try {
      return new URL(targetUrl()).origin;
    } catch {
      return '';
    }
  }

  function isTrustedUrl(url: string, origin = trustedOrigin()): boolean {
    if (!origin) {
      return false;
    }
    if (origin === APP_ORIGIN) {
      return url === APP_ORIGIN || url.startsWith(`${APP_ORIGIN}/`);
    }
    try {
      return new URL(url).origin === origin;
    } catch {
      return false;
    }
  }

  async function handleAgentV2Proxy(
    request: Request,
    url: URL,
  ): Promise<Response> {
    const suffix = url.pathname.slice(AGENT_V2_PROXY_PREFIX.length) || '/';
    const target = `${getServerBase()}/agent-v2-api${suffix}${url.search}`;
    const headers = new Headers();
    request.headers.forEach((value, key) => {
      const lower = key.toLowerCase();
      // 由主进程重新发起请求，逐跳头和来源头不应转发
      if (
        [
          'accept-encoding',
          'connection',
          'content-length',
          'host',
          'origin',
          'referer',
        ].includes(lower)
      ) {
        return;
      }
      headers.set(key, value);
    });
    // 同步 agent-link 登录凭据（内置前端经本地代理访问 agent-v2 时）
    captureAgentLinkCredentials(headers);
    try {
      const body = ['GET', 'HEAD'].includes(request.method)
        ? undefined
        : await request.arrayBuffer();
      const response = await net.fetch(target, {
        body,
        headers,
        method: request.method,
        redirect: 'follow',
      });
      return new Response(response.body, {
        headers: response.headers,
        status: response.status,
        statusText: response.statusText,
      });
    } catch (error) {
      return new Response(JSON.stringify({ error: String(error) }), {
        headers: { 'content-type': 'application/json; charset=utf-8' },
        status: 502,
      });
    }
  }

  async function handleLocalRendererRequest(request: Request): Promise<Response> {
    let url: URL;
    try {
      url = new URL(request.url);
    } catch {
      return new Response('Bad Request', { status: 400 });
    }
    if (url.hostname !== 'edu-agent') {
      return new Response('Not Found', { status: 404 });
    }
    if (
      url.pathname === AGENT_V2_PROXY_PREFIX ||
      url.pathname.startsWith(`${AGENT_V2_PROXY_PREFIX}/`)
    ) {
      return handleAgentV2Proxy(request, url);
    }

    let pathname: string;
    try {
      pathname = decodeURIComponent(url.pathname);
    } catch {
      return new Response('Bad Request', { status: 400 });
    }
    if (!pathname || pathname === '/') {
      pathname = '/index.html';
    }

    const root = path.resolve(localRendererRoot());
    const filePath = path.resolve(root, `.${pathname}`);
    if (filePath !== root && !filePath.startsWith(`${root}${path.sep}`)) {
      return new Response('Forbidden', { status: 403 });
    }

    const extension = path.extname(filePath).toLowerCase();
    const contentType = MIME_TYPES[extension] ?? 'application/octet-stream';
    // 带内容哈希的静态资源可长期缓存：避免每次启动重新读取与解码，
    // 同时让 Chromium 复用磁盘缓存，显著缩短二次启动首屏时间。
    const cacheable = CACHEABLE_EXTENSIONS.has(extension);
    try {
      const data = await readFile(filePath);
      return new Response(new Uint8Array(data), {
        headers: {
          'content-type': contentType,
          ...(cacheable
            ? { 'cache-control': 'public, max-age=31536000, immutable' }
            : { 'cache-control': 'no-cache' }),
        },
      });
    } catch {
      if (pathname === '/index.html') {
        return new Response('安装包缺少内置页面，请重新安装客户端。', {
          headers: { 'content-type': 'text/plain; charset=utf-8' },
          status: 503,
        });
      }
      if (extension) {
        return new Response('Not Found', { status: 404 });
      }
      const html = await readFile(path.join(root, 'index.html'));
      return new Response(new Uint8Array(html), {
        headers: {
          'cache-control': 'no-cache',
          'content-type': 'text/html; charset=utf-8',
        },
      });
    }
  }

  function registerLocalRendererProtocol(): void {
    if (!useLocalRenderer()) {
      return;
    }
    protocol.handle(APP_SCHEME, handleLocalRendererRequest);
  }

  function currentRuntimeConfig(): DesktopRuntimeConfig {
    return {
      // 内置前端通过 app:// 加载，Agent V2 服务未放行自定义协议时走主进程代理，
      // 避免浏览器 CORS 预检失败；远程页面模式仍直接访问服务地址。
      agentV2ApiURL: useLocalRenderer()
        ? `${APP_ORIGIN}${AGENT_V2_PROXY_PREFIX}`
        : `${getServerBase()}/agent-v2-api`,
      apiURL: `${getServerBase()}/admin-api`,
    };
  }

  return { currentRuntimeConfig, isTrustedUrl, registerLocalRendererProtocol, targetUrl, trustedOrigin };
}
