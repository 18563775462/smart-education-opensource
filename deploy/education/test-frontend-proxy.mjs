#!/usr/bin/env node
/**
 * Opt-in Docker proxy checks with isolated synthetic backends only.
 * Uses an already-present official Nginx image; never builds/pulls images, logs
 * request headers, or contacts the application's Java/Agent/model services.
 */
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { chmod, copyFile, mkdir, mkdtemp, rm, writeFile } from 'node:fs/promises';
import http from 'node:http';
import { basename, dirname, join, resolve } from 'node:path';
import { performance } from 'node:perf_hooks';
import { fileURLToPath } from 'node:url';

const directory = dirname(fileURLToPath(import.meta.url));
// Docker Desktop/Colima shares the repository, not necessarily macOS's private tmp.
const fixtureParent = resolve(process.env.EDU_PROXY_FIXTURE_PARENT || directory);
const fixturePrefix = '.frontend-proxy-test-';
const image = process.env.EDU_PROXY_NGINX_IMAGE || 'nginx:1.30.6-alpine';
if (!/^(?:docker\.io\/library\/)?nginx:1\.30\.6-alpine(?:@sha256:[a-f0-9]{64})?$/.test(image)) {
  throw new Error('Use the already-present official nginx:1.30.6-alpine image or its pinned digest');
}
const id = `${process.pid}-${randomBytes(5).toString('hex')}`;
const prefix = `edu-front-proxy-${id}`;
const label = 'education.frontend-proxy-probe';
const network = `${prefix}-net`;
const names = [`${prefix}-java`, `${prefix}-agent`, `${prefix}-front`];
// Documentation-only IP ranges and synthetic hostnames, never real credentials.
const hostileForwarding = {
  Forwarded: 'for=203.0.113.9;host=synthetic-hostile.invalid;proto=https',
  'X-Forwarded-Prefix': '/synthetic-hostile-prefix',
  'X-Forwarded-Host': 'synthetic-hostile.invalid',
  'X-Forwarded-Port': '443',
  'X-Forwarded-Proto': 'https',
  'X-Forwarded-For': '203.0.113.9',
  'X-Forwarded-Ssl': 'on',
  'X-Forwarded-Server': 'synthetic-hostile.invalid',
  'X-Real-IP': '198.51.100.9',
};
const checks = [];
let fixture;
let stage = 'preflight';
let cleanupPromise;

function docker(args, optional = false) {
  try {
    return execFileSync('docker', args, {
      encoding: 'utf8', timeout: 25_000, maxBuffer: 2 * 1024 * 1024,
      stdio: ['ignore', 'pipe', 'pipe'],
    }).trim();
  } catch (error) {
    if (optional) return undefined;
    const stderr = String(error?.stderr || '');
    const category = /mount|shared/i.test(stderr) ? 'bind-mount unavailable'
      : /unknown flag|unknown option/i.test(stderr) ? 'unsupported Docker option'
        : /permission denied|not permitted/i.test(stderr) ? 'permission denied'
          : /not found|No such image/i.test(stderr) ? 'required local image or path unavailable' : 'Docker failure';
    throw new Error(`Synthetic Docker ${args[0]} operation failed at ${stage}: ${category}`);
  }
}
function inspect(name) {
  const value = docker(['container', 'inspect', name], true);
  return value ? JSON.parse(value)[0] : undefined;
}
function check(name, condition) {
  assert.ok(condition, name);
  checks.push(name);
}
function cleanup() {
  if (cleanupPromise) return cleanupPromise;
  cleanupPromise = (async () => {
    // Delete only exact resources carrying this run's unique ownership label.
    for (const name of names) {
      if (inspect(name)?.Config?.Labels?.[label] === id) {
        docker(['container', 'rm', '--force', name], true);
      }
    }
    const value = docker(['network', 'inspect', network], true);
    if (value && JSON.parse(value)[0]?.Labels?.[label] === id) {
      docker(['network', 'rm', network], true);
    }
    if (fixture && dirname(fixture) === fixtureParent && basename(fixture).startsWith(fixturePrefix)) {
      await rm(fixture, { recursive: true, force: true });
    }
  })();
  return cleanupPromise;
}
for (const signal of ['SIGINT', 'SIGTERM']) {
  process.once(signal, () => { void cleanup().finally(() => process.exit(signal === 'SIGINT' ? 130 : 143)); });
}

