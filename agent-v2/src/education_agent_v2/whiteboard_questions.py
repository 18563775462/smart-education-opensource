"""白板课堂练习 Agent。

流程：Java 重新鉴权选区 -> 按知识点读取授权题库 -> 不足 5 题时由模型围绕同一知识点补齐
-> 校验后自动写入系统题库 -> 返回教师和学生都能直接阅读的 5 道题。
"""

from __future__ import annotations

import asyncio
import json
import logging
import re
from typing import Any

from langchain_core.messages import HumanMessage, SystemMessage

from education_agent_v2.domain import WhiteboardQuestionRequest
from education_agent_v2.graph.runtime import AgentRuntime
from education_agent_v2.security.policy import RequestContext

logger = logging.getLogger(__name__)

PRACTICE_SIZE = 5
MAX_SOURCE_TEXT = 3_000
ALLOWED_TYPES = frozenset({1, 2, 3, 4, 5})
TYPE_LABELS = {
    1: "单选题",
    2: "多选题",
    3: "判断题",
    4: "填空题",
    5: "简答题",
}
_FENCED = re.compile(r"^\s*```(?:json)?\s*|\s*```\s*$", re.IGNORECASE)
_ELEMENTS = set(
    "H He Li Be B C N O F Ne Na Mg Al Si P S Cl Ar K Ca Sc Ti V Cr Mn Fe Co Ni Cu Zn "
    "Ga Ge As Se Br Kr Rb Sr Y Zr Nb Mo Tc Ru Rh Pd Ag Cd In Sn Sb Te I Xe Cs Ba La Ce "
    "Pr Nd Pm Sm Eu Gd Tb Dy Ho Er Tm Yb Lu Hf Ta W Re Os Ir Pt Au Hg Tl Pb Bi Po At Rn "
    "Fr Ra Ac Th Pa U Np Pu Am Cm Bk Cf Es Fm Md No Lr Rf Db Sg Bh Hs Mt Ds Rg Cn Nh Fl "
    "Mc Lv Ts Og".split()
)
_CHEMICAL_FORMULA = re.compile(
    r"(?<![A-Za-z])(\d+)?((?:[A-Z][a-z]?\d*|\([A-Za-z0-9]{1,30}\)\d*)+)(?![A-Za-z])"
)
_SUBSCRIPT = str.maketrans("0123456789", "₀₁₂₃₄₅₆₇₈₉")


async def generate_whiteboard_questions(
    runtime: AgentRuntime,
    context: RequestContext,
    payload: WhiteboardQuestionRequest,
) -> dict[str, Any]:
    prepared = await runtime.gateway.prepare_whiteboard_questions(
        context,
        {
            "whiteboardId": payload.whiteboard_id,
            "pageNo": payload.page_no,
            "elementIds": payload.element_ids,
        },
    )
    if not isinstance(prepared, dict):
        raise ValueError("白板出题上下文无效，请重新选择内容后重试")
    existing = [
        question for question in prepared.get("questions") or []
        if isinstance(question, dict) and str(question.get("stem") or "").strip()
    ][:PRACTICE_SIZE]
    questions: list[dict[str, Any]] = [
        {**question, "generated": False} for question in existing
    ]
    generated_count = 0

    if len(questions) < PRACTICE_SIZE:
        needed = PRACTICE_SIZE - len(questions)
        generated = await _generate_questions(runtime, context, prepared, needed, questions)
        if generated:
            saved_ids = await _save_questions(runtime, context, payload, generated)
            for index, question in enumerate(generated):
                if index < len(saved_ids):
                    question["id"] = saved_ids[index]
                question["generated"] = True
                questions.append(question)
            generated_count = len(generated)

    if not questions:
        raise ValueError("暂时没有可用练习题，请稍后重试或换一个选区")

    return {
        "capability": "question.whiteboard-practice",
        "subjectName": prepared.get("subjectName") or "当前学科",
        "gradeName": prepared.get("gradeName") or "当前年级",
        "knowledgePoints": prepared.get("knowledgePoints") or [],
        "generatedCount": generated_count,
        "questions": questions[:PRACTICE_SIZE],
    }


