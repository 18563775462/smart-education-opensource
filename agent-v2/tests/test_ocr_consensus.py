import json
from types import SimpleNamespace

import pytest
from langchain_core.messages import AIMessage

from education_agent_v2.ocr import OCRResult
from education_agent_v2.ocr_consensus import build_candidates, resolve_ocr_consensus
from education_agent_v2.security.policy import RequestContext

CONTEXT = RequestContext("whiteboard-test-token-32-chars", 1)
CHEMISTRY = "CHEMISTRY_EQUATION_ANALYZE"


def _results() -> list[OCRResult]:
    """还原线上实测：VL 把加号读成条件箭头，通用 OCR 粘连，Structure 读对。"""
    return [
        OCRResult(
            41, "selection.png", r"$$2H_{2}\xrightarrow{O_{2}}\rightarrow2H_{2}O$$",
            "PaddleOCR-VL-1.6",
        ),
        OCRResult(41, "selection.png", "2H2-fO→2H.O", "PP-OCRv6"),
        OCRResult(41, "selection.png", "2H2+O2→2H2O", "PP-StructureV3"),
    ]


def test_build_candidates_normalizes_and_extracts_formula_blocks() -> None:
    candidates = build_candidates(
        _results(), action=CHEMISTRY, include_formulas=True,
    )

    assert [candidate.model for candidate in candidates] == [
        "PaddleOCR-VL-1.6", "PP-OCRv6", "PP-StructureV3",
    ]
    assert candidates[0].text.startswith("$$") and candidates[0].text.endswith("$$")
    assert candidates[2].text == r"$2H2 + O2 \rightarrow 2H2O$"
    assert candidates[2].formula_blocks == (r"2H2 + O2 \rightarrow 2H2O",)
    assert candidates[1].formula_blocks == (r"2H2-fO \rightarrow 2H.O",)


@pytest.mark.asyncio
async def test_deterministic_fallback_prefers_verified_chemistry() -> None:
    candidates = build_candidates(
        _results(), action=CHEMISTRY, include_formulas=True,
    )
    runtime = SimpleNamespace(settings=SimpleNamespace(ocr_consensus_enabled=True))

    consensus = await resolve_ocr_consensus(
        runtime, CONTEXT, candidates, action=CHEMISTRY, include_formulas=True,
    )

    assert consensus.selected_model == "PP-StructureV3"
    assert consensus.text == candidates[2].text
    assert consensus.candidates[2]["check"] == {
        "balancedEquation": "2H2 + O2 → 2H2O",
        "inputBalanced": True,
    }
    assert consensus.confidence >= 70
    assert consensus.reviews == ()


@pytest.mark.asyncio
async def test_three_reviewers_and_judge_select_verified_candidate() -> None:
    calls: list[list] = []

    async def invoke(messages, tools=None, context=None):
        calls.append(messages)
        system = str(messages[0].content)
        if "最终裁决" in system:
            return AIMessage(content=json.dumps({
                "selectedModel": "PP-StructureV3",
                "recognizedText": "2H2+O2→2H2O",
                "confidence": 93,
                "needsTeacherReview": False,
                "corrections": ["统一箭头写法"],
                "reason": "结构与元素守恒都成立",
            }, ensure_ascii=False))
        if "字符与符号" in system:
            raise RuntimeError("reviewer unavailable")
        return AIMessage(content=json.dumps({
            "preferred": "PP-StructureV3",
            "scores": {"PP-StructureV3": 95, "PaddleOCR-VL-1.6": 42, "PP-OCRv6": 30},
            "issues": {"PP-OCRv6": ["物种不完整"]},
            "reason": "PP-StructureV3 可配平且字符最完整",
        }, ensure_ascii=False))

    runtime = SimpleNamespace(
        settings=SimpleNamespace(
            ocr_consensus_enabled=True,
            ocr_consensus_reviewer_timeout_seconds=5,
            ocr_consensus_judge_timeout_seconds=5,
        ),
        _invoke_model=invoke,
    )
    candidates = build_candidates(
        _results(), action=CHEMISTRY, include_formulas=True,
    )

    consensus = await resolve_ocr_consensus(
        runtime, CONTEXT, candidates, action=CHEMISTRY, include_formulas=True,
    )

    assert consensus.selected_model == "PP-StructureV3"
    assert consensus.text == candidates[2].text
    assert consensus.confidence == 93
    assert consensus.needs_teacher_review is False
    assert len([call for call in calls if "评审 Agent" in str(call[0].content)]) == 3
    assert len([call for call in calls if "最终裁决" in str(call[0].content)]) == 1
    # 一个评审超时/失败，另外两个评审仍进入裁决。
    assert [review["lens"] for review in consensus.reviews] == ["公式与版面", "学科约束"]