const stubConfig = `
load_module /usr/lib/nginx/modules/ngx_http_js_module.so;
worker_processes 1;
pid /tmp/nginx.pid;
error_log /dev/stderr crit;
events { worker_connections 128; }
http {
    access_log off;
    # r.send() is deliberately small: disable the stub's own write coalescing
    # so the check measures the deployment proxy, not a 1460-byte stub buffer.
    postpone_output 0;
    client_body_temp_path /tmp/client-body;
    proxy_temp_path /tmp/proxy;
    fastcgi_temp_path /tmp/fastcgi;
    uwsgi_temp_path /tmp/uwsgi;
    scgi_temp_path /tmp/scgi;
    js_import probe from /probe/stub.mjs;
    server {
        listen 48080;
        listen 48090;
        location / { js_content probe.handle; }
    }
}
`;
const stubJavaScript = `
import crypto from 'crypto';

function forwardingSafe(r) {
    const real = r.headersIn['X-Real-IP'] || '';
    return !r.headersIn.Forwarded
        && !r.headersIn['X-Forwarded-Prefix']
        && !r.headersIn['X-Forwarded-Ssl']
        && !r.headersIn['X-Forwarded-Server']
        && r.headersIn.Host === '127.0.0.1'
        && r.headersIn['X-Forwarded-Host'] === r.headersIn.Host
        && r.headersIn['X-Forwarded-Port'] === '8080'
        && r.headersIn['X-Forwarded-Proto'] === 'http'
        && real !== '' && real === r.headersIn['X-Forwarded-For']
        && real !== '203.0.113.9' && real !== '198.51.100.9';
}

async function handle(r) {
    if (r.uri === '/infra/ws') {
        if ((r.headersIn.Upgrade || '').toLowerCase() !== 'websocket'
            || (r.headersIn.Connection || '').toLowerCase().indexOf('upgrade') < 0) {
            r.return(400, 'upgrade headers missing');
            return;
        }
        r.headersOut.Upgrade = 'websocket';
        r.headersOut.Connection = 'Upgrade';
        r.headersOut['Sec-WebSocket-Accept'] = crypto.createHash('sha1')
            .update((r.headersIn['Sec-WebSocket-Key'] || '') + '258EAFA5-E914-47DA-95CA-C5AB0DC85B11')
            .digest('base64');
        r.headersOut['X-Synthetic-Upstream'] = String(r.variables.server_port);
        r.headersOut['X-Synthetic-Forwarding-Safe'] = String(forwardingSafe(r));
        r.return(101);
        return;
    }
    if (r.uri.indexOf('/sse') >= 0 || r.uri.indexOf('/chat-stream') >= 0) {
        r.status = 200;
        r.headersOut['Content-Type'] = 'text/event-stream';
        r.headersOut['Cache-Control'] = 'no-store';
        r.headersOut['X-Synthetic-Upstream'] = String(r.variables.server_port);
        r.sendHeader();
        r.send('event: token\\ndata: {"event":"token","data":"synthetic-first"}\\n\\n');
        await new Promise(function(resolve) { setTimeout(resolve, 700); });
        r.send('event: result\\ndata: {"event":"result","data":"synthetic-first-final"}\\n\\n');
        r.finish();
        return;
    }
    const code = /\\/status\\/(401|403|404|500)$/.exec(r.uri);
    r.headersOut['Content-Type'] = 'application/json';
    r.return(code ? Number(code[1]) : 200, JSON.stringify({
        synthetic: true,
        method: r.method,
        uri: r.uri,
        args: r.variables.args || '',
        requestUri: r.variables.request_uri,
        upstreamPort: String(r.variables.server_port),
        forwardingSanitized: forwardingSafe(r)
    }));
}
export default { handle };
`;

async function request(base, path, options = {}) {
  return fetch(`${base}${path}`, { ...options, signal: AbortSignal.timeout(8000), redirect: 'manual' });
}
async function waitFor(base, path) {
  for (let attempt = 0; attempt < 60; attempt++) {
    try {
      const response = await request(base, path);
      await response.arrayBuffer();
      if (response.status === 200) return;
    } catch { /* Only the isolated fixture endpoints are retried during startup. */ }
    await new Promise((done) => setTimeout(done, 100));
  }
  throw new Error('Isolated synthetic frontend or backend did not become ready');
}
function startContainer(name, alias, config, frontend = false) {
  const args = ['run', '--detach', '--pull', 'never', '--name', name,
    '--label', `${label}=${id}`, '--network', network, '--network-alias', alias,
    '--user', '101:101', '--read-only', '--cap-drop', 'ALL', '--security-opt', 'no-new-privileges',
    '--tmpfs', '/tmp:rw,noexec,nosuid,size=64m,mode=1777',
    '--mount', `type=bind,src=${fixture},dst=/probe,readonly`,
    '--entrypoint', 'nginx'];
  if (frontend) {
    args.push('--publish', '127.0.0.1:0:8080',
      '--mount', `type=bind,src=${join(fixture, 'html')},dst=/usr/share/nginx/html,readonly`);
  }
  args.push(image, '-c', `/probe/${config}`, '-g', 'daemon off;');
  docker(args);
}
async function websocket(base, forwarded = {}) {
  return new Promise((accept, reject) => {
    const endpoint = new URL(base);
    const req = http.request({
      hostname: endpoint.hostname, port: endpoint.port, path: '/infra/ws?probe=synthetic-not-a-credential',
      headers: { ...forwarded, Upgrade: 'websocket', Connection: 'Upgrade', 'Sec-WebSocket-Version': '13',
        'Sec-WebSocket-Key': Buffer.alloc(16, 1).toString('base64') },
    });
    req.setTimeout(5000, () => { req.destroy(); reject(new Error('Synthetic WebSocket upgrade timed out')); });
    req.once('error', () => reject(new Error('Synthetic WebSocket upgrade failed')));
    req.once('response', (response) => {
      response.resume(); reject(new Error(`Synthetic WebSocket returned HTTP ${response.statusCode}`));
    });
    req.once('upgrade', (response, socket) => {
      const result = { status: response.statusCode, headers: response.headers };
      socket.destroy(); accept(result);
    });
    req.end();
  });
}