async def _generate_questions(
    runtime: AgentRuntime,
    context: RequestContext,
    prepared: dict[str, Any],
    needed: int,
    existing: list[dict[str, Any]],
) -> list[dict[str, Any]]:
    invoke = getattr(runtime, "_invoke_model", None)
    if invoke is None:
        return []
    settings = getattr(runtime, "settings", None)
    timeout = float(getattr(settings, "whiteboard_question_timeout_seconds", 120))
    knowledge_points = [
        str(item.get("name")).strip()
        for item in prepared.get("knowledgePoints") or []
        if isinstance(item, dict) and str(item.get("name") or "").strip()
    ]
    payload = {
        "subject": prepared.get("subjectName") or "当前学科",
        "grade": prepared.get("gradeName") or "当前年级",
        "knowledgePoints": knowledge_points,
        "sourceText": str(prepared.get("sourceText") or "")[:MAX_SOURCE_TEXT],
        "existingStems": [str(item.get("stem") or "")[:200] for item in existing],
        "count": needed,
    }
    scope = (
        f"所有题目必须直接考查给定知识点（{'、'.join(knowledge_points)}），"
        "不得出与这些知识点无关的题；"
        if knowledge_points
        else "所有题目必须直接考查选区内容所对应的知识点，不得出与选区无关的题；"
    )
    messages = [
        SystemMessage(content=(
            "你是白板课堂练习出题 Agent。只依据选区内容和给定知识点出当堂练习题，"
            "不得引用外部资料，不得出现学校、教师、学生姓名或其他个人信息。"
            + scope +
            f"本次只出 {needed} 道题，题型优先单选题、判断题、填空题。题干要简短，"
            "学生能独立作答；每题只考查一个知识点。\n"
            "单选题/多选题必须给出 2 到 4 个选项，answer 为选项 key；多选题 answer 为 JSON 数组，"
            "例如 [\"A\",\"C\"]；判断题 answer 只能是 \"true\" 或 \"false\"；"
            "填空题和简答题给出参考答案。\n"
            "化学式必须使用官方写法：H₂、O₂、H₂O、H₂SO₄、Ca(OH)₂；禁止写成 H2、O2、H2O。"
            "离子写作 Ca²⁺、SO₄²⁻，反应箭头用 → 或 ⇌。\n"
            "只输出 JSON：{\"questions\":[{\"questionType\":1,\"difficultyLevel\":2,"
            "\"stem\":\"题干\",\"options\":[{\"key\":\"A\",\"content\":\"选项\"}],"
            "\"answer\":\"A\",\"analysis\":\"解析\",\"defaultScore\":5}]}。"
            "不要输出 Markdown 代码块。"
        )),
        HumanMessage(content=json.dumps(payload, ensure_ascii=False)),
    ]
    try:
        response = await asyncio.wait_for(invoke(messages, context=context), timeout)
    except Exception as exc:  # noqa: BLE001 - 出题失败时保留题库已有题目
        logger.warning("Whiteboard question agent failed (cause=%s)", type(exc).__name__)
        return []
    parsed = _parse_json_object(str(getattr(response, "content", "")))
    if parsed is None:
        logger.warning("Whiteboard question agent returned invalid JSON")
        return []
    raw_questions = parsed.get("questions")
    if not isinstance(raw_questions, list):
        return []
    chemistry = "化学" in f"{prepared.get('subjectName') or ''}"
    seen = {_stem_key(str(item.get("stem") or "")) for item in existing}
    result: list[dict[str, Any]] = []
    for item in raw_questions:
        question = _normalize_question(item, chemistry)
        if question is None:
            continue
        key = _stem_key(question["stem"])
        if key in seen:
            continue
        seen.add(key)
        result.append(question)
        if len(result) >= needed:
            break
    return result


async def _save_questions(
    runtime: AgentRuntime,
    context: RequestContext,
    payload: WhiteboardQuestionRequest,
    questions: list[dict[str, Any]],
) -> list[int]:
    save = getattr(runtime.gateway, "save_whiteboard_questions", None)
    if save is None:
        return []
    request = {
        "whiteboardId": payload.whiteboard_id,
        "pageNo": payload.page_no,
        "elementIds": payload.element_ids,
        "questions": [
            {
                "questionType": question["questionType"],
                "difficultyLevel": question["difficultyLevel"],
                "stem": question["stem"],
                "optionsJson": json.dumps(question["options"], ensure_ascii=False)
                if question["options"] else None,
                "answer": question["answer"],
                "analysis": question["analysis"],
                "defaultScore": question["defaultScore"],
            }
            for question in questions
        ],
    }
    try:
        return await save(context, request)
    except Exception as exc:  # noqa: BLE001 - 保存失败仍返回本次题目供课堂使用
        logger.warning("Whiteboard question save failed (cause=%s)", type(exc).__name__)
        return []


