import json
from types import SimpleNamespace

import pytest
from langchain_core.messages import AIMessage, HumanMessage

from education_agent_v2.domain import WhiteboardQuestionRequest
from education_agent_v2.security.policy import RequestContext
from education_agent_v2.whiteboard_questions import generate_whiteboard_questions

CONTEXT = RequestContext("whiteboard-test-token-32-chars", 1)
REQUEST = WhiteboardQuestionRequest(
    whiteboardId=5, pageNo=1, elementIds=["pen-1"],
)


def _existing(index: int, stem: str) -> dict:
    return {
        "id": index,
        "questionType": 1,
        "difficultyLevel": 2,
        "stem": stem,
        "options": [{"key": "A", "content": "正确"}, {"key": "B", "content": "错误"}],
        "answer": "A",
        "analysis": "解析",
        "defaultScore": 5,
        "knowledgePointNames": ["质量守恒"],
        "generated": False,
    }


def _prepared(questions: list[dict]) -> dict:
    return {
        "subjectName": "化学",
        "gradeName": "九年级",
        "knowledgePoints": [{"id": 7, "name": "质量守恒定律"}],
        "sourceText": "2H2 + O2 -> 2H2O",
        "questions": questions,
    }


@pytest.mark.asyncio
async def test_five_existing_questions_skip_generation_and_save() -> None:
    class Gateway:
        async def prepare_whiteboard_questions(self, _context, payload):
            assert payload == {"whiteboardId": 5, "pageNo": 1, "elementIds": ["pen-1"]}
            return _prepared([_existing(index, f"已有题目 {index}") for index in range(5)])

        async def save_whiteboard_questions(self, _context, _payload):
            raise AssertionError("题库已满 5 题时不应写库")

    async def invoke(_messages, context=None):
        raise AssertionError("题库已满 5 题时不应调用模型")

    runtime = SimpleNamespace(gateway=Gateway(), _invoke_model=invoke,
                              settings=SimpleNamespace(whiteboard_question_timeout_seconds=5))
    result = await generate_whiteboard_questions(runtime, CONTEXT, REQUEST)

    assert result["generatedCount"] == 0
    assert len(result["questions"]) == 5
    assert all(question["generated"] is False for question in result["questions"])


@pytest.mark.asyncio
async def test_missing_questions_are_generated_validated_and_saved() -> None:
    saved: dict = {}

    class Gateway:
        async def prepare_whiteboard_questions(self, _context, _payload):
            return _prepared([_existing(1, "已有题目一"), _existing(2, "已有题目二")])

        async def save_whiteboard_questions(self, _context, payload):
            saved.update(payload)
            return [101, 102, 103]

    async def invoke(messages, context=None):
        system = str(messages[0].content)
        assert "出题 Agent" in system and "3 道" in system
        payload = json.loads(messages[1].content)
        assert payload["sourceText"] == "2H2 + O2 -> 2H2O"
        assert payload["existingStems"] == ["已有题目一", "已有题目二"]
        assert isinstance(messages[1], HumanMessage)
        questions = [
            {
                "questionType": 1, "difficultyLevel": 2, "stem": "反应前后元素种类是否改变？",
                "options": [{"key": "A", "content": "不变"}, {"key": "B", "content": "改变"}],
                "answer": "A", "analysis": "质量守恒", "defaultScore": 5,
            },
            {
                "questionType": 3, "difficultyLevel": 1, "stem": "2H2+O2→2H2O 属于化合反应。",
                "answer": "正确", "analysis": "多变一", "defaultScore": 5,
            },
            {
                "questionType": 4, "difficultyLevel": 3, "stem": "氢气燃烧生成什么？",
                "answer": "水", "analysis": "生成 H2O", "defaultScore": 5,
            },
            {"questionType": 1, "difficultyLevel": 2, "stem": "", "answer": "A"},
        ]
        return AIMessage(content=json.dumps({"questions": questions}, ensure_ascii=False))

    runtime = SimpleNamespace(gateway=Gateway(), _invoke_model=invoke,
                              settings=SimpleNamespace(whiteboard_question_timeout_seconds=5))
    result = await generate_whiteboard_questions(runtime, CONTEXT, REQUEST)

    assert result["generatedCount"] == 3
    assert len(result["questions"]) == 5
    assert [item["id"] for item in result["questions"][2:]] == [101, 102, 103]
    assert [item["generated"] for item in result["questions"][2:]] == [True, True, True]
    assert saved["questions"][1]["answer"] == "true"
    assert json.loads(saved["questions"][0]["optionsJson"])[0]["key"] == "A"
    assert saved["whiteboardId"] == 5 and saved["elementIds"] == ["pen-1"]


@pytest.mark.asyncio
async def test_invalid_generated_json_and_empty_bank_raise_actionable_error() -> None:
    class Gateway:
        async def prepare_whiteboard_questions(self, _context, _payload):
            return _prepared([])

        async def save_whiteboard_questions(self, _context, _payload):
            return []

    async def invoke(_messages, context=None):
        return AIMessage(content="这不是 JSON")

    runtime = SimpleNamespace(gateway=Gateway(), _invoke_model=invoke,
                              settings=SimpleNamespace(whiteboard_question_timeout_seconds=5))
    with pytest.raises(ValueError, match="暂时没有可用练习题"):
        await generate_whiteboard_questions(runtime, CONTEXT, REQUEST)


@pytest.mark.asyncio
async def test_save_failure_still_returns_generated_questions() -> None:
    class Gateway:
        async def prepare_whiteboard_questions(self, _context, _payload):
            return _prepared([])

        async def save_whiteboard_questions(self, _context, _payload):
            raise RuntimeError("question bank unavailable")

    async def invoke(_messages, context=None):
        return AIMessage(content=json.dumps({"questions": [{
            "questionType": 3,
            "difficultyLevel": 1,
            "stem": "水由氢元素和氧元素组成。",
            "answer": "true",
            "analysis": "水的组成",
        }]}, ensure_ascii=False))

    runtime = SimpleNamespace(gateway=Gateway(), _invoke_model=invoke,
                              settings=SimpleNamespace(whiteboard_question_timeout_seconds=5))
    result = await generate_whiteboard_questions(runtime, CONTEXT, REQUEST)

    assert result["generatedCount"] == 1
    assert result["questions"][0]["generated"] is True
    assert "id" not in result["questions"][0]
