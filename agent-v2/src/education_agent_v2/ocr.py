"""百度飞桨官方 OCR API 适配层。

该模块只负责把用户附件转换为可信度可追踪的文字证据，判卷仍由已配置的教育大模型完成。
SDK 运行在 Agent V2 服务端，Token 不会进入 LangGraph 状态、提示词或 SSE 事件。
"""

from __future__ import annotations

import asyncio
import json
from collections.abc import Awaitable, Callable, Sequence
from dataclasses import asdict, dataclass, field, is_dataclass
from hashlib import sha256
from tempfile import NamedTemporaryFile
from typing import Any
from uuid import uuid4

import httpx
from pydantic import SecretStr

from education_agent_v2.config import Settings
from education_agent_v2.paddle_api import PADDLE_API_BASE_URL, PaddleAPIClient
from education_agent_v2.security.secrets import read_private_secret
from education_agent_v2.turn_work import TurnWork

MAX_OCR_TEXT_CHARS = 60_000
_UPLOAD_SUFFIXES = {
    "application/pdf": ".pdf",
    "image/png": ".png",
    "image/jpeg": ".jpg",
    "image/webp": ".webp",
}


class PaddleOCRError(RuntimeError):
    """官方 OCR API 未配置或任务失败。"""


@dataclass(frozen=True)
class OCRAttachment:
    id: int
    name: str
    mime_type: str
    kind: str
    url: str
    content: bytes | None = field(default=None, repr=False)


@dataclass(frozen=True)
class OCRResult:
    attachment_id: int
    attachment_name: str
    text: str
    model: str
    pages: tuple[dict[str, Any], ...] = ()


@dataclass(frozen=True)
class OCRModelSpec:
    """一路飞桨产线的识别配置；版面解析与通用 OCR 的接口和选项不同。"""

    model: str
    document_layout: bool = False


