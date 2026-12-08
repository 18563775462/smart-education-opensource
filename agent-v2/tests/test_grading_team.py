import json
from unittest.mock import AsyncMock

import pytest

from education_agent_v2.grading.agents import GradingTeam, objective_answer
from education_agent_v2.grading.tencent import (
    ProviderError,
    TencentGradingProvider,
    normalize_evidence,
    tc3_headers,
)
from education_agent_v2.config import Settings
from education_agent_v2.models.context_budget import ContextBudgetExceeded, enforce_context_budget
from education_agent_v2.graph.history import conversation_messages
from langchain_core.messages import HumanMessage


def question(kind=1, rubric=None):
    return {
        "paperQuestionId": 7,
        "questionNo": "1",
        "stem": "选择正确答案",
        "questionType": kind,
        "fullScore": 5,
        "answer": "A",
        "rubric": rubric,
    }


@pytest.mark.asyncio
async def test_product_subagents_match_then_score_without_using_vendor_correctness():
    invoke = AsyncMock(
        return_value=json.dumps(
            {"answers": [{"paperQuestionId": 7, "studentAnswer": "B", "certain": True}]}
        )
    )
    team = GradingTeam()
    result = await team.run(
        invoke,
        {"questions": [question(rubric={"objectiveRule": "EXACT_MATCH"})]},
        [{"HandwriteInfo": "B", "RightAnswer": "B", "IsCorrect": True}],
        AsyncMock(),
    )
    assert result["suggestions"][0]["score"] == 0
    assert result["agents"] == ["document_vision", "answer_matching", "scoring", "grading_review"]
    assert invoke.await_count == 1  # Rules need no additional model inference.


@pytest.mark.asyncio
async def test_missing_rubric_and_uncertain_matching_never_yield_definite_score():
    for certain in (True, False):
        invoke = AsyncMock(
            return_value=json.dumps(
                {"answers": [{"paperQuestionId": 7, "studentAnswer": "A", "certain": certain}]}
            )
        )
        result = await GradingTeam().run(invoke, {"questions": [question()]}, [], AsyncMock())
        assert result["suggestions"][0]["score"] is None
        assert result["suggestions"][0]["warnings"]
        assert invoke.await_count == 1


@pytest.mark.asyncio
async def test_student_number_mismatch_stops_scoring_before_any_grading_model_call():
    invoke = AsyncMock(
        return_value=json.dumps(
            {
                "studentNumber": "OTHER-STUDENT",
                "answers": [{"paperQuestionId": 7, "studentAnswer": "内容", "certain": True}],
            }
        )
    )
    result = await GradingTeam().run(
        invoke,
        {"studentNo": "SYNTH-50", "questions": [question(5, {"instructions": "按步骤给分"})]},
        [],
        AsyncMock(),
    )
    assert result["suggestions"][0]["score"] is None
    assert "STUDENT_IDENTITY_MISMATCH" in result["warnings"]
    assert invoke.await_count == 1


@pytest.mark.asyncio
@pytest.mark.parametrize("invalid", [99, -1, float("nan"), True, 1.234])
async def test_guard_rejects_invalid_llm_scores(invalid):
    invoke = AsyncMock(
        side_effect=[
            json.dumps(
                {"answers": [{"paperQuestionId": 7, "studentAnswer": "我的答案", "certain": True}]}
            ),
            json.dumps({"score": invalid, "reason": "评分建议"}),
        ]
    )
    result = await GradingTeam().run(
        invoke, {"questions": [question(5, {"instructions": "按完整性给分"})]}, [], AsyncMock()
    )
    assert result["suggestions"][0]["score"] is None
    assert result["suggestions"][0]["warnings"] == ["SCORE_INVALID_TEACHER_REVIEW"]


@pytest.mark.asyncio
async def test_foreign_or_duplicate_question_id_is_rejected():
    invoke = AsyncMock(
        return_value=json.dumps(
            {"answers": [{"paperQuestionId": 123, "studentAnswer": "A", "certain": True}]}
        )
    )
    with pytest.raises(ProviderError, match="MATCHING_RESULT_INVALID"):
        await GradingTeam().run(invoke, {"questions": [question()]}, [], AsyncMock())


def test_answer_normalization_does_not_confuse_text_with_option_letter():
    assert objective_answer('["B", "A"]', 2) == "AB"
    assert objective_answer("AAB", 2) is None
    assert objective_answer("answer is A", 1) is None
    assert objective_answer("正确", 3) == "T"


