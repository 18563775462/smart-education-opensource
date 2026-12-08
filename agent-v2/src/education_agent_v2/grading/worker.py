"""Run separately: python -m education_agent_v2.grading.worker (one process initially)."""

import asyncio
from contextlib import suppress
import json
import logging

import httpx
from langchain_core.messages import HumanMessage, SystemMessage
from pydantic import SecretStr

from education_agent_v2.config import get_settings
from education_agent_v2.grading.agents import GradingTeam
from education_agent_v2.grading.tencent import ProviderError, TencentGradingProvider
from education_agent_v2.models.context_budget import enforce_context_budget
from education_agent_v2.models.yudao_proxy import YudaoProxyChatModel
from education_agent_v2.ocr import OCRAttachment, PaddleOCRService
from education_agent_v2.security.secrets import read_private_secret

log = logging.getLogger(__name__)


class WorkerGateway:
    def __init__(self, settings):
        key = settings.grading_worker_key.get_secret_value()
        if len(key) < 32:
            raise RuntimeError("必须配置不少于32字符的后台服务密钥")
        self.client = httpx.AsyncClient(
            base_url=settings.yudao_base_url.rstrip("/") + "/ai/education-grading-worker",
            timeout=90,
            trust_env=False,
            follow_redirects=False,
            headers={"X-Grading-Worker-Key": key},
        )

    async def call(self, method, path, token=None, **kwargs):
        response = await self.client.request(
            method, path, headers={"X-Grading-Lease": token} if token else {}, **kwargs
        )
        if response.status_code != 200:
            raise ProviderError(
                "BUSINESS_GATEWAY_REJECTED", response.status_code in {429, 502, 503}
            )
        body = response.json()
        if body.get("code") != 0:
            raise ProviderError("BUSINESS_GATEWAY_REJECTED", body.get("code") in {429, 502, 503})
        return body.get("data")

    async def file(self, job_id, token, meta):
        async with self.client.stream(
            "GET",
            f"/{job_id}/file",
            params={"fileId": meta["id"]},
            headers={"X-Grading-Lease": token},
        ) as response:
            mime = response.headers.get("content-type", "").split(";")[0]
            if response.status_code != 200 or mime != meta["mimeType"]:
                raise ProviderError("FILE_AUTHORIZATION_FAILED")
            content = bytearray()
            async for chunk in response.aiter_bytes(65536):
                content.extend(chunk)
                if len(content) > 10 * 1024 * 1024:
                    raise ProviderError("FILE_TOO_LARGE")
            if len(content) != meta["size"]:
                raise ProviderError("FILE_INCOMPLETE")
            return bytes(content)


class GradingWorker:
    def __init__(self, settings, gateway, ocr=None, tencent=None):
        self.settings, self.gateway = settings, gateway
        self.ocr = ocr or PaddleOCRService(settings)
        self.tencent = tencent or TencentGradingProvider(settings)
        self.team = GradingTeam(settings.grading_parallel_questions)

    async def process(self, claim):
        job, token = claim["job"], claim["token"]
        path = f"/{job['id']}"
        stage_name = "OCR"
        state = json.loads(claim.get("providerState") or "{}")

        async def stage(name, provider_state=None):
            nonlocal stage_name
            stage_name = name
            await self.gateway.call(
                "POST",
                path + "/heartbeat",
                token,
                json={
                    "stage": name,
                    "providerState": json.dumps(provider_state)
                    if provider_state is not None
                    else None,
                },
            )

        async def heartbeat():
            while True:
                await asyncio.sleep(25)
                await stage(stage_name)

        async def invoke(system, payload):
            messages = [
                SystemMessage(content=system),
                HumanMessage(content=json.dumps(payload, ensure_ascii=False)),
            ]
            enforce_context_budget(self.settings, messages)
            response = await self.gateway.call(
                "POST",
                path + "/model",
                token,
                json={
                    "modelId": self.settings.yudao_model_id,
                    "messages": YudaoProxyChatModel._serialize_messages(messages),
                },
            )
            return response.get("content") or ""

        # A failed/revoked lease must cancel in-flight OCR/model work promptly.
        async def execute():
            await stage("OCR")
            if job["provider"] == "PADDLE" and not self.ocr.configured:
                raise ProviderError("PADDLE_NOT_CONFIGURED")
            files = [
                (meta, await self.gateway.file(job["id"], token, meta))
                for meta in job["input"]["files"]
            ]
            if job["provider"] == "TENCENT":
                evidence = await self.tencent.recognize(
                    files, state, lambda value: stage("WAITING_PROVIDER", value)
                )
            else:
                attachments = [
                    OCRAttachment(
                        id=meta["id"],
                        name=meta["name"],
                        mime_type=meta["mimeType"],
                        kind="file",
                        url="",
                        content=content,
                    )
                    for meta, content in files
                ]
                results = await self.ocr.recognize(attachments)
                evidence = [{"fileId": item.attachment_id, "text": item.text} for item in results]
            # Never silently truncate evidence and claim the whole scan was graded.
            if len(json.dumps(evidence, ensure_ascii=False).encode()) > 180000:
                raise ProviderError("EVIDENCE_TOO_LARGE_SPLIT_REQUIRED")
            if job["input"].get("inputText"):
                evidence.append({"teacherInput": job["input"]["inputText"]})
            result = await self.team.run(invoke, job["input"], evidence, stage)
            result["provider"] = job["provider"]
            await self.gateway.call("POST", path + "/complete", token, json=result)

        running = asyncio.create_task(execute())
        beating = asyncio.create_task(heartbeat())
        try:
            async with asyncio.timeout(self.settings.grading_job_timeout_seconds):
                done, _ = await asyncio.wait(
                    {running, beating}, return_when=asyncio.FIRST_COMPLETED
                )
                for task in done:
                    task.result()
        except Exception as exc:
            # No raw provider exception, answer, credential or student text in logs.
            code = (
                "JOB_TIMEOUT"
                if isinstance(exc, TimeoutError)
                else getattr(exc, "code", "PROCESSING_FAILED")
            )
            log.warning("grading job=%s error=%s", job["id"], code)
            with suppress(Exception):
                await self.gateway.call(
                    "POST",
                    path + "/fail",
                    token,
                    json={"code": code, "retryable": bool(getattr(exc, "retryable", False))},
                )
        finally:
            for task in (running, beating):
                task.cancel()
            await asyncio.gather(running, beating, return_exceptions=True)

    async def run(self):
        while True:
            try:
                claim = await self.gateway.call("POST", "/claim")
                if claim:
                    await self.process(claim)
                    continue
            except Exception as exc:
                log.warning("grading poll error=%s", type(exc).__name__)
            await asyncio.sleep(self.settings.grading_poll_seconds)


async def main():
    settings = load_worker_secrets(get_settings())
    gateway = WorkerGateway(settings)
    worker = GradingWorker(settings, gateway)
    try:
        await worker.run()
    finally:
        await gateway.client.aclose()
        await worker.tencent.close()


def load_worker_secrets(settings):
    updates = {}
    for name in (
        "grading_worker_key",
        "tencent_secret_id",
        "tencent_secret_key",
        "paddleocr_access_token",
    ):
        filename = getattr(settings, name + "_file")
        if not filename:
            continue
        updates[name] = SecretStr(read_private_secret(filename))
    return settings.model_copy(update=updates)


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO)
    asyncio.run(main())
