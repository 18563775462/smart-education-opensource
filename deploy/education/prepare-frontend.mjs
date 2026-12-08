#!/usr/bin/env node
// Deployment-only normalization of GENERATED public configuration, not source .env files.
import { createHash } from 'node:crypto';
import { readFile, readdir, stat, writeFile } from 'node:fs/promises';
import { join, relative, resolve } from 'node:path';

const vendor = resolve('yudao-ui/yudao-ui-admin-vben-master');
const releaseBuild = process.argv[2] === undefined;
const dist = releaseBuild ? join(vendor, 'apps/web-ele/dist') : resolve(process.argv[2]);
const manifestName = 'education-agent-build.json';
const agentMarkers = new Set(['chat-stream/stop', '/replay?', '/continuation', 'resumeOnDisconnect']);
const buildFiles = new Map();
const sha256 = (value) => createHash('sha256').update(value).digest('hex');
const entries = await readdir(dist);
if (!(await stat(join(dist, 'index.html'))).isFile()) throw new Error('Element Plus dist/index.html is required');
const configs = entries.filter((name) => /^_app-config[^/]*\.js$/.test(name));
if (configs.length !== 1) throw new Error('Expected exactly one generated public _app-config*.js');
const path = join(dist, configs[0]);
const original = await readFile(path, 'utf8');
const publicFields = new Set([
  'VITE_GLOB_API_URL', 'VITE_GLOB_AUTH_DINGDING_CORP_ID', 'VITE_GLOB_AUTH_DINGDING_CLIENT_ID',
]);
const emittedFields = [...original.matchAll(/"(VITE_GLOB_[A-Z0-9_]+)"\s*:/g)].map((match) => match[1]);
if (emittedFields.some((field) => !publicFields.has(field))) {
  throw new Error('Generated runtime configuration contains an unreviewed public field; do not ship credentials');
}
const field = /("VITE_GLOB_API_URL"\s*:\s*)"(?:\\.|[^"\\])*"/g;
if ([...original.matchAll(field)].length !== 1) throw new Error('Generated public API URL field is missing or ambiguous');
const normalized = original.replace(field, (_match, prefix) => `${prefix}"/admin-api"`);

// Validate ALL generated text before writing anything. Public API/WS URLs must not
// point to the deployment visitor's localhost. Never print source/config contents.
async function validate(directory) {
  for (const entry of await readdir(directory, { withFileTypes: true })) {
    if (entry.name.startsWith('.env')) throw new Error('A .env file must not be staged in frontend dist');
    const file = join(directory, entry.name);
    if (entry.isSymbolicLink()) throw new Error('Frontend dist must not contain symbolic links');
    if (entry.isDirectory()) {
      await validate(file);
    } else if (file !== join(dist, manifestName)) {
      if (/\.(?:js|html|css|json)$/.test(entry.name)) {
        const content = file === path ? normalized : await readFile(file, 'utf8');
        if (/https?:\/\/(?:127\.0\.0\.1|localhost):480(?:80|90)/i.test(content)) {
          throw new Error('Generated frontend still references a local backend; rebuild with deployment compile-time flags');
        }
        if (releaseBuild && entry.name.endsWith('.js')) {
          for (const marker of agentMarkers) {
            if (content.includes(marker)) agentMarkers.delete(marker);
          }
        }
        if (releaseBuild) buildFiles.set(relative(dist, file), sha256(content));
      } else if (releaseBuild) {
        buildFiles.set(relative(dist, file), sha256(await readFile(file)));
      }
    }
  }
}
await validate(dist);
let manifest;
if (releaseBuild) {
  if (agentMarkers.size) throw new Error('Frontend build is missing the current Agent stream or approval contract');
  const agentSources = [
    'api/ai/education-agent/index.ts',
    'store/education-agent.ts',
    'store/education-agent-session-service.ts',
    'views/education/agent/index.vue',
    'views/education/agent/stream-state.ts',
    'views/education/scan-assistant/index.vue',
  ];
  const sourceFiles = await Promise.all(agentSources.map(async (name) => [
    name, sha256(await readFile(join(vendor, 'apps/web-ele/src', name))),
  ]));
  manifest = {
    schemaVersion: 1,
    agentSourceFiles: Object.fromEntries(sourceFiles),
    pnpmLockSha256: sha256(await readFile(join(vendor, 'pnpm-lock.yaml'))),
    frontendAssetsSha256: sha256(JSON.stringify([...buildFiles].sort())),
  };
}
await writeFile(path, normalized, 'utf8');
if (manifest) {
  await writeFile(join(dist, manifestName), JSON.stringify(manifest, null, 2) + '\n', 'utf8');
}
console.log(JSON.stringify({ publicRuntimeConfigCount: 1, reviewedPublicFieldCount: emittedFields.length, apiBase: '/admin-api', localhostBackendReferences: 0 }));
