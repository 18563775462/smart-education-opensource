from types import SimpleNamespace

import pytest
from langchain_core.messages import AIMessage

from education_agent_v2.classroom import generate_classroom_summary
from education_agent_v2.domain import WhiteboardClassroomSummaryRequest
from education_agent_v2.security.policy import RequestContext


@pytest.mark.asyncio
async def test_classroom_summary_uses_authorized_stats_and_v2_rag() -> None:
    class Gateway:
        def __init__(self) -> None:
            self.rag_parameters = None
            self.saved_review = None

        async def whiteboard_interaction_stats(self, context, session_id):
            assert context.tenant_id == 1
            assert session_id == 31
            return {
                "sessionId": 31,
                "subjectId": 10,
                "gradeId": 8,
                "participantCount": 3,
                "interactedStudentCount": 2,
                "participationRate": 66.67,
                "questionCount": 1,
                "answerCount": 2,
                "questions": [
                    {
                        "questionId": "q1",
                        "title": "2+2=?",
                        "responseCount": 2,
                        "correctCount": 1,
                        "correctRate": 50,
                        "answerDistribution": {"4": 1, "5": 1},
                    }
                ],
            }

        async def invoke_domain(self, method, path, _context, *, parameters):
            assert method == "GET"
            assert path.endswith("school-knowledge")
            self.rag_parameters = parameters
            return [
                {
                    "segmentId": 7,
                    "documentId": 9,
                    "documentName": "形成性评价指南",
                    "content": "低于七成参与率时应提供更多低门槛互动。",
                    "score": 0.88,
                }
            ]

        async def save_whiteboard_classroom_review(self, _context, payload):
            self.saved_review = payload
            return {"id": 81, "generatedTime": "2026-09-09T05:00:00"}

    class Runtime:
        def __init__(self) -> None:
            self.gateway = Gateway()
            self.settings = SimpleNamespace(
                agentic_rag_top_k=20,
                agentic_rag_top_n=6,
                agentic_rag_max_evidence_chars=12_000,
            )
            self.model_messages = None

        async def _invoke_model(self, messages, *, context):
            assert context.access_token == "a" * 32
            self.model_messages = messages
            return AIMessage(
                content=(
                    '{"summary":"课堂参与度有提升空间",'
                    '"strengths":["已有两名学生参与"],'
                    '"risks":["本题正确率为50%"],'
                    '"suggestions":["增加一次全员作答"]}'
                )
            )

    runtime = Runtime()
    result = await generate_classroom_summary(
        runtime,
        RequestContext("a" * 32, 1),
        WhiteboardClassroomSummaryRequest(sessionId=31),
    )

    assert result["runtimeVersion"] == "agent-v2"
    assert result["reviewId"] == 81
    assert result["summary"].startswith("本节课堂统计成员 3 人")
    assert "当前互动参与率为 66.67%" in result["risks"][0]
    assert result["suggestions"][0].startswith("下一轮采用全员作答")
    assert "增加一次全员作答" in result["suggestions"]
    assert result["citations"] == [
        {
            "segmentId": 7,
            "documentId": 9,
            "documentName": "形成性评价指南",
            "score": 0.88,
        }
    ]
    assert runtime.gateway.rag_parameters["subjectId"] == 10
    assert runtime.gateway.rag_parameters["curriculumGradeId"] == 8
    assert runtime.gateway.rag_parameters["strictSemantic"] is True
    assert runtime.gateway.saved_review["sessionId"] == 31
    assert "statistics" not in runtime.gateway.saved_review
    assert "66.67" in runtime.model_messages[-1].content
