from education_agent_v2.config import Settings
from dataclasses import dataclass

import pytest

from education_agent_v2.ocr import PaddleOCRError, PaddleOCRService
from education_agent_v2.ocr import OCRAttachment, OCRModelSpec


@dataclass
class _SdkPage:
    pruned_result: dict
    raw: dict


@dataclass
class _SdkResult:
    job_id: str
    pages: list[_SdkPage]


def test_extract_text_selects_one_representation_per_page() -> None:
    value = {
        "pages": [
            {"rec_texts": ["第1题", "答案：A"], "markdown": "第1题\n答案：A"},
        ],
        "job_id": "job-1",
        "result_url": "https://example.invalid/result.json",
    }

    assert PaddleOCRService._extract_text(value) == "第1题\n答案：A"


def test_whiteboard_format_survives_legacy_text_response() -> None:
    lines = ["  **山高**", "", r"\*水长\*", "https://example.invalid/lesson", ""]
    result = {"pages": [{"rec_texts": lines}]}
    assert PaddleOCRService._extract_text(result, preserve_format=True) == "\n".join(lines)


def test_extract_text_preserves_repeated_lines_and_pages() -> None:
    page = {"blocks": [{"text": "A"}, {"text": "B"}, {"text": "A"}]}
    assert PaddleOCRService._extract_text({"pages": [page, page]}) == "A\nB\nA\nA\nB\nA"


def test_general_ocr_preserves_line_box_and_score_by_original_index() -> None:
    pruned = {
        "rec_texts": [None, "山高水", "缺少元数据", "旧格式"],
        "rec_boxes": [[0, 0, 10, 10], [0, 6, 890, 295], [0, 0, 0, 20]],
        "rec_scores": [0, 0.995, 9],
    }
    page, = PaddleOCRService._extract_pages([{"result": {"ocrResults": [{"prunedResult": pruned}]}}])
    assert page["blocks"] == [
        {"label": "text", "content": "山高水", "bbox": [0, 6, 890, 295], "score": 0.995},
        {"label": "text", "content": "缺少元数据"},
        {"label": "text", "content": "旧格式"},
    ]
    assert page["markdown"] == "山高水\n缺少元数据\n旧格式"


def test_paddle_ocr_is_not_configured_without_access_token() -> None:
    service = PaddleOCRService(Settings(paddleocr_access_token=""))

    assert service.configured is False


def test_extract_text_supports_official_sdk_dataclass_result() -> None:
    value = _SdkResult(
        job_id="job-1",
        pages=[
            _SdkPage(
                pruned_result={"rec_texts": ["题干", "学生答案：B"]},
                raw={"result_url": "https://example.invalid"},
            )
        ],
    )

    assert PaddleOCRService._extract_text(value) == "题干\n学生答案：B"


@pytest.mark.asyncio
async def test_recognize_models_runs_all_pipelines_and_tolerates_one_failure(monkeypatch) -> None:
    calls: list[tuple] = []

    class FakeClient:
        def __init__(self, **kwargs):
            calls.append(("init", kwargs["token"]))

        async def ocr(self, **kwargs):
            calls.append(("ocr", kwargs["model"]))
            if kwargs["model"] == "PP-OCRv6":
                raise TimeoutError("provider slow")
            return {"pages": [{"rec_texts": [kwargs["model"] + " 结果"]}]}

        async def parse_document(self, **kwargs):
            calls.append(("parse", kwargs["model"], kwargs.get("options")))
            return {"result": {"layoutParsingResults": [{
                "markdown": {"text": kwargs["model"] + " 结果"},
                "prunedResult": {},
            }]}}

        async def close(self):
            calls.append(("close",))

    monkeypatch.setattr("education_agent_v2.ocr.PaddleAPIClient", FakeClient)
    service = PaddleOCRService(Settings(paddleocr_access_token="token"))

    results, failures = await service.recognize_models(
        [OCRAttachment(1, "board.png", "image/png", "IMAGE", "", b"png")],
        models=[
            OCRModelSpec("PaddleOCR-VL-1.6", document_layout=True),
            OCRModelSpec("PP-OCRv6"),
            OCRModelSpec("PP-StructureV3", document_layout=True),
        ],
    )

    assert [result.model for result in results] == ["PaddleOCR-VL-1.6", "PP-StructureV3"]
    assert failures == [{"model": "PP-OCRv6", "reason": "timeout"}]
    assert {call[0] for call in calls} == {"init", "ocr", "parse", "close"}
    layout_calls = [call for call in calls if call[0] == "parse"]
    assert [call[1] for call in layout_calls] == ["PaddleOCR-VL-1.6", "PP-StructureV3"]
    assert all(call[2]["useLayoutDetection"] is True for call in layout_calls)


@pytest.mark.asyncio
async def test_recognize_uses_hosted_api_client(monkeypatch) -> None:
    calls: list[dict] = []

    class FakeClient:
        def __init__(self, **kwargs):
            calls.append({"init": kwargs})

        async def ocr(self, **kwargs):
            calls.append(kwargs)
            return {"pages": [{"rec_texts": ["官方 OCR 结果"]}]}

        async def close(self):
            calls.append({"close": True})

    monkeypatch.setattr("education_agent_v2.ocr.PaddleAPIClient", FakeClient)
    service = PaddleOCRService(Settings(paddleocr_access_token="token"))

    result = await service.recognize(
        [OCRAttachment(1, "scan.png", "image/png", "IMAGE", "https://files.test/scan.png")]
    )

    assert result[0].text == "官方 OCR 结果"
    assert calls[1]["file_url"] == "https://files.test/scan.png"
    assert calls[1]["model"] == "PP-OCRv6"
    assert calls[-1] == {"close": True}

    await service.recognize(
        [OCRAttachment(2, "board.png", "image/png", "IMAGE", "https://files.test/board.png")],
        preserve_pages=True,
    )
    assert calls[-2]["options"] == {"useDocOrientationClassify": False, "useDocUnwarping": False}


@pytest.mark.asyncio
@pytest.mark.parametrize("fail", [False, True])
async def test_private_scan_uses_temporary_file_and_always_removes_it(monkeypatch, fail):
    from pathlib import Path

    paths = []
    closed = []
    content = b"%PDF-1.7 private original"

    class FakeClient:
        def __init__(self, **kwargs):
            assert kwargs["token"] == "ocr-provider-test-token"

        async def ocr(self, **kwargs):
            assert set(kwargs) == {"file_path", "model"}
            path = Path(kwargs["file_path"])
            paths.append(path)
            assert path.suffix == ".pdf"
            assert path.read_bytes() == content
            assert path.stat().st_mode & 0o077 == 0
            if fail:
                raise RuntimeError("provider failed")
            return {"text": "已识别"}

        async def close(self):
            closed.append(True)

    monkeypatch.setattr("education_agent_v2.ocr.PaddleAPIClient", FakeClient)
    service = PaddleOCRService(Settings(paddleocr_access_token="REPLACE_WITH_YOUR_TEST_TOKEN"))
    attachment = OCRAttachment(8, "../../原卷.pdf", "application/pdf", "DOCUMENT", "", content)
    assert "private original" not in repr(attachment)
    if fail:
        with pytest.raises(PaddleOCRError):
            await service.recognize([attachment])
    else:
        result = await service.recognize([attachment])
        assert result[0].text == "已识别"
    assert len(paths) == 1
    assert not paths[0].exists()
    assert closed == [True]
