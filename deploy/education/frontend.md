# Element Plus frontend image

This image contains only the host-built `apps/web-ele/dist` and the deployment Nginx configuration. Do not use the repository's older playground/TDesign Dockerfiles. macOS-built static HTML/JS/CSS is portable; the Nginx image must target the Ubuntu host's architecture (`linux/amd64` for this delivery).

## Build inputs

Run the production build from `yudao-ui/yudao-ui-admin-vben-master` with existing locked dependencies:

The backend repository includes the education Agent frontend source files at their vendor workspace paths.
Use the complete private Vben source distribution for the surrounding workspace, then apply the Agent
files from the selected backend revision. Keep the vendor source distribution and its lockfile with
the release inputs so the same overlay can be built again.

The ordinary admin list UI changes are stored in `admin-list-layout.patch` because
most Vben source files are outside this repository's Git tracking.
`bash deploy/education/build-frontend.sh` applies the patch automatically.
For local development or the manual build below, first run
`bash deploy/education/apply-admin-list-layout.sh` from the repository root.
The script also accepts a workspace where the same changes are already present.
The build applies the `whiteboard-ocr`, `whiteboard-ocr-review`, `whiteboard-ocr-source` and `whiteboard-ocr-symbols` patches in order as needed.

```sh
VITE_GLOB_API_URL=/admin-api VITE_AGENT_V2_API_URL=/agent-v2-api VITE_BASE_URL='' \
VITE_APP_API_ENCRYPT_ENABLE=false VITE_APP_API_ENCRYPT_REQUEST_KEY='' VITE_APP_API_ENCRYPT_RESPONSE_KEY='' \
pnpm --filter @vben/web-ele build
```

Then, from the repository root, run:

```sh
node deploy/education/prepare-frontend.mjs
```

The custom Vben `_app-config*.js` generator reads dotenv files directly and does not merge shell environment overrides. The preparation step therefore normalizes only its generated public `VITE_GLOB_API_URL` to `/admin-api`, permits only the API URL and the two existing public DingTalk application IDs, checks all generated text for remaining localhost backend URLs, and rejects `.env` files or symlinks. It does not alter source files or expose config contents. Compute artifact checksums **after** this step. `VITE_AGENT_V2_API_URL` and `VITE_BASE_URL` are compile-time values; the empty base makes existing `/infra/ws` URLs use the current origin. Do not set `VITE_BASE_URL=/` because that produces `//infra/ws`.

The default preparation command checks that the compiled JavaScript contains the current Agent replay,
stop and approval continuation calls. It writes `education-agent-build.json` with the source overlay,
pnpm lockfile and generated asset checksums.

`VITE_*` values and generated runtime config are public browser data: never use them for server credentials or model keys. The build above disables the repository's sample client API-encryption keys and requires the deployment Java profile's `api-encrypt.enable=false`; HTTPS is still required. Existing core authentication storage behavior is unchanged. Do not treat browser-bundled store-encryption values as server secrets or protection against XSS.

The main packaging workflow stages exactly:

```text
deploy/education/staging/
  nginx.conf
  frontend-dist/
    index.html
    _app-config-*.js
    assets/...
```

Only that staging directory is the build context; do not copy `.env`, the repository, dependencies, uploads or backend configuration into it.

```sh
docker buildx build --platform linux/amd64 --load \
  -f deploy/education/frontend.Dockerfile \
  -t education-frontend:release deploy/education/staging
```

The default official base is version-pinned `nginx:1.30.6-alpine`. The release builder should verify the tag's platform manifest, record/pin its digest with `--build-arg NGINX_IMAGE=nginx:1.30.6-alpine@sha256:...`, and record the final image digest. No registry push is required.

## Runtime contract

Run as UID/GID `101:101`, container port `8080`, with a read-only root filesystem, a writable `/tmp` tmpfs and dropped Linux capabilities. The custom entrypoint directly runs Nginx and bypasses configuration-mutating root entrypoint scripts. `/healthz` checks only frontend readiness, not Java, Agent or model health. Termination uses `SIGQUIT`.

| Browser request | Internal target |
| --- | --- |
| `/admin-api/...` | `http://server:48080/admin-api/...` (prefix preserved) |
| `/agent-v2-api/api/v2/education-agent/...` | `http://agent-v2:48090/api/v2/education-agent/...` (only `/agent-v2-api` stripped) |
| `/infra/ws` | `http://server:48080/infra/ws` (WebSocket upgrade) |

`server` and `agent-v2` must be Compose network aliases. Docker DNS is re-resolved so recreated containers do not require a frontend rebuild. API failures and auth statuses are forwarded unchanged; only static navigation uses SPA fallback. API proxying disables buffering, cache, gzip and automatic upstream retries, with HTTP/1.1 and 300-second read/send timeouts (greater than the 60-second heartbeat). Client disconnects propagate upstream.

The transport upload ceiling is 110 MiB to accommodate existing 100 MiB treehole video uploads plus multipart overhead. Agent-specific attachment limits, ownership and permissions remain backend-enforced. Monitoring/docs/database-console paths (`actuator`, Swagger, API docs, Druid) are not exposed by this edge. Access logs omit query strings, headers and bodies, including WebSocket token parameters; runtime error logging is restricted to critical severity. Treat all operational logs as sensitive.

## Trusted TLS edge and forwarding headers

The default container listener is HTTP. It clears incoming `Forwarded`, `X-Forwarded-Prefix`, `X-Forwarded-Ssl`, `X-Forwarded-Server` and alternate URL headers, and rebuilds `X-Forwarded-For`, `Host`, `Port` and `Proto` from the Nginx connection/request. The same complete header set is explicitly repeated for WebSocket proxying because local `proxy_set_header` directives do not inherit the parent's set. Clients cannot make Spring's framework forwarding filter accept their spoofed forwarding headers.

If an external TLS reverse proxy connects here over HTTP, the secure default will intentionally report `http`/`8080` upstream, not blindly trust an incoming `X-Forwarded-Proto: https`. Before Internet deployment, configure the trusted edge to allow only the deployment's canonical Host, overwrite all forwarding headers, and make this container reachable only through that edge. Configure a deployment-specific **fixed canonical public host/protocol/port** in both proxy header groups (for example the actual public host, `https`, and `443`), or explicitly allowlist the edge's source IP/network and accept a strict `http`/`https` scheme mapping only from that peer. Do not simply substitute arbitrary `$http_x_forwarded_proto`, `$http_forwarded`, `$http_x_forwarded_host` or `$http_x_forwarded_port`. Docker bridge peers are not automatically trusted. `server_name _` is a portable default listener, not a public-domain Host allowlist; enforcing the canonical host at the trusted ingress is mandatory. Backend file/public-origin settings must use the same canonical origin.

This container does not provision TLS certificates or assume public Internet authorization. The minimal CSP restricts framing, objects and base URLs without blocking the existing Vue inline bootstrap or workers; it is not a complete XSS mitigation policy. Review public file URLs, external asset domains, trusted edge addressing and backend security independently before Internet exposure.

Sources: [official image tags](https://github.com/docker-library/official-images/blob/master/library/nginx), [official Alpine Dockerfile](https://github.com/nginx/docker-nginx/tree/master/stable/alpine), [Nginx proxy behavior](https://nginx.org/en/docs/http/ngx_http_proxy_module.html), [WebSocket proxying](https://nginx.org/en/docs/http/websocket.html).
