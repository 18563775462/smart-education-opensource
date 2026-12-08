"""Tencent OCR API 2018-11-19. Persist JobId before polling; no silent provider switch."""

import asyncio
import base64
from datetime import datetime, timezone
import hashlib
import hmac
import json
import time

import httpx


class ProviderError(RuntimeError):
    def __init__(self, code, retryable=False, provider_code=None):
        super().__init__(code)
        self.code = code
        self.retryable = retryable
        self.provider_code = provider_code


def tc3_headers(secret_id, secret_key, action, body, region, timestamp):
    date = datetime.fromtimestamp(timestamp, timezone.utc).strftime("%Y-%m-%d")
    scope = f"{date}/ocr/tc3_request"
    canonical = (
        "POST\n/\n\ncontent-type:application/json; charset=utf-8\n"
        "host:ocr.tencentcloudapi.com\n\ncontent-type;host\n" + hashlib.sha256(body).hexdigest()
    )
    signing = (
        f"TC3-HMAC-SHA256\n{timestamp}\n{scope}\n{hashlib.sha256(canonical.encode()).hexdigest()}"
    )

    def digest(key, value):
        return hmac.new(key, value.encode(), hashlib.sha256).digest()

    key = digest(digest(digest(("TC3" + secret_key).encode(), date), "ocr"), "tc3_request")
    signature = hmac.new(key, signing.encode(), hashlib.sha256).hexdigest()
    return {
        "Authorization": f"TC3-HMAC-SHA256 Credential={secret_id}/{scope}, SignedHeaders=content-type;host, Signature={signature}",
        "Content-Type": "application/json; charset=utf-8",
        "Host": "ocr.tencentcloudapi.com",
        "X-TC-Action": action,
        "X-TC-Timestamp": str(timestamp),
        "X-TC-Version": "2018-11-19",
        "X-TC-Region": region,
    }


class TencentGradingProvider:
    def __init__(self, settings, client=None):
        self.settings = settings
        self.client = client or httpx.AsyncClient(
            timeout=60, trust_env=False, follow_redirects=False
        )
        self._next_request = 0.0
        self._lock = asyncio.Lock()

    async def close(self):
        await self.client.aclose()

    async def call(self, action, payload):
        sid = self.settings.tencent_secret_id.get_secret_value()
        secret = self.settings.tencent_secret_key.get_secret_value()
        if not sid or not secret:
            raise ProviderError("TENCENT_NOT_CONFIGURED")
        async with self._lock:
            await asyncio.sleep(max(0, self._next_request - time.monotonic()))
            self._next_request = time.monotonic() + 60 / self.settings.tencent_requests_per_minute
        body = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode()
        headers = tc3_headers(
            sid, secret, action, body, self.settings.tencent_region, int(time.time())
        )
        try:
            response = await self.client.post(
                "https://ocr.tencentcloudapi.com/", content=body, headers=headers
            )
            if response.status_code != 200:
                raise ProviderError(
                    "TENCENT_HTTP_ERROR", response.status_code in {429, 500, 502, 503}
                )
            if len(response.content) > 16_000_000:
                raise ProviderError("TENCENT_RESULT_TOO_LARGE")
            result = response.json()["Response"]
            if result.get("Error"):
                code = result["Error"].get("Code", "")
                mapped = (
                    "TENCENT_SERVICE_NOT_OPEN"
                    if code == "FailedOperation.UnOpenError"
                    else "TENCENT_AUTH_FAILED"
                    if code.startswith("AuthFailure")
                    else "TENCENT_API_ERROR"
                )
                raise ProviderError(
                    mapped, code.startswith(("RequestLimitExceeded", "InternalError")), code
                )
            return result
        except (httpx.TimeoutException, httpx.TransportError) as exc:
            # A submit timeout may have created a billable job: never auto-resubmit it.
            raise ProviderError(
                "TENCENT_SUBMIT_OUTCOME_UNKNOWN"
                if action.startswith("Submit")
                else "TENCENT_NETWORK_ERROR",
                not action.startswith("Submit"),
            ) from exc

    async def recognize(self, files, state, persist):
        jobs = dict(state or {})
        results = []
        for meta, content in files:
            file_id = str(meta["id"])
            base64_content = base64.b64encode(content).decode("ascii")
            if len(base64_content) > 10 * 1024 * 1024:
                raise ProviderError("TENCENT_FILE_TOO_LARGE")
            if file_id not in jobs:
                # Persist intent first. A crash between submit and storing its response
                # must be reviewed instead of charging for an unbounded duplicate submit.
                jobs[file_id] = {"state": "SUBMITTING"}
                await persist(jobs)
                try:
                    result = await self.call(
                        "SubmitQuestionMarkAgentJob",
                        {
                            "ImageBase64": base64_content,
                            "QuestionConfigMap": json.dumps({"OutputSubQuestionsAndCoords": True}),
                        },
                    )
                except ProviderError as exc:
                    # An explicit API Error is a definitive rejection. Keep the
                    # unknown-submit guard for transport errors/crashes only.
                    if exc.provider_code:
                        jobs.pop(file_id)
                        await persist(jobs)
                    raise
                job_id = result.get("JobId")
                if not job_id:
                    raise ProviderError("TENCENT_JOB_ID_MISSING")
                jobs[file_id] = {"state": "SUBMITTED", "jobId": job_id}
                await persist(jobs)
            if jobs[file_id].get("state") == "SUBMITTING":
                raise ProviderError("TENCENT_SUBMIT_OUTCOME_UNKNOWN")
            result = None
            for _ in range(100):
                result = await self.call(
                    "DescribeQuestionMarkAgentJob", {"JobId": jobs[file_id]["jobId"]}
                )
                if result.get("JobStatus") == "DONE":
                    break
                if result.get("JobStatus") == "FAIL":
                    raise ProviderError("TENCENT_JOB_FAILED")
                if result.get("JobStatus") not in {"WAIT", "RUN"}:
                    raise ProviderError("TENCENT_JOB_STATUS_INVALID")
                await asyncio.sleep(6)
            else:
                raise ProviderError("TENCENT_POLL_TIMEOUT", True)
            # Keep source coordinates and hand-written text as evidence. Provider
            # answers/correctness are not the school's scoring authority.
            results.append(normalize_evidence(meta["id"], result))
        return results