def test_context_256k_accepts_configuration_and_counts_chinese_and_tool_schema():
    settings = Settings(_env_file=None, context_max_tokens=256000)
    assert settings.context_max_tokens == 256000
    enforce_context_budget(settings, [HumanMessage(content="数学试卷" * 1000)])
    with pytest.raises(ContextBudgetExceeded):
        enforce_context_budget(settings, [HumanMessage(content="中" * 90000)])
    with pytest.raises(ContextBudgetExceeded):
        enforce_context_budget(
            settings, [HumanMessage(content="短问题")], [{"schema": "x" * 256000}]
        )
    history = conversation_messages(
        [{"id": 1, "type": "user", "content": "中" * 2000}], 2, max_tokens=4000
    )
    assert history == []


@pytest.mark.asyncio
async def test_tencent_resumes_persisted_job_and_never_resubmits_unknown_outcome():
    provider = TencentGradingProvider(Settings(_env_file=None))
    provider.call = AsyncMock(return_value={"JobStatus": "DONE", "QuestionInfo": []})
    meta = {"id": 9}
    await provider.recognize(
        [(meta, b"bytes")], {"9": {"state": "SUBMITTED", "jobId": "cloud-1"}}, AsyncMock()
    )
    assert provider.call.await_args.args == ("DescribeQuestionMarkAgentJob", {"JobId": "cloud-1"})
    with pytest.raises(ProviderError, match="TENCENT_SUBMIT_OUTCOME_UNKNOWN"):
        await provider.recognize([(meta, b"bytes")], {"9": {"state": "SUBMITTING"}}, AsyncMock())
    assert provider.call.await_count == 1
    await provider.close()


@pytest.mark.asyncio
async def test_tencent_persists_intent_and_job_id_before_query():
    provider = TencentGradingProvider(Settings(_env_file=None))
    seen = []

    async def persist(state):
        seen.append(json.loads(json.dumps(state)))

    async def call(action, payload):
        if action == "SubmitQuestionMarkAgentJob":
            assert seen[-1] == {"9": {"state": "SUBMITTING"}}
            assert "ImageBase64" in payload and "ImageUri" not in payload
            return {"JobId": "cloud-2"}
        assert seen[-1]["9"]["jobId"] == "cloud-2"
        return {"JobStatus": "DONE", "QuestionInfo": []}

    provider.call = call
    await provider.recognize([({"id": 9}, b"bytes")], {}, persist)
    await provider.close()


def test_tencent_signing_is_stable_and_binds_body_without_exposing_secret():
    headers = tc3_headers(
        "test-id", "test-secret", "SubmitQuestionMarkAgentJob", b"{}", "ap-beijing", 1700000000
    )
    assert headers == tc3_headers(
        "test-id", "test-secret", "SubmitQuestionMarkAgentJob", b"{}", "ap-beijing", 1700000000
    )
    assert (
        headers["Authorization"]
        != tc3_headers(
            "test-id",
            "test-secret",
            "SubmitQuestionMarkAgentJob",
            b'{"x":1}',
            "ap-beijing",
            1700000000,
        )["Authorization"]
    )
    assert "test-secret" not in str(headers)


def test_provider_coordinates_require_an_original_frame_and_solutions_are_not_evidence():
    result = {
        "QuestionInfo": [
            {
                "Width": 800,
                "Height": 600,
                "OrgWidth": 800,
                "OrgHeight": 600,
                "Angle": 0,
                "ImageBase64": "PRIVATE_IMAGE",
                "ResultList": [
                    {
                        "Question": [{"Text": "1.题干"}],
                        "RightAnswer": "VENDOR_ANSWER",
                        "Answer": [
                            {
                                "Text": "A",
                                "PageIndex": 1,
                                "Coord": {
                                    "LeftTop": {"X": 10, "Y": 20},
                                    "RightTop": {"X": 40, "Y": 20},
                                    "RightBottom": {"X": 40, "Y": 50},
                                    "LeftBottom": {"X": 10, "Y": 50},
                                },
                            }
                        ],
                    }
                ],
            }
        ]
    }
    evidence = normalize_evidence(9, result)
    assert evidence["snippets"][0]["regions"][0]["width"] == 30
    assert "PRIVATE_IMAGE" not in str(evidence) and "VENDOR_ANSWER" not in str(evidence)
    result["QuestionInfo"][0]["Angle"] = 2
    evidence = normalize_evidence(9, result)
    assert evidence["snippets"][0]["regions"] == []
    assert evidence["warnings"] == ["COORDINATE_TRANSFORM_UNVERIFIED"]