let failure;
let timing;
let architecture;
try {
  const present = JSON.parse(docker(['image', 'inspect', image]))[0];
  architecture = `${present.Os}/${present.Architecture}`;
  fixture = await mkdtemp(join(fixtureParent, fixturePrefix));
  await chmod(fixture, 0o755);
  await mkdir(join(fixture, 'html'), { mode: 0o755 });
  await mkdir(join(fixture, 'html', 'assets'), { mode: 0o755 });
  await writeFile(join(fixture, 'html', 'index.html'), '<!doctype html><title>Synthetic only</title>EDUCATION_PROXY_SYNTHETIC_INDEX\n', { mode: 0o644 });
  await writeFile(join(fixture, 'html', 'assets', 'probe.js'), 'globalThis.syntheticOnly = true;\n', { mode: 0o644 });
  await writeFile(join(fixture, 'stub.conf'), stubConfig, { mode: 0o644 });
  await writeFile(join(fixture, 'stub.mjs'), stubJavaScript, { mode: 0o644 });
  await copyFile(join(directory, 'nginx.conf'), join(fixture, 'frontend.conf'));
  await chmod(join(fixture, 'frontend.conf'), 0o644);
  stage = 'network-create';
  docker(['network', 'create', '--driver', 'bridge', '--label', `${label}=${id}`, network]);
  stage = 'synthetic-upstreams';
  startContainer(names[0], 'server', 'stub.conf');
  startContainer(names[1], 'agent-v2', 'stub.conf');
  stage = 'frontend-start';
  startContainer(names[2], 'frontend-probe', 'frontend.conf', true);
  const front = inspect(names[2]);
  const published = front.NetworkSettings.Ports['8080/tcp'].find((item) => item.HostIp === '127.0.0.1');
  assert.ok(published && /^\d+$/.test(published.HostPort), 'Loopback-only dynamic fixture port');
  const base = `http://127.0.0.1:${published.HostPort}`;
  stage = 'readiness';
  await waitFor(base, '/healthz');
  await waitFor(base, '/admin-api/_synthetic/ready');
  await waitFor(base, '/agent-v2-api/api/v2/education-agent/_synthetic/ready');

  stage = 'rootless-and-health';
  for (const name of names) {
    const metadata = inspect(name);
    check(`${name === names[2] ? 'frontend' : name === names[0] ? 'java-stub' : 'agent-stub'} UID101/read-only/cap-drop`,
      metadata.Config.User === '101:101' && metadata.HostConfig.ReadonlyRootfs
      && metadata.HostConfig.CapDrop.includes('ALL'));
  }
  const health = await request(base, '/healthz');
  check('frontend health is plain synthetic-independent 200', health.status === 200 && (await health.text()).trim() === 'ok');

  stage = 'path-and-query-routing';
  for (const [path, uri, port] of [
    ['/admin-api/_synthetic/probe.jpg?keep=a%20b&probe=2', '/admin-api/_synthetic/probe.jpg', '48080'],
    ['/admin-api/_synthetic/probe.json?keep=1&keep=2', '/admin-api/_synthetic/probe.json', '48080'],
    ['/agent-v2-api/api/v2/education-agent/probe.json?keep=a%20b&probe=2', '/api/v2/education-agent/probe.json', '48090'],
  ]) {
    const response = await request(base, path);
    const value = await response.json();
    check(`API route/prefix/query ${uri}`, response.status === 200 && value.synthetic
      && value.uri === uri && value.upstreamPort === port && value.args === path.split('?')[1]);
    check(`API no-store/no wildcard CORS ${uri}`, response.headers.get('cache-control')?.includes('no-store')
      && response.headers.get('access-control-allow-origin') !== '*');
  }
  stage = 'upstream-error-forwarding';
  for (const prefixPath of ['/admin-api/_synthetic', '/agent-v2-api/api/v2/education-agent/_synthetic']) {
    for (const status of [401, 403, 404, 500]) {
      const response = await request(base, `${prefixPath}/status/${status}`);
      const value = await response.json();
      check(`upstream ${status} is not SPA ${prefixPath}`, response.status === status && value.synthetic === true);
    }
  }
  stage = 'hostile-forwarding-sanitization';
  for (const path of ['/admin-api/_synthetic/forwarding.json', '/agent-v2-api/api/v2/education-agent/forwarding.json']) {
    const response = await request(base, path, { headers: hostileForwarding });
    const value = await response.json();
    check(`hostile forwarding metadata cleared/rewritten ${path}`,
      response.status === 200 && value.synthetic === true && value.forwardingSanitized === true);
  }
  stage = 'deny-and-static-routing';
  for (const path of ['/actuator/health', '/admin-api/actuator/health', '/admin-api/swagger-ui/index.html',
    '/admin-api/v3/api-docs', '/druid/', '/agent-v2-api/docs', '/agent-v2-api/redoc',
    '/agent-v2-api/openapi.json', '/.env', '/.git/config', '/assets/missing.js', '/js/missing.js']) {
    const response = await request(base, path);
    await response.arrayBuffer();
    check(`blocked or missing static ${path}`, [403, 404].includes(response.status));
  }
  for (const path of ['/education/agent', '/synthetic-navigation', '/infra/job/log', '/infra/codegen/edit']) {
    const response = await request(base, path);
    check(`SPA navigation ${path}`, response.status === 200 && (await response.text()).includes('EDUCATION_PROXY_SYNTHETIC_INDEX'));
  }
  const asset = await request(base, '/assets/probe.js');
  check('existing static asset served', asset.status === 200 && (await asset.text()).includes('syntheticOnly'));
  check('minimal security headers preserved', asset.headers.get('x-content-type-options') === 'nosniff'
    && asset.headers.get('content-security-policy')?.includes("frame-ancestors 'self'")
    && asset.headers.get('x-frame-options') === 'SAMEORIGIN');

  stage = 'native-like-SSE-flush';
  const started = performance.now();
  const sse = await request(base, '/agent-v2-api/api/v2/education-agent/chat-stream', {
    method: 'POST', headers: { 'Content-Type': 'application/json', 'Accept-Encoding': 'gzip' }, body: '{"synthetic":true}',
  });
  let text = '';
  let first;
  let terminal;
  const decoder = new TextDecoder();
  for await (const chunk of sse.body) {
    text += decoder.decode(chunk, { stream: true });
    if (first === undefined && text.includes('event: token')) first = performance.now() - started;
    if (terminal === undefined && text.includes('event: result')) terminal = performance.now() - started;
  }
  timing = { firstChunkMs: Math.round(first ?? -1), terminalChunkMs: Math.round(terminal ?? -1) };
  check('SSE response is uncompressed event-stream', sse.status === 200
    && sse.headers.get('content-type')?.includes('text/event-stream') && !sse.headers.get('content-encoding'));
  check('first SSE chunk arrives before delayed terminal (no response buffering)',
    first !== undefined && terminal !== undefined && terminal - first >= 350);
  check('SSE preserves synthetic chunks and reaches Agent port',
    text.includes('synthetic-first-final') && sse.headers.get('x-synthetic-upstream') === '48090');

  stage = 'websocket-upgrade';
  const ws = await websocket(base);
  check('WebSocket Upgrade/Connection reach Java and return HTTP101', ws.status === 101
    && ws.headers.upgrade?.toLowerCase() === 'websocket' && ws.headers['x-synthetic-upstream'] === '48080');
  const hostileWs = await websocket(base, hostileForwarding);
  check('WebSocket hostile forwarding metadata cleared/rewritten without losing upgrade',
    hostileWs.status === 101 && hostileWs.headers.upgrade?.toLowerCase() === 'websocket'
      && hostileWs.headers['x-synthetic-forwarding-safe'] === 'true');
  stage = 'completed';
} catch (error) {
  failure = { stage, assertion: error instanceof Error ? error.message : 'Synthetic proxy check failed' };
} finally {
  await cleanup();
}

console.log(JSON.stringify({
  passed: !failure, image, architecture, assertionCount: checks.length, checks, timing,
  ...(failure ? { failure } : {}), cleanup: 'Owned labelled containers/network and temporary fixtures removed',
  scope: 'Isolated synthetic routing/SSE/HTTP101 only; no image build/pull, real backend, credentials or model call; not full WebSocket messaging or amd64 target acceptance',
}, null, 2));
if (failure) process.exitCode = 1;