def normalize_evidence(file_id, result):
    """Strip vendor solutions/images; coordinates must refer to the original image."""
    snippets = []
    warnings = []

    def region(polygon, page, safe):
        if not safe:
            return []
        if isinstance(polygon, dict):
            points = [v for v in polygon.values() if isinstance(v, dict) and "X" in v and "Y" in v]
        elif (
            isinstance(polygon, list)
            and len(polygon) == 8
            and all(type(v) in {int, float} for v in polygon)
        ):
            points = [{"X": polygon[i], "Y": polygon[i + 1]} for i in range(0, 8, 2)]
        elif isinstance(polygon, list):
            points = polygon
        else:
            return []
        if len(points) != 4 or not all(
            isinstance(p, dict)
            and type(p.get("X")) in {int, float}
            and type(p.get("Y")) in {int, float}
            for p in points
        ):
            return []
        x, y = min(p["X"] for p in points), min(p["Y"] for p in points)
        return [
            {
                "fileId": file_id,
                "page": page,
                "x": x,
                "y": y,
                "width": max(p["X"] for p in points) - x,
                "height": max(p["Y"] for p in points) - y,
                "unit": "PIXEL",
            }
        ]

    def add(stem, answer, regions):
        snippets.append(
            {
                "evidenceId": f"{file_id}:{len(snippets)}",
                "questionText": stem,
                "studentAnswer": answer,
                "regions": regions[:30],
            }
        )

    def walk_modern(items, page, safe):
        for item in items or []:
            stem = "\n".join(str(e.get("Text") or "") for e in item.get("Question") or [])
            answers = item.get("Answer") or []
            text = "\n".join(str(e.get("Text") or "") for e in answers)
            regions = []
            for element in answers:
                regions += region(element.get("Coord"), element.get("PageIndex") or page, safe)
            if stem or text:
                add(stem, text, regions)
            for key in ("Question", "Answer", "Option"):
                for element in item.get(key) or []:
                    walk_modern(element.get("ResultList"), element.get("PageIndex") or page, safe)

    pages = result.get("QuestionInfo") or []
    for index, page in enumerate(pages, 1):
        safe = (
            page.get("Width") == page.get("OrgWidth")
            and page.get("Height") == page.get("OrgHeight")
            and bool(page.get("Width"))
            and abs(page.get("Angle") or 0) < 0.001
            and not page.get("ReturnImageUrl")
        )
        if not safe:
            warnings.append("COORDINATE_TRANSFORM_UNVERIFIED")
        walk_modern(page.get("ResultList"), index, safe)

    def walk_legacy(items):
        for item in items or []:
            text = "\n".join(
                str(a.get("HandwriteInfo") or "") for a in item.get("AnswerInfos") or []
            )
            if item.get("MarkItemTitle") or text:
                # Legacy response lacks a reliable multi-page coordinate frame.
                add(item.get("MarkItemTitle") or "", text, [])
            walk_legacy(item.get("MarkInfos"))

    if not pages:
        walk_legacy(result.get("MarkInfos"))
    return {"fileId": file_id, "snippets": snippets, "warnings": sorted(set(warnings))}
