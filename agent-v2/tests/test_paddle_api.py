import asyncio
import json
import sys

import httpx
import pytest

from education_agent_v2.paddle_api import PaddleAPIClient
from education_agent_v2.ocr import OCRAttachment, PaddleOCRService
from education_agent_v2.config import Settings


@pytest.mark.asyncio
async def test_owned_image_upload_poll_and_jsonl_without_inference_or_token_leak(tmp_path):
    calls = []
    states = iter(["running", "done"])

    def handler(request):
        calls.append(request)
        if request.url.host == "result.test":
            assert "authorization" not in request.headers
            return httpx.Response(
                200,
                text=json.dumps(
                    {"result": {"layoutParsingResults": [{"markdown": {"text": "$y=x^2+1$"}}]}}
                ),
            )
        assert request.headers["authorization"] == "Bearer private-test"
        if request.method == "POST":
            body = request.read()
            assert b"owned-pixels" in body and b"PaddleOCR-VL-1.6" in body
            assert b'"promptLabel": "formula"' in body
            return httpx.Response(200, json={"code": 0, "data": {"jobId": "job-1"}})
        return httpx.Response(
            200,
            json={
                "data": {
                    "state": next(states),
                    "resultUrl": {"jsonUrl": "https://result.test/result.jsonl"},
                }
            },
        )

    client = PaddleAPIClient(
        token="private-test", request_timeout=1, poll_timeout=1, poll_interval=0.001
    )
    await client._http.aclose()
    client._http = httpx.AsyncClient(transport=httpx.MockTransport(handler))
    path = tmp_path / "selection.png"
    path.write_bytes(b"owned-pixels")
    before = set(sys.modules)
    try:
        result = await client.parse_document(
            file_path=str(path), model="PaddleOCR-VL-1.6", options={"promptLabel": "formula"}
        )
    finally:
        await client.close()
    assert PaddleOCRService._extract_text(result) == "$y=x^2+1$"
    assert not any(
        name.startswith(("paddleocr", "paddlex", "cv2")) for name in set(sys.modules) - before
    )
    assert [r.method for r in calls] == ["POST", "GET", "GET", "GET"]


@pytest.mark.asyncio
@pytest.mark.parametrize("failure", ["submit", "status", "format", "result-url", "timeout"])
async def test_failures_never_resubmit_an_ocr_job(failure):
    posts = []

    async def handler(request):
        if request.method == "POST":
            posts.append(request)
            if failure == "submit":
                raise httpx.ReadTimeout("ambiguous submission")
            return httpx.Response(200, json={"data": {"jobId": "job-1"}})
        if failure == "timeout":
            await asyncio.sleep(1)
        if failure == "format":
            return httpx.Response(200, json={"code": 401, "data": {}})
        if failure == "result-url":
            return httpx.Response(
                200,
                json={
                    "data": {"state": "done", "resultUrl": {"jsonUrl": "http://result.test/unsafe"}}
                },
            )
        return httpx.Response(200, json={"data": {"state": "failed"}})

    client = PaddleAPIClient(token="test", request_timeout=1, poll_timeout=0.02)
    await client._http.aclose()
    client._http = httpx.AsyncClient(transport=httpx.MockTransport(handler))
    try:
        with pytest.raises((ValueError, TimeoutError, httpx.ReadTimeout)):
            await client.ocr(file_url="https://input.test/scan.png", model="PP-OCRv6")
    finally:
        await client.close()
    assert len(posts) == 1


@pytest.mark.asyncio
async def test_handwritten_text_uses_vl_ocr_prompt_and_fast_polling(monkeypatch):
    class Client:
        def __init__(self, **kwargs):
            assert kwargs["poll_interval"] == 0.5

        async def parse_document(self, **kwargs):
            assert kwargs["model"] == "PaddleOCR-VL-1.6"
            assert kwargs["options"] == {"useLayoutDetection": False, "promptLabel": "ocr"}
            return [{"result": {"layoutParsingResults": [{"markdown": {"text": "床前明月光"}}]}}]

        async def close(self):
            pass

    monkeypatch.setattr("education_agent_v2.ocr.PaddleAPIClient", Client)
    result = await PaddleOCRService(Settings(paddleocr_access_token="test")).recognize(
        [OCRAttachment(1, "selection.png", "image/png", "IMAGE", "", b"pixels")],
        document_layout=True,
        prompt_label="ocr",
        poll_interval=0.5,
    )
    assert result[0].text == "床前明月光"


@pytest.mark.asyncio
async def test_whiteboard_layout_preserves_markdown_blocks_and_rejects_result_errors(monkeypatch):
    latex = r"$$ \begin{array}{l}x+y=5\\x-y=1\end{array} $$"
    markdown = "## 方程组\n\n" + latex + "\n"
    record = {"errorCode": 0, "result": {"layoutParsingResults": [
        {"markdown": {"text": markdown}, "prunedResult": {"parsing_res_list": [
            {"block_label": "display_formula", "block_order": 1, "block_content": latex}
        ]}, "outputImages": {"oversized": "ignored"}},
        {"markdown": {"text": "第二页"}},
    ]}}

    class Client:
        def __init__(self, **kwargs):
            pass

        async def parse_document(self, *, model, options, **kwargs):
            assert model == "PaddleOCR-VL-1.6"
            assert options["useLayoutDetection"] is True
            assert options["useDocUnwarping"] is False
            assert "promptLabel" not in options
            return [record]

        async def close(self):
            pass

    monkeypatch.setattr("education_agent_v2.ocr.PaddleAPIClient", Client)
    service = PaddleOCRService(Settings(paddleocr_access_token="test"))
    attachments = [OCRAttachment(1, "selection.png", "image/png", "IMAGE", "", b"pixels")]
    result = (await service.recognize(attachments, document_layout=True, preserve_pages=True))[0]
    assert result.text == markdown + "\n\n第二页"
    assert [page["pageNo"] for page in result.pages] == [1, 2]
    assert result.pages[0]["blocks"][0]["content"] == latex
    assert "outputImages" not in result.pages[0]
    record["errorCode"] = 500
    with pytest.raises(RuntimeError, match="未能完整识别"):
        await service.recognize(attachments, document_layout=True, preserve_pages=True)
