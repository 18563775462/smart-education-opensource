import os
#!/usr/bin/env python3
"""20261121 功能验收：TLS 握手矩阵 + 安全头 + 公网端口敏感面 + WS 升级。

只读探测，不写任何业务数据；结果写 deploy/education/reports/20261121-functional/https-results.json。
"""
import json
import socket
import ssl
import sys
import time
import urllib.error
import urllib.request

REPORT_DIR = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "deploy", "education", "reports")
DOMAIN = "edu.example.com"
DB_HOST = "203.0.113.40"
results = []


def tls_probe(version_name, min_v, max_v):
    """按指定协议范围与 443 握手，返回 (ok, detail)。"""
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    ctx.minimum_version = min_v
    ctx.maximum_version = max_v
    ctx.check_hostname = True
    ctx.verify_mode = ssl.CERT_REQUIRED
    ctx.load_default_certs()
    try:
        with socket.create_connection((DOMAIN, 443), timeout=10) as sock:
            with ctx.wrap_socket(sock, server_hostname=DOMAIN) as tls:
                return True, {"protocol": tls.version(), "cipher": tls.cipher()[0],
                              "certSubject": dict(x[0] for x in tls.getpeercert()["subject"]).get("commonName")}
    except (ssl.SSLError, socket.timeout, OSError) as exc:
        return False, {"error": f"{type(exc).__name__}: {exc}"[:160]}


def record(name, ok, **extra):
    row = {"name": name, "ok": ok, **extra}
    results.append(row)
    print(("PASS " if ok else "FAIL ") + name, json.dumps({k: v for k, v in extra.items()}, ensure_ascii=False)[:200])


# 1. TLS 握手矩阵
for label, args in [
    ("tls13_handshake", (ssl.TLSVersion.SSLv3, ssl.TLSVersion.TLSv1_3)),
    ("tls12_handshake", (ssl.TLSVersion.SSLv3, ssl.TLSVersion.TLSv1_2)),
    ("tls11_rejected", (ssl.TLSVersion.TLSv1_1, ssl.TLSVersion.TLSv1_1)),
    ("tls10_rejected", (ssl.TLSVersion.TLSv1, ssl.TLSVersion.TLSv1)),
]:
    ok, detail = tls_probe(label, *args)
    expect_ok = not label.endswith("rejected")
    record(label, ok == expect_ok, expected="open" if expect_ok else "rejected", detail=detail)

# 2. 安全头
try:
    req = urllib.request.Request(f"https://{DOMAIN}/", headers={"User-Agent": "edu-accept-20261121"})
    with urllib.request.build_opener(urllib.request.ProxyHandler({})).open(req, timeout=20) as resp:
        headers = {k.lower(): v for k, v in resp.headers.items()}
        body_head = resp.read(200).decode(errors="replace")
    security_headers = {h: headers.get(h) for h in [
        "strict-transport-security", "x-content-type-options", "x-frame-options",
        "content-security-policy", "referrer-policy"]}
    present = [h for h, v in security_headers.items() if v]
    # HSTS 与 x-content-type-options 至少要有；frame/csp 记录即可
    record("security_headers", "strict-transport-security" in present
           and "x-content-type-options" in present,
           present=present, all={h: v for h, v in security_headers.items()},
           server=headers.get("server"), status=resp.status)
except (urllib.error.HTTPError, urllib.error.URLError, OSError) as exc:
    record("security_headers", False, error=str(exc)[:160])


def port_probe(host, port):
    """TCP 连接探测；返回 (opened, detail)。connection refused/closed = 未开放公网面。"""
    try:
        with socket.create_connection((host, port), timeout=6):
            return True, "tcp connect succeeded"
    except ConnectionRefusedError:
        return False, "refused"
    except socket.timeout:
        return False, "timeout (filtered)"
    except OSError as exc:
        return False, f"{type(exc).__name__}"[:40]


# 3. 公网端口敏感面：443/80/22 预期开放，业务后端与数据端口预期不可达
for host, port, expect_open in [
    (DOMAIN, 443, True), (DOMAIN, 80, True), (DOMAIN, 22, True),
    (DOMAIN, 48080, False), (DOMAIN, 48090, False), (DOMAIN, 48091, False),
    (DOMAIN, 3306, False), (DOMAIN, 5432, False), (DOMAIN, 6333, False), (DOMAIN, 6334, False),
    (DB_HOST, 3306, False), (DB_HOST, 6333, False), (DB_HOST, 6334, False), (DB_HOST, 5432, False),
]:
    opened, detail = port_probe(host, port)
    record(f"port_{host}_{port}", opened == expect_open,
           expected="open" if expect_open else "closed/filtered", detail=detail)

# 4. WebSocket 真实握手（HTTP/1.1 + 有效 token）：预期 101 Switching Protocols。
#    无效/缺失 token 时 Spring 握手拦截器应拒绝（401/403）；200 空体视为未升级。
import http.client as _hc

def ws_handshake(token):
    conn = _hc.HTTPSConnection(DOMAIN, 443, timeout=15)
    path = "/infra/ws?token=" + (token or "test-invalid")
    conn.request("GET", path, headers={
        "Upgrade": "websocket", "Connection": "Upgrade",
        "Sec-WebSocket-Key": "dGhlIHNhbXBsZSBub25jZQ==", "Sec-WebSocket-Version": "13",
        "Origin": f"https://{DOMAIN}", "User-Agent": "edu-accept-20261121",
        **({"Authorization": "Bearer " + token} if token else {})})
    resp = conn.getresponse()
    status, upgrade = resp.status, resp.getheader("Upgrade")
    resp.read()
    conn.close()
    return status, upgrade

try:
    try:
        ws_token = open("/tmp/edu1121-accept/edu1121teacher.token").read().strip()
    except OSError:
        ws_token = ""
    status, upgrade = ws_handshake(ws_token)
    record("ws_upgrade_handshake", status == 101 and (upgrade or "").lower() == "websocket",
           status=status, upgrade=upgrade,
           note="预期 101；200 空体表示上游 Java 未完成 WS 升级（代理配置已含 Upgrade 转发）")
except OSError as exc:
    record("ws_upgrade_handshake", False, error=str(exc)[:160])

# 5. HTTP->HTTPS 重定向（用 http.client 原始请求，不跟随重定向）
import http.client
try:
    conn = http.client.HTTPConnection(DOMAIN, 80, timeout=15)
    conn.request("GET", "/", headers={"User-Agent": "edu-accept-20261121", "Host": DOMAIN})
    resp = conn.getresponse()
    loc = resp.getheader("Location", "")
    resp.read()
    record("http_to_https_redirect", resp.status in (301, 302, 307, 308) and loc.startswith("https://"),
           status=resp.status, location=loc[:120])
    conn.close()
except OSError as exc:
    record("http_to_https_redirect", False, error=str(exc)[:160])

summary = {"checkedAt": time.strftime("%Y-%m-%dT%H:%M:%S%z"),
           "allOk": all(r["ok"] for r in results), "results": results}
with open(REPORT_DIR + "/https-results.json", "w") as f:
    json.dump(summary, f, ensure_ascii=False, indent=1)
print("saved https-results.json allOk=", summary["allOk"])