@pytest.mark.asyncio
async def test_unrelated_judge_rewrite_is_rejected() -> None:
    async def invoke(messages, tools=None, context=None):
        system = str(messages[0].content)
        if "最终裁决" in system:
            return AIMessage(content=json.dumps({
                "selectedModel": "PP-StructureV3",
                "recognizedText": "这是一段与选区无关的讲解",
                "confidence": 99,
                "needsTeacherReview": False,
                "reason": "随便给一个结果",
            }, ensure_ascii=False))
        return AIMessage(content=json.dumps({
            "preferred": "PP-StructureV3", "scores": {"PP-StructureV3": 90}, "issues": {},
            "reason": "可配平",
        }, ensure_ascii=False))

    runtime = SimpleNamespace(
        settings=SimpleNamespace(ocr_consensus_enabled=True),
        _invoke_model=invoke,
    )
    candidates = build_candidates(
        _results(), action=CHEMISTRY, include_formulas=True,
    )

    consensus = await resolve_ocr_consensus(
        runtime, CONTEXT, candidates, action=CHEMISTRY, include_formulas=True,
    )

    assert consensus.text == candidates[2].text
    assert consensus.needs_teacher_review is True


@pytest.mark.asyncio
async def test_single_candidate_skips_reviewers_and_flags_teacher_review() -> None:
    async def invoke(messages, tools=None, context=None):
        raise AssertionError("single candidate must not call agents")

    runtime = SimpleNamespace(
        settings=SimpleNamespace(ocr_consensus_enabled=True),
        _invoke_model=invoke,
    )
    candidates = build_candidates(
        _results()[:1], action=CHEMISTRY, include_formulas=True,
    )

    consensus = await resolve_ocr_consensus(
        runtime, CONTEXT, candidates, action=CHEMISTRY, include_formulas=True,
    )

    assert consensus.selected_model == "PaddleOCR-VL-1.6"
    assert consensus.needs_teacher_review is True
    assert consensus.reviews == ()


@pytest.mark.asyncio
async def test_text_majority_wins_without_agent_calls() -> None:
    results = [
        OCRResult(7, "s.png", "床前明月光，疑是地上霜", "PaddleOCR-VL-1.6"),
        OCRResult(7, "s.png", "床前明月光，疑是地上霜", "PP-StructureV3"),
        OCRResult(7, "s.png", "床前明月先，疑是地上霜", "PP-OCRv6"),
    ]
    runtime = SimpleNamespace(settings=SimpleNamespace(ocr_consensus_enabled=False))
    candidates = build_candidates(
        results, action="CHINESE_TEXT_EXPLAIN", include_formulas=False,
    )

    consensus = await resolve_ocr_consensus(
        runtime, CONTEXT, candidates, action="CHINESE_TEXT_EXPLAIN",
    )

    assert consensus.text == "床前明月光，疑是地上霜"
    assert consensus.confidence == 95
    assert consensus.needs_teacher_review is False


@pytest.mark.asyncio
async def test_judge_call_is_bounded_when_it_fails() -> None:
    async def invoke(messages, tools=None, context=None):
        system = str(messages[0].content)
        if "最终裁决" in system:
            raise TimeoutError("judge timeout")
        return AIMessage(content=json.dumps({
            "preferred": "PP-OCRv6",
            "scores": {"PP-OCRv6": 88},
            "issues": {},
            "reason": "可配平",
        }, ensure_ascii=False))

    runtime = SimpleNamespace(
        settings=SimpleNamespace(
            ocr_consensus_enabled=True,
            ocr_consensus_reviewer_timeout_seconds=5,
            ocr_consensus_judge_timeout_seconds=5,
        ),
        _invoke_model=invoke,
    )
    candidates = build_candidates(
        _results(), action=CHEMISTRY, include_formulas=True,
    )

    consensus = await resolve_ocr_consensus(
        runtime, CONTEXT, candidates, action=CHEMISTRY, include_formulas=True,
    )

    assert consensus.selected_model == "PP-StructureV3"
    assert consensus.needs_teacher_review is True
    assert len(consensus.reviews) == 3


@pytest.mark.asyncio
async def test_empty_candidates_raise_actionable_error() -> None:
    with pytest.raises(ValueError, match="校正栏"):
        await resolve_ocr_consensus(
            SimpleNamespace(settings=SimpleNamespace()),
            CONTEXT,
            [],
            action=CHEMISTRY,
        )