def _normalize_question(value: Any, chemistry: bool = False) -> dict[str, Any] | None:
    if not isinstance(value, dict):
        return None
    try:
        question_type = int(value.get("questionType") or 1)
        difficulty = int(value.get("difficultyLevel") or 2)
        default_score = float(value.get("defaultScore") or 5)
    except (TypeError, ValueError):
        return None
    if question_type not in ALLOWED_TYPES or difficulty not in (1, 2, 3):
        return None
    stem = _official_notation(str(value.get("stem") or "").strip(), chemistry)
    answer = _official_notation(str(value.get("answer") or "").strip(), chemistry)
    if not stem or not answer:
        return None
    options = _normalize_options(value.get("options"), chemistry)
    if question_type in (1, 2):
        keys = {item["key"] for item in options}
        if len(options) < 2 or not keys:
            return None
        if question_type == 1:
            answer = answer.upper()
            if answer not in keys:
                return None
        else:
            selected = _answer_keys(answer, keys)
            if not selected:
                return None
            answer = json.dumps(selected, ensure_ascii=False)
    elif question_type == 3:
        answer = answer.lower()
        if answer in {"正确", "对", "√", "true"}:
            answer = "true"
        elif answer in {"错误", "错", "×", "false"}:
            answer = "false"
        else:
            return None
    return {
        "questionType": question_type,
        "difficultyLevel": difficulty,
        "stem": stem[:20_000],
        "options": options if question_type in (1, 2) else [],
        "answer": answer[:10_000],
        "analysis": _official_notation(
            str(value.get("analysis") or "").strip(), chemistry,
        )[:20_000],
        "defaultScore": max(0.5, min(20.0, default_score)),
    }


def _official_notation(value: str, chemistry: bool) -> str:
    """化学式按官方写法回显：H2 → H₂、Ca(OH)2 → Ca(OH)₂。"""
    if not chemistry or not value:
        return value

    def replace(match: re.Match) -> str:
        coefficient = match.group(1) or ""
        formula = _format_formula(match.group(2))
        return f"{coefficient}{formula}" if formula else match.group(0)

    text = _CHEMICAL_FORMULA.sub(replace, value)
    return re.sub(
        r"<=>|<->|->|=>",
        lambda match: "⇌" if match.group() == "<=>" else (
            "↔" if match.group() == "<->" else "→"
        ),
        text,
    )


def _format_formula(formula: str) -> str | None:
    symbols = re.findall(r"[A-Z][a-z]?", formula)
    if not symbols or any(symbol not in _ELEMENTS for symbol in symbols):
        return None
    output: list[str] = []
    index = 0
    while index < len(formula):
        character = formula[index]
        if character in "()":
            output.append(character)
            index += 1
            continue
        top_level_digits = re.match(r"\d+", formula[index:])
        if top_level_digits is not None:
            output.append(top_level_digits.group().translate(_SUBSCRIPT))
            index += len(top_level_digits.group())
            continue
        element = re.match(r"[A-Z][a-z]?", formula[index:])
        if element is None:
            return None
        output.append(element.group())
        index += len(element.group())
        digits = re.match(r"\d+", formula[index:])
        if digits is not None:
            output.append(digits.group().translate(_SUBSCRIPT))
            index += len(digits.group())
    return "".join(output)


def _normalize_options(value: Any, chemistry: bool = False) -> list[dict[str, str]]:
    if not isinstance(value, list):
        return []
    options: list[dict[str, str]] = []
    keys: set[str] = set()
    for index, item in enumerate(value[:4]):
        if isinstance(item, dict):
            key = str(item.get("key") or "").strip().upper()
            content = str(item.get("content") or "").strip()
        else:
            key = chr(ord("A") + index)
            content = str(item or "").strip()
        if not content:
            continue
        key = key or chr(ord("A") + index)
        if key in keys:
            continue
        keys.add(key)
        options.append({
            "key": key[:2],
            "content": _official_notation(content, chemistry)[:2_000],
        })
    return options


def _answer_keys(value: str, keys: set[str]) -> list[str]:
    text = value.strip()
    if text.startswith("["):
        try:
            parsed = json.loads(text)
            if isinstance(parsed, list):
                candidates = [str(item).strip().upper() for item in parsed]
                return [item for item in candidates if item in keys]
        except (TypeError, ValueError):
            return []
    candidates = [item.strip().upper() for item in re.split(r"[,，\s]+", text) if item.strip()]
    return [item for item in candidates if item in keys]


def _parse_json_object(content: str) -> dict[str, Any] | None:
    text = _FENCED.sub("", content.strip())
    start, end = text.find("{"), text.rfind("}")
    if start < 0 or end <= start:
        return None
    try:
        value = json.loads(text[start:end + 1])
    except (TypeError, ValueError):
        return None
    return value if isinstance(value, dict) else None


def _stem_key(value: str) -> str:
    return re.sub(r"[\s，。；：、？！,.!?;:]+", "", value).lower()