class PaddleOCRService:
    def __init__(self, settings: Settings) -> None:
        self._settings = settings
        self._token_resolved = False

    def _resolve_token(self) -> None:
        """惰性加载密钥文件：OCR 是可选能力，凭据缺失不能让整个应用启动失败。"""
        if self._token_resolved:
            return
        file = self._settings.paddleocr_access_token_file
        if file:
            try:
                value = read_private_secret(file)
            except (OSError, ValueError, UnicodeError) as exc:
                # 与 config.namespace_secret 的风格保持一致：转为业务异常并降级，
                # 而不是在构造期冒泡 OSError 拖垮服务启动。
                raise PaddleOCRError(
                    "百度飞桨 OCR 密钥文件不可用，判卷识别暂时不可用；对话能力不受影响。"
                ) from exc
            self._settings = self._settings.model_copy(
                update={"paddleocr_access_token": SecretStr(value)}
            )
        self._token_resolved = True

    @property
    def configured(self) -> bool:
        return self._settings.paddleocr_enabled and bool(
            self._settings.paddleocr_access_token.get_secret_value()
            or self._settings.paddleocr_access_token_file
        )

    async def recognize(
        self,
        attachments: list[OCRAttachment],
        *,
        document_layout: bool = False,
        prompt_label: str = "formula",
        preserve_pages: bool = False,
        poll_interval: float = 3,
        turn_work: TurnWork | None = None,
        load_content: Callable[[int], Awaitable[bytes]] | None = None,
    ) -> list[OCRResult]:
        candidates = [item for item in attachments if self._is_supported(item)]
        unsupported = [item.name for item in attachments if not self._is_supported(item)]
        if unsupported:
            raise PaddleOCRError(
                "判卷附件只支持图片或 PDF，无法识别：" + "、".join(unsupported[:3])
            )
        if not candidates:
            return []
        self._resolve_token()
        if not self.configured:
            raise PaddleOCRError(
                "百度飞桨 OCR 未配置，请设置 AGENT_V2_PADDLEOCR_ACCESS_TOKEN；"
                "未配置时不会把原始图片直接交给判卷模型。"
            )

        client = PaddleAPIClient(**self._client_kwargs(poll_interval))
        model = (
            self._settings.paddleocr_document_model
            if document_layout
            else self._settings.paddleocr_model
        )
        operation = client.parse_document if document_layout else client.ocr
        options = self._options(document_layout, preserve_pages, prompt_label)
        extra = {"options": options} if options else {}
        try:
            results: list[OCRResult] = []
            for attachment in candidates:
                if turn_work is not None:
                    text = await self._recognize_recorded(
                        client, attachment, model, options, turn_work, load_content,
                    )
                    results.append(OCRResult(attachment.id, attachment.name, text, model))
                    continue
                try:
                    if attachment.content is not None:
                        # SDK 的 file_path 上传接口；不向供应商暴露内网 URL 或用户 token。
                        suffix = _UPLOAD_SUFFIXES.get(attachment.mime_type, ".bin")
                        with NamedTemporaryFile(
                            prefix="education-scan-", suffix=suffix
                        ) as temporary:
                            temporary.write(attachment.content)
                            temporary.flush()
                            response = await operation(
                                file_path=temporary.name, model=model, **extra
                            )
                    else:
                        response = await operation(
                            file_url=attachment.url,
                            model=model,
                            **extra,
                        )
                    pages = self._extract_pages(response) if preserve_pages else ()
                    text = (
                        "\n\n".join(page["markdown"] for page in pages)
                        if pages else self._extract_text(response, preserve_format=preserve_pages)
                    )
                    if not text.strip():
                        raise PaddleOCRError(f"飞桨 OCR 未返回文字：{attachment.name}")
                    results.append(
                        OCRResult(
                            attachment_id=attachment.id,
                            attachment_name=attachment.name,
                            text=text,
                            model=model,
                            pages=pages,
                        )
                    )
                except PaddleOCRError:
                    raise
                except Exception as exc:
                    raise PaddleOCRError(f"飞桨 OCR 处理失败：{attachment.name}") from exc
            return results
        finally:
            close = getattr(client, "close", None) or getattr(client, "aclose", None)
            if close is not None:
                await close()

    def _client_kwargs(self, poll_interval: float) -> dict[str, Any]:
        kwargs: dict[str, Any] = {
            "token": self._settings.paddleocr_access_token.get_secret_value(),
            "request_timeout": self._settings.paddleocr_request_timeout_seconds,
            "poll_timeout": self._settings.paddleocr_poll_timeout_seconds,
            "poll_interval": poll_interval,
        }
        if self._settings.paddleocr_base_url:
            kwargs["base_url"] = self._settings.paddleocr_base_url
        return kwargs

    @staticmethod
    def _options(
        document_layout: bool,
        preserve_pages: bool,
        prompt_label: str,
    ) -> dict[str, Any] | None:
        if document_layout:
            if not preserve_pages:
                return {"useLayoutDetection": False, "promptLabel": prompt_label}
            # 白板公式沿用实测的官网版面解析设置，保持段落和公式块。
            return {
                "useLayoutDetection": True,
                "formatBlockContent": True,
                "mergeLayoutBlocks": True,
                # 编号、脚注也可能是板书条件，保留飞桨识别到的这些内容。
                "markdownIgnoreLabels": [],
                "showFormulaNumber": True,
                "useDocOrientationClassify": False,
                "useDocUnwarping": False,
                "useChartRecognition": False,
                "useSealRecognition": True,
                # 白板手写可能被版面模型整体判成图片块；开启块内 OCR 才能把字读出来。
                "useOcrForImageBlock": True,
            }
        if preserve_pages:
            # Line boxes are overlaid on the original whiteboard PNG.
            return {"useDocOrientationClassify": False, "useDocUnwarping": False}
        return None

    async def recognize_models(
        self,
        attachments: list[OCRAttachment],
        *,
        models: Sequence[OCRModelSpec],
        prompt_label: str = "formula",
        preserve_pages: bool = True,
        poll_interval: float = 0.5,
    ) -> tuple[list[OCRResult], list[dict[str, Any]]]:
        """同一附件并发调用多路 OCR；单路失败只记录，不影响其他候选。"""
        candidates = [item for item in attachments if self._is_supported(item)]
        unsupported = [item.name for item in attachments if not self._is_supported(item)]
        if unsupported:
            raise PaddleOCRError(
                "白板选区只支持图片，无法识别：" + "、".join(unsupported[:3])
            )
        if not candidates or not models:
            return [], []
        self._resolve_token()
        if not self.configured:
            raise PaddleOCRError(
                "百度飞桨 OCR 未配置，请设置 AGENT_V2_PADDLEOCR_ACCESS_TOKEN；"
                "未配置时不会把原始图片直接交给识别模型。"
            )

        client = PaddleAPIClient(**self._client_kwargs(poll_interval))
        try:
            settled = await asyncio.gather(*(
                self._recognize_model(
                    client, attachment, spec, prompt_label, preserve_pages,
                )
                for attachment in candidates
                for spec in models
            ))
        finally:
            close = getattr(client, "close", None) or getattr(client, "aclose", None)
            if close is not None:
                await close()

        results: list[OCRResult] = []
        failures: list[dict[str, Any]] = []
        for result, failure in settled:
            if result is not None:
                results.append(result)
            if failure is not None:
                failures.append(failure)
        return results, failures

    async def _recognize_model(
        self,
        client: PaddleAPIClient,
        attachment: OCRAttachment,
        spec: OCRModelSpec,
        prompt_label: str,
        preserve_pages: bool,
    ) -> tuple[OCRResult | None, dict[str, Any] | None]:
        operation = client.parse_document if spec.document_layout else client.ocr
        options = self._options(spec.document_layout, preserve_pages, prompt_label)
        extra = {"options": options} if options else {}
        try:
            if attachment.content is not None:
                suffix = _UPLOAD_SUFFIXES.get(attachment.mime_type, ".bin")
                with NamedTemporaryFile(prefix="education-board-", suffix=suffix) as temporary:
                    temporary.write(attachment.content)
                    temporary.flush()
                    response = await operation(
                        file_path=temporary.name, model=spec.model, **extra,
                    )
            else:
                response = await operation(
                    file_url=attachment.url, model=spec.model, **extra,
                )
            pages = self._extract_pages(response) if preserve_pages else ()
            text = (
                "\n\n".join(page["markdown"] for page in pages)
                if pages else self._extract_text(response, preserve_format=preserve_pages)
            )
            if not text.strip():
                raise PaddleOCRError("飞桨 OCR 未返回文字")
            return OCRResult(
                attachment_id=attachment.id,
                attachment_name=attachment.name,
                text=text[:MAX_OCR_TEXT_CHARS],
                model=spec.model,
                pages=pages,
            ), None
        except Exception as exc:  # noqa: BLE001 - 单路失败降级为候选缺失
            reason = "timeout" if isinstance(exc, TimeoutError) else type(exc).__name__
            return None, {"model": spec.model, "reason": reason}

    async def _recognize_recorded(
        self,
        client: PaddleAPIClient,
        attachment: OCRAttachment,
        model: str,
        options: dict | None,
        work: TurnWork,
        load_content: Callable[[int], Awaitable[bytes]] | None,
    ) -> str:
        prefix = f"ocr:{attachment.id}"
        provider = sha256(json.dumps([
            (self._settings.paddleocr_base_url or PADDLE_API_BASE_URL).rstrip("/"), model, options,
        ], sort_keys=True).encode()).hexdigest()
        submission = await work.load_step(prefix + ":submission")
        if submission is not None and submission["provider"] != provider:
            raise PaddleOCRError("OCR 服务配置已变更，无法恢复原识别任务。")
        saved_text = await work.load_step(prefix + ":result")
        if saved_text is not None:
            return saved_text
        job_id = await work.load_step(prefix + ":job")
        if submission is None:
            content = attachment.content
            if content is None and load_content is not None:
                content = await load_content(attachment.id)
            if not content:
                raise PaddleOCRError("识别附件为空或已不可读取。")
            batch_id = uuid4().hex
            saved = await work.save_step(prefix + ":submission", {"batchId": batch_id, "provider": provider})
            submission = saved
            if saved["batchId"] == batch_id:
                # After recording the batch, any interruption is ambiguous. The same
                # attachment may only look up this batch until its job is known.
                try:
                    suffix = _UPLOAD_SUFFIXES.get(attachment.mime_type, ".bin")
                    job_id = await client.submit(
                        model=model, options=options, batch_id=batch_id,
                        upload=("scan" + suffix, content, attachment.mime_type),
                    )
                except httpx.HTTPStatusError as exc:
                    if 400 <= exc.response.status_code < 500 and exc.response.status_code != 408:
                        raise PaddleOCRError("OCR 服务拒绝本次识别，请核对服务配置。") from exc
                except (httpx.RequestError, ValueError, TimeoutError):
                    pass
        if job_id is None:
            try:
                job_id = await client.find_batch_job(submission["batchId"])
            except (httpx.HTTPError, ValueError, TimeoutError) as exc:
                raise PaddleOCRError("无法核对原 OCR 任务回执，请检查原任务状态后再重试。") from exc
        job_id = await work.save_step(prefix + ":job", job_id)
        try:
            text = self._extract_text(await client.wait_for_result(job_id))
        except (httpx.HTTPError, ValueError, TimeoutError) as exc:
            raise PaddleOCRError("读取原 OCR 任务结果失败，请稍后检查识别状态。") from exc
        if not text:
            raise PaddleOCRError("OCR 服务未返回可用于判卷的文字。")
        return await work.save_step(prefix + ":result", text[:MAX_OCR_TEXT_CHARS])

    @staticmethod
    def _is_supported(attachment: OCRAttachment) -> bool:
        mime = (attachment.mime_type or "").lower()
        return (
            mime.startswith("image/")
            or mime == "application/pdf"
            or attachment.name.lower().endswith(".pdf")
        )

    @staticmethod
    def _extract_pages(records: list) -> tuple[dict[str, Any], ...]:
        """读取托管 API 的页面和块，忽略图片和其他导出资源。"""
        pages = []
        for record in records:
            if not isinstance(record, dict):
                continue
            if record.get("errorCode", 0) not in (0, None):
                raise PaddleOCRError("飞桨未能完整识别选区")
            result = record.get("result")
            if not isinstance(result, dict):
                continue
            for page in result.get("layoutParsingResults") or result.get("ocrResults") or []:
                pruned = page.get("prunedResult") or {}
                pruned = pruned.get("res", pruned)
                blocks = [
                    {
                        "label": block.get("block_label", "text"),
                        "content": block["block_content"],
                        "bbox": block.get("block_bbox"),
                        "order": block.get("block_order"),
                    }
                    for block in (pruned.get("parsing_res_list") or [])
                    if isinstance(block.get("block_content"), str)
                ]
                if not blocks:
                    blocks = PaddleOCRService._text_line_blocks(pruned)
                markdown = (page.get("markdown") or {}).get("text")
                if not isinstance(markdown, str) or not markdown.strip():
                    markdown = "\n".join(block["content"] for block in blocks)
                pages.append({"pageNo": len(pages) + 1, "markdown": markdown, "blocks": blocks})
        return tuple(pages)

    @staticmethod
    def _text_line_blocks(pruned: dict) -> list[dict]:
        """通用 OCR 的三个数组使用同一行号，缺少可选字段时保留原文。"""
        lines = pruned.get("rec_texts")
        boxes = pruned.get("rec_boxes")
        scores = pruned.get("rec_scores")
        blocks = []
        for index, line in enumerate(lines if isinstance(lines, list) else []):
            if not isinstance(line, str):
                continue
            block: dict[str, Any] = {"label": "text", "content": line}
            if isinstance(boxes, list) and index < len(boxes):
                box = boxes[index]
                if (
                    isinstance(box, list) and len(box) == 4
                    and all(type(v) is int for v in box)
                    and 0 <= box[0] < box[2] and 0 <= box[1] < box[3]
                ):
                    block["bbox"] = box
            if isinstance(scores, list) and index < len(scores):
                score = scores[index]
                if type(score) in (int, float) and 0 <= score <= 1:
                    block["score"] = score
            blocks.append(block)
        return blocks

    @classmethod
    def _extract_text(cls, value: Any, *, preserve_format: bool = False) -> str:
        """兼容 SDK 不同版本的 typed result，优先提取 OCR 文本字段。"""
        if is_dataclass(value):
            value = asdict(value)
        elif hasattr(value, "model_dump"):
            value = value.model_dump(mode="json")
        elif hasattr(value, "dict"):
            value = value.dict()
        preferred = (
            "markdown",
            "markdown_text",
            "rec_texts",
            "block_content",
            "text",
            "rec_text",
            "content",
            "ocr_text",
        )

        def extract(node: Any, *, text_field: bool = False) -> list[str]:
            if isinstance(node, dict):
                fields = {str(key).lower().replace("-", "_"): child for key, child in node.items()}
                # SDK responses may expose the same page as markdown, recognized lines,
                # or raw and pruned results. Choose one representation of that page.
                for field in (*preferred, "pruned_result", "raw"):
                    if field in fields:
                        lines = extract(fields[field], text_field=field in preferred)
                        if any(line.strip() for line in lines):
                            return lines
                return [line for child in fields.values() for line in extract(child)]
            if isinstance(node, (list, tuple)):
                return [line for child in node for line in extract(child, text_field=text_field)]
            if text_field and isinstance(node, str):
                if preserve_format:
                    return [node]
                return [
                    line for line in map(str.strip, node.splitlines())
                    if line and not line.startswith(("http://", "https://"))
                ]
            return []

        return "\n".join(extract(value))
