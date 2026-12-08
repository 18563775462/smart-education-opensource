"""2026-11-21 生产功能验收：blockPuzzle 验证码程序化求解 + 登录客户端。

机制（已逆向确认，不改服务端配置）：
- GET  POST {BASE}/system/captcha/get {"captchaType":"blockPuzzle"}
  -> repData{originalImageBase64(310x155), jigsawImageBase64(47x155), token, secretKey}
- 服务端在 (x, 0) 处按模板抠图：缺口区被高斯模糊 + 纯白描边；x ∈ [200, 262]，y 恒 5
- check: pointJson = AES-ECB-PKCS5(JSON{"x":X,"y":5}, secretKey)，容差 ±5，token 一次失效
- captchaVerification = AES-ECB-PKCS5(token + "---" + pointJson 原文, secretKey)
- login: POST {BASE}/system/auth/login {username,password,captchaVerification} + tenant-id 头
"""
import base64
import io
import json
import os
import struct
import urllib.error
import urllib.request
import uuid


from Crypto.Cipher import AES
from Crypto.Util.Padding import pad, unpad
from PIL import Image

BASE = os.environ.get("EDU_ACCEPT_BASE", "https://edu.example.com/admin-api").rstrip("/")
HTTP = urllib.request.build_opener(urllib.request.ProxyHandler({}))
UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36"

_TEMPLATE_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                             "..", "yudao-module-system", "target", "classes", "images", "jigsaw", "slidingBlock")
_TEMPLATES = None  # [(outline_points, opaque_points)]，outline 为模板描边坐标集合


def load_templates():
    """加载 4 张 47x155 模板，提取描边点（不透明像素与其相邻透明像素的边界）。"""
    global _TEMPLATES
    if _TEMPLATES is not None:
        return _TEMPLATES
    import glob
    outlines = []
    for path in sorted(glob.glob(os.path.join(_TEMPLATE_DIR, "*.png"))):
        img = Image.open(path).convert("RGBA")
        w, h = img.size
        alpha = [img.getpixel((x, y))[3] > 0 for y in range(h) for x in range(w)]
        outline = []
        for y in range(h):
            for x in range(w):
                cur = alpha[y * w + x]
                right = alpha[y * w + (x + 1)] if x + 1 < w else False
                down = alpha[(y + 1) * w + x] if y + 1 < h else False
                if (cur and not right) or (not cur and right) or (cur and not down) or (not cur and down):
                    outline.append((x, y))
        outlines.append(outline)
    _TEMPLATES = outlines
    return _TEMPLATES


def solve_gap_x(background_b64, jigsaw_b64):
    """定位缺口 X。

    服务端（定制 fork）在 (X,0) 抠图：内部像素高斯模糊，边缘带（模板 alpha 0< a<=200）
    按比例混白。因此正确 X 处"边缘带亮度 − 内部亮度"显著为正（+40 以上），
    错误位置该值接近 0 或为负。以该差值最大者为缺口，返回 (X, score)。
    """
    bg = Image.open(io.BytesIO(base64.b64decode(background_b64))).convert("RGB")
    piece = Image.open(io.BytesIO(base64.b64decode(jigsaw_b64))).convert("RGBA")
    bw, bh = bg.size
    pw, ph = piece.size
    px = bg.load()
    pp = piece.load()
    edge_pts = [(i, j) for j in range(ph) for i in range(pw) if 0 < pp[i, j][3] <= 200]
    inner_pts = [(i, j) for j in range(ph) for i in range(pw) if pp[i, j][3] > 200]

    def lum(p):
        return p[0] + p[1] + p[2]

    best = (None, -1e9)
    for X in range(0, bw - pw + 1):
        edge = sum(lum(px[X + i, j]) for (i, j) in edge_pts) / len(edge_pts)
        inner = sum(lum(px[X + i, j]) for (i, j) in inner_pts) / len(inner_pts)
        lift = edge - inner
        if lift > best[1]:
            best = (X, lift)
    return best[0], round(best[1], 1)


def api_call(path, payload=None, headers=None, timeout=30):
    body = json.dumps(payload).encode() if payload is not None else None
    req = urllib.request.Request(BASE + path, data=body, headers={
        "Content-Type": "application/json", "user-agent": UA,
        "tenant-id": "1", **(headers or {})})
    try:
        with HTTP.open(req, timeout=timeout) as resp:
            return resp.status, json.loads(resp.read().decode())
    except urllib.error.HTTPError as e:
        raw = e.read().decode(errors="replace")
        try:
            return e.code, json.loads(raw)
        except json.JSONDecodeError:
            return e.code, {"raw": raw[:300]}


def _aes_encrypt(text, key16):
    cipher = AES.new(key16.encode(), AES.MODE_ECB)
    return base64.b64encode(cipher.encrypt(pad(text.encode(), 16))).decode()


def _aes_decrypt(b64, key16):
    cipher = AES.new(key16.encode(), AES.MODE_ECB)
    return unpad(cipher.decrypt(base64.b64decode(b64)), 16).decode()


def solve_captcha(max_attempts=8):
    """get -> 求解 X -> check 成功 -> 返回 captchaVerification。不带 clientUid：服务端对无标识请求不限频。"""
    last_err = None
    for attempt in range(max_attempts):
        status, resp = api_call("/system/captcha/get", {"captchaType": "blockPuzzle"})
        if resp.get("repCode") != "0000" or not resp.get("repData"):
            last_err = f"get failed: {status} repCode={resp.get('repCode')} {str(resp.get('repMsg'))[:80]}"
            continue
        rep = resp["repData"]
        token = rep["token"]
        secret = rep.get("secretKey")
        point_json = json.dumps({"x": None, "y": 5}, separators=(",", ":"))
        if secret:
            x, score = solve_gap_x(rep["originalImageBase64"], rep["jigsawImageBase64"])
            if x is None:
                last_err = "solver returned none"
                continue
            point_json = json.dumps({"x": x, "y": 5}, separators=(",", ":"))
            point_enc = _aes_encrypt(point_json, secret)
        else:
            raise RuntimeError("secretKey 缺失：captchaAesStatus 异常，需人工处理")
        status2, resp2 = api_call("/system/captcha/check", {
            "captchaType": "blockPuzzle", "token": token, "pointJson": point_enc})
        rep2 = resp2.get("repData") or {}
        ok = status2 == 200 and resp2.get("repCode") == "0000"
        if ok:
            return {
                "captchaVerification": _aes_encrypt(token + "---" + point_json, secret),
                "gapX": x, "edgeLift": score, "attempts": attempt + 1,
            }
        last_err = f"check failed: {status2} {str(resp2)[:200]}"
    raise RuntimeError(f"验证码求解失败（{max_attempts} 次）: {last_err}")


def login(username, password, tenant=1):
    """真实验证码 + 密码登录，返回 {ok, accessToken, userId, detail}。"""
    sol = solve_captcha()
    status, resp = api_call("/system/auth/login", {
        "username": username, "password": password,
        "captchaVerification": sol["captchaVerification"]})
    code = resp.get("code")
    ok = status == 200 and code == 0
    data = resp.get("data") or {}
    return {"ok": ok, "httpStatus": status, "code": code,
            "accessToken": data.get("accessToken"), "userId": data.get("userId"),
            "refreshToken": data.get("refreshToken"), "msg": resp.get("msg"),
            "solver": {k: sol[k] for k in ("gapX", "edgeLift", "attempts")}}
