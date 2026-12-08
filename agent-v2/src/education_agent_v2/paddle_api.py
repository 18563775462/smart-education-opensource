"""PaddleOCR 托管任务 HTTP 接口；不导入本地推理引擎。

协议对应官方 paddleocr/_api_client：multipart 提交、状态轮询、JSONL 下载。
提交不自动重试，避免回执不明确时重复创建计费任务。
"""

import asyncio
import json
from pathlib import Path
from urllib.parse import quote, urlsplit

import httpx

PADDLE_API_BASE_URL = "https://paddleocr.aistudio-app.com"


class PaddleAPIClient:
    def __init__(
        self,
        *,
        token: str,
        request_timeout: float,
        poll_timeout: float,
        base_url: str = PADDLE_API_BASE_URL,
        poll_interval: float = 3,
    ) -> None:
        self._jobs_url = base_url.rstrip("/") + "/api/v2/ocr/jobs"
        # Authorization is attached only to API requests, never result downloads.
        self._headers = {"Authorization": f"Bearer {token}"}
        self._http = httpx.AsyncClient(
            timeout=request_timeout, follow_redirects=False, trust_env=False
        )
        self._poll_timeout = poll_timeout
        self._poll_interval = poll_interval

    async def close(self) -> None:
        await self._http.aclose()

    @staticmethod
    def _data(response: httpx.Response) -> dict:
        response.raise_for_status()
        payload = response.json()
        if (
            not isinstance(payload, dict)
            or payload.get("code", 0) not in (0, None)
            or not isinstance(payload.get("data"), dict)
        ):
            raise ValueError("OCR 服务响应格式错误")
        return payload["data"]

    async def submit(
        self,
        *,
        model: str,
        file_path: str | None = None,
        file_url: str | None = None,
        upload: tuple[str, bytes, str] | None = None,
        options: dict | None = None,
        batch_id: str | None = None,
    ) -> str:
        if sum(bool(source) for source in (file_path, file_url, upload)) != 1:
            raise ValueError("OCR 必须且只能提供一个文件来源")
        payload = {"model": model, "optionalPayload": options or {}}
        if batch_id is not None:
            payload["batchId"] = batch_id
        form = {**payload, "optionalPayload": json.dumps(payload["optionalPayload"])}
        if file_path:
            path = Path(file_path)
            with path.open("rb") as content:
                response = await self._http.post(
                    self._jobs_url,
                    headers=self._headers,
                    data=form,
                    files={"file": (path.name, content, "application/octet-stream")},
                )
        elif upload is not None:
            response = await self._http.post(
                self._jobs_url, headers=self._headers, data=form, files={"file": upload},
            )
        else:
            response = await self._http.post(
                self._jobs_url, headers=self._headers, json={**payload, "fileUrl": file_url},
            )
        return self._job_id(self._data(response))

    @staticmethod
    def _job_id(item: dict) -> str:
        job_id = item.get("jobId") if isinstance(item, dict) else None
        if not isinstance(job_id, str) or not job_id.strip() or len(job_id) > 200:
            raise ValueError("OCR 服务未返回有效任务编号")
        return job_id

    async def find_batch_job(self, batch_id: str) -> str:
        """Each submitted attachment owns one batch. An empty batch is inconclusive."""
        async with asyncio.timeout(min(8, self._poll_timeout)):
            while True:
                response = await self._http.get(
                    f"{self._jobs_url}/batch/{quote(batch_id, safe='')}", headers=self._headers,
                )
                if response.status_code != 404:
                    jobs = self._data(response).get("extractResult")
                    if not isinstance(jobs, list) or len(jobs) > 1:
                        raise ValueError("OCR 批次未返回唯一任务")
                    if jobs:
                        return self._job_id(jobs[0])
                await asyncio.sleep(min(1, self._poll_interval))

    async def wait_for_result(self, job_id: str) -> list:
        async with asyncio.timeout(self._poll_timeout):
            while True:
                status = self._data(
                    await self._http.get(
                        f"{self._jobs_url}/{quote(job_id, safe='')}",
                        headers=self._headers,
                    )
                )
                state = status.get("state")
                if state == "done":
                    result = status.get("resultUrl")
                    url = result.get("jsonUrl") if isinstance(result, dict) else None
                    if not isinstance(url, str):
                        raise ValueError("OCR 服务未返回识别结果")
                    parsed = urlsplit(url)
                    if (
                        parsed.scheme != "https"
                        or not parsed.hostname
                        or parsed.username
                        or parsed.password
                    ):
                        raise ValueError("OCR 识别结果地址无效")
                    # Bound provider downloads and omit provider/user authorization.
                    async with self._http.stream("GET", url) as download:
                        download.raise_for_status()
                        content = bytearray()
                        async for chunk in download.aiter_bytes():
                            content.extend(chunk)
                            if len(content) > 20 * 1024 * 1024:
                                raise ValueError("OCR 识别结果过大")
                    return [
                        json.loads(line)
                        for line in content.decode("utf-8").split("\n")
                        if line.strip()
                    ]
                if state == "failed":
                    raise ValueError("OCR 服务识别失败")
                if state not in {"pending", "running"}:
                    raise ValueError("OCR 任务状态无效")
                await asyncio.sleep(self._poll_interval)

    async def ocr(
        self,
        *,
        model: str,
        file_path: str | None = None,
        file_url: str | None = None,
        options: dict | None = None,
    ) -> list:
        async with asyncio.timeout(self._poll_timeout):
            job_id = await self.submit(
                model=model, file_path=file_path, file_url=file_url, options=options,
            )
            return await self.wait_for_result(job_id)

    async def parse_document(self, **kwargs) -> list:
        return await self.ocr(**kwargs)
