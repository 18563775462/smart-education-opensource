"""Durable references from generated questions to question-bank drafts."""

import json
import re
from collections.abc import Awaitable, Callable
from decimal import Decimal
from typing import Literal

import httpx
from langchain_core.messages import AIMessage, HumanMessage, SystemMessage
from pydantic import BaseModel, Field, ValidationError, field_validator, model_validator

from education_agent_v2.agent_markers import build_answer_with_options, is_developer_record
from education_agent_v2.domain import DraftContext, Identity
from education_agent_v2.gateway.yudao import YudaoGatewayError
from education_agent_v2.models.router import ModelRoutingError
from education_agent_v2.security.policy import PolicyViolation, RequestContext
from education_agent_v2.tools.gateway import EducationToolGateway, ToolUnavailableError
from education_agent_v2.turn_work import ModelBudgetExhausted

_GENERATE = re.compile(
    r"^(?:请|麻烦|帮我|给我|能否|可以|能不能|再|重新|给我再|直接|先)*"
    r"(?:出|生成|编(?:写|制)?|设计|来|给)(?:一|两|二|三|四|五|[1-9]\d?)?[个道]?"
    r"[^。！？；\n]{0,55}?(?:题目|试题|练习题|[数学语文英语物理化学生物历史地理政治计算应用选择填空判断简答]题)"
    r"|^(?:请|帮我|给我|再)*(?:出|生成|编|设计|来)[一两二三四五六七八九十0-9]*[道个]?题[。！？!? ]*$"
)
_SAVE = re.compile(
    r"(?:加入|添加|加到|放进|放到|存入|存进|保存|收录|录入|导入|整理到|写入|入库)"
)
_ORDINAL = re.compile(r"第([一二两三四五六七八九十]|[1-9]\d?)[道个]题?")
_BANK_OPTION = re.compile(r"加入题库「.+」（选项\d+）")
_REFERENCE = re.compile(
    r"这题|这(?:[几些一二两三四五六七八九十]|\d+)?道题|这[些几]题"
    r"|上一道|上一轮的题|上面的题|刚(?:才|生成)的题"
)
_TOOL_ERRORS = (ToolUnavailableError, YudaoGatewayError, httpx.HTTPError)
_PROPOSE = "education_propose_questions_batch_save"
_RETRY = "继续加入题库"
_IMPLICIT_SAVE = re.compile(
    r"^(?:把)?(?:刚才的题|这道题|这题|它)?"
    r"(?:加入|加到|添加到|放到|放进|保存到|存入|录入)(?:到)?题库"
    r"(?:[「“\"][^」”\"]+[」”\"])?[。！! ]*$"
)
_SAVE_REFERENCED = re.compile(r"(?:存|放|加|写|录)进(?:去)?[。！! ]*$")
_CREATE_BANK = re.compile(r"(?:新建|创建|建立)[「“\"]([^」”\"]+)[」”\"]题库")
_REVISE = re.compile(r"^(?:请|帮我|再)?(?:换成|改成|改为)(?:.*)(?:题|题型|题类型)[。！! ]*$")
_MORE = re.compile(r"^(?:请|帮我)?再(?:来|出|生成)(?:[一两二三四五六七八九十0-9]+[个道]?)?题[。！! ]*$")
_INLINE_QUESTION = re.compile(r"(?:题干|题目|答案)\s*[:：]|[\n。]\s*[1１][.、．]")
_FIXTURE_NAME = re.compile(r"^\[[^\]]{0,24}(?:测试|联调|回归)[^\]]*\]")


class QuestionOption(BaseModel):
    key: str = Field(pattern=r"^[A-H]$")
    content: str = Field(min_length=1, max_length=500)


class GeneratedQuestion(BaseModel):
    model_config = {"str_strip_whitespace": True}

    stem: str = Field(min_length=1, max_length=3000)
    answer: str = Field(min_length=1, max_length=1000)
    analysis: str = Field(default="", max_length=2000)
    questionType: Literal[1, 2, 3, 4, 5, 6, 7] = 5
    difficultyLevel: Literal[1, 2, 3] = 2
    defaultScore: Decimal = Field(default=Decimal("1"), ge=0.01, le=1000, decimal_places=2)
    options: list[QuestionOption] = Field(default_factory=list, max_length=8)

    @model_validator(mode="after")
    def check_answer(self):
        keys = {option.key for option in self.options}
        if self.questionType in (1, 2):
            answers = [self.answer] if self.questionType == 1 else self.answer.split(",")
            if len(keys) != len(self.options) or len(keys) < 2 or not set(answers) <= keys:
                raise ValueError("选项和答案不一致")
        elif self.questionType == 3 and self.answer not in ("true", "false"):
            raise ValueError("判断题答案需要 true 或 false")
        return self

    def draft(self, knowledge_ids: list[int]) -> dict:
        result = self.model_dump(exclude={"options"})
        result["defaultScore"] = float(self.defaultScore)
        if self.options:
            result["optionsJson"] = json.dumps(
                [option.model_dump() for option in self.options], ensure_ascii=False,
            )
        if self.questionType == 2:
            result["answer"] = json.dumps(self.answer.split(","))
        return {**result, "knowledgePointIds": knowledge_ids, "status": 0, "sourceType": 4}


class GeneratedQuestions(BaseModel):
    model_config = {"str_strip_whitespace": True}

    subject: str = Field(min_length=1, max_length=60)
    grade: str = Field(min_length=1, max_length=60)
    knowledgePoint: str = Field(min_length=1, max_length=100)
    questions: list[GeneratedQuestion] = Field(min_length=1, max_length=10)

    @field_validator("subject", "grade", "knowledgePoint")
    @classmethod
    def single_line(cls, text: str) -> str:
        if "\n" in text or "<" in text:
            raise ValueError("分类名称应为单行文本")
        return text

    def render(self) -> str:
        lines = [f"**{self.grade} · {self.subject} · {self.knowledgePoint}**"]
        for index, question in enumerate(self.questions, 1):
            title = f"第 {index} 题" if len(self.questions) > 1 else "题目"
            parts = [f"**{title}**\n\n{question.stem}"]
            if question.options:
                parts.append("\n\n".join(
                    f"{option.key}. {option.content}" for option in question.options
                ))
            parts.append(f"**答案**\n\n{question.answer}")
            if question.analysis:
                parts.append(f"**解析**\n\n{question.analysis}")
            lines.extend(parts)
        return "\n\n".join(lines)


def is_question_generation(text: str) -> bool:
    return bool(
        _GENERATE.search(text)
        and not any(word in text for word in ("题库", "试卷", "组卷", "解答", "批改"))
    )


def _metadata(record: dict) -> dict:
    value = record.get("questionContext")
    try:
        value = json.loads(value) if isinstance(value, str) else value
    except ValueError:
        return {}
    return value if isinstance(value, dict) else {}


def question_reference(records: list[dict], current_id: int, text: str) -> dict:
    """Read artifact metadata before the model history is trimmed or summarized."""
    text = text.strip()
    normalized = re.sub(r"^(?:(?:请|帮我|麻烦)[，, ]*)+", "", text)
    if normalized.startswith(("怎么", "如何", "为什么", "介绍", "不要", "别", "不需要", "取消")):
        return {}
    match = _ORDINAL.search(text)
    revision = bool(_REVISE.fullmatch(normalized) or _MORE.fullmatch(normalized))
    if _INLINE_QUESTION.search(text):
        return {}
    implicit = _IMPLICIT_SAVE.fullmatch(normalized)
    explicit = match or _REFERENCE.search(text)
    if not (
        revision or implicit or text == _RETRY or _BANK_OPTION.fullmatch(text)
        or (explicit and (_SAVE.search(text) or _SAVE_REFERENCED.search(text)))
        or (_CREATE_BANK.search(text) and _SAVE.search(text))
    ):
        return {}
    previous = sorted(
        (row for row in records if int(row["id"]) < current_id and row.get("content")),
        key=lambda row: int(row["id"]),
    )
    assistants = [row for row in previous if row.get("type") == "assistant"]
    user_messages = {int(row["id"]): row["content"] for row in previous if row.get("type") == "user"}
    legacy = next(
        (row for row in reversed(assistants)
         if not row.get("questionContext")
         and row.get("replyId")
         and (
             is_question_generation(str(user_messages.get(int(row["replyId"]), "")))
             or _REVISE.fullmatch(str(user_messages.get(int(row["replyId"]), "")))
         )
         and "以上为尚未完成的内容" not in row["content"]
         and re.search(r"答案|题干", str(row["content"]))),
        None,
    )
    generated = {
        int(row["id"]): data["generated"]
        for row in assistants
        if isinstance((data := _metadata(row)).get("generated"), dict)
    }
    if revision:
        return {"revise": next(reversed(generated.values()))} if generated else {}
    if text == _RETRY or _BANK_OPTION.fullmatch(text):
        last_operation = next(
            (metadata for row in reversed(assistants)
             if ("pending" in (metadata := _metadata(row)) or "completed" in metadata)),
            {},
        )
        pending = last_operation.get("pending") or {}
        choices = pending.get("banks") or {}
        source_id = pending.get("sourceMessageId")
        original = generated.get(source_id) or pending.get("legacyGenerated")
        if original and (text == _RETRY or text in choices):
            return {
                "sourceMessageId": source_id, "generated": original,
                "questionIndex": pending.get("questionIndex"), "bankId": choices.get(text),
                "originalRequest": pending.get("originalRequest"),
                "legacy": bool(pending.get("legacyGenerated")),
            }
        if _BANK_OPTION.fullmatch(text):
            return {"staleChoice": True}
    if not generated:
        if not legacy:
            return {"missingQuestion": True} if implicit else {}
    if legacy and (not generated or not match and int(legacy["id"]) > next(reversed(generated))):
        return {
            "sourceMessageId": int(legacy["id"]), "legacyText": str(legacy["content"])[:12000],
            "questionIndex": _ordinal(match[1]) - 1 if match else None,
        }
    if not generated:
        return {"missingQuestion": True}
    source_id = next(reversed(generated))
    index = None
    if match:
        order = _ordinal(match[1])
        if len(generated[source_id].get("questions", [])) == 1 and order <= len(generated):
            source_id = list(generated)[order - 1]
        else:
            index = order - 1
    return {"sourceMessageId": source_id, "generated": generated[source_id], "questionIndex": index}


def _ordinal(value: str) -> int:
    return int(value) if value.isdigit() else "一二三四五六七八九十".index(value.replace("两", "二")) + 1


def _generated_response(response: AIMessage) -> GeneratedQuestions:
    content = str(response.content)
    return GeneratedQuestions.model_validate_json(content[content.find("{"):content.rfind("}") + 1])


def _rows(data: object) -> list[dict]:
    if isinstance(data, dict):
        data = data.get("list")
    return [row for row in data if isinstance(row, dict)] if isinstance(data, list) else []


def _is_fixture(value: str) -> bool:
    return bool(_FIXTURE_NAME.match(value) or is_developer_record(value))


class QuestionWorkflow:
    def __init__(
        self, gateway: EducationToolGateway, context: RequestContext, identity: Identity,
        draft: DraftContext, invoke_model: Callable[..., Awaitable[AIMessage]],
    ) -> None:
        self.gateway = gateway
        self.context = context
        self.identity = identity
        self.draft = draft
        self.invoke_model = invoke_model

    async def _tool(self, code: str, args: dict, *, propose: bool = False):
        result = await self.gateway.invoke(
            self.context, self.identity, code, args,
            draft_context=self.draft if propose else None, audit_context=self.draft,
        )
        return result.get("data")

    async def _default_scope(self, preferred: str) -> tuple[str, str, str] | None:
        points = _rows(await self._tool("education_query_knowledge_points", {"status": 0}))
        candidates = [
            row for row in points if all(row.get(key) for key in ("subjectName", "gradeName", "name"))
            and not any(_is_fixture(row[key]) for key in ("subjectName", "name"))
        ]
        available = [row for row in candidates if not _is_fixture(row["gradeName"])]
        if not available and candidates and self.identity.user_id:
            # A teacher's own bank is an explicit choice of scope even if its grade
            # name is marked for testing. Do not select another user's test data.
            banks = _rows(await self._tool("education_query_question_banks", {
                "bankType": 2, "status": 0, "pageSize": 200,
            }))
            own_scopes = {
                (row.get("subjectId"), row.get("gradeId")) for row in banks
                if row.get("editable") is True and row.get("ownerUserId") == self.identity.user_id
                and row.get("name") and not _is_fixture(row["name"])
            }
            available = [
                row for row in candidates if (row.get("subjectId"), row.get("gradeId")) in own_scopes
            ]
        if available:
            point = next((row for row in available if row["subjectName"] == preferred), available[0])
            return point["subjectName"], point["gradeName"], point["name"]
        return None

    async def generate(self, request: str, previous: dict | None = None) -> tuple[str, dict]:
        preferred = self.identity.subject_names[0] if len(self.identity.subject_names) == 1 else "数学"
        scope = None
        # For an underspecified request, start from a real point when the school has one.
        if re.fullmatch(
            r"(?:请|帮我|给我)*(?:出|生成|编|设计|来)"
            r"(?:[一两二三四五六七八九十0-9]+[个道]?)?(?:题目|题|练习题)[。！？!? ]*",
            request,
        ):
            try:
                scope = await self._default_scope(preferred)
            except (PolicyViolation, *_TOOL_ERRORS):
                pass
        scope_instruction = f"必须使用学校现有分类的原名：{'、'.join(scope)}。" if scope else ""
        messages = [
            SystemMessage(content=(
                "根据用户要求直接出题，缺省数量为1，最多10道。核算题干、答案与解析是否一致。"
                f"学科未指定时默认{preferred}，年级未指定且无学校分类时默认七年级，题型未指定时用简答。"
                f"{scope_instruction}仅输出一个 JSON 对象，字段 subject、grade、knowledgePoint、questions。"
                "questions 每项包含 stem、answer、analysis、questionType、difficultyLevel、defaultScore、options。"
                "题型数字 1单选 2多选 3判断 4填空 5简答 6计算 7综合。选项使用 key、content，"
                "多选答案用英文逗号分隔选项字母，判断题用 true 或 false，其他题 options 为空数组。"
            )),
            HumanMessage(content=(
                f"上一轮题目数据：{json.dumps(previous, ensure_ascii=False)}\n"
                f"按用户要求修改题目或继续出同类新题，保留其余分类。\n用户要求：{request}"
                if previous else request
            )),
        ]
        for attempt in range(2):
            async def generate_question():
                return await self.invoke_model(messages, context=self.context)

            try:
                work = self.context.turn_work
                response = (
                    await work.decision(f"question:generate:{attempt}", generate_question)
                    if work else await generate_question()
                )
                generated = _generated_response(response)
                count = re.search(r"([一二两三四五六七八九十]|[1-9]\d?)[个道]", request)
                expected = _ordinal(count[1]) if count else len(previous["questions"]) if previous else 1
                actual_scope = (generated.subject, generated.grade, generated.knowledgePoint)
                if len(generated.questions) == min(expected, 10) and (scope is None or scope == actual_scope):
                    return generated.render(), {"generated": generated.model_dump(mode="json")}
            except ValidationError:
                pass
            except ModelBudgetExhausted:
                break
            messages.append(HumanMessage(content="请重新输出有效 JSON，并核对题目数量与用户要求一致。"))
        return "这次没能生成完整的题目，请重试。", {}

    async def save(self, reference: dict, request: str) -> tuple[str, dict]:
        if reference.get("staleChoice"):
            return "这条选库消息已经失效，本次没有录入题目。请在对应草案卡片查看状态，或重新发“加入到题库”。", {}
        if reference.get("missingQuestion"):
            return "未入库：这段会话里还没有可录入的题目。你可以先说“生成一个题目”。", {}
        legacy_text = reference.get("legacyText")
        if legacy_text:
            extracted = await self._read_legacy(legacy_text)
            if extracted is None:
                return "未入库：无法核对上一轮的完整题干和答案。原回复仍在会话里。", {}
            reference = {**reference, "generated": extracted.model_dump(mode="json"), "legacy": True}
        try:
            generated = GeneratedQuestions.model_validate(reference["generated"])
        except ValidationError:
            return "未入库：这道题的记录不完整，请重新生成后再加入题库。", {}
        index = reference.get("questionIndex")
        if index is not None and not 0 <= index < len(generated.questions):
            return "未入库：当前会话没有找到你指定的那道题。", {}
        questions = generated.questions if index is None else [generated.questions[index]]
        source_id = reference["sourceMessageId"]
        request = reference.get("originalRequest") or request
        pending = {"sourceMessageId": source_id, "questionIndex": index, "originalRequest": request}
        if reference.get("legacy"):
            pending["legacyGenerated"] = reference["generated"]
        memory = {"pending": pending}
        work = self.context.turn_work
        if work and (proposal := await work.load_step("question:proposal")):
            return await self._submit(proposal, memory)
        label = f"{generated.grade}{generated.subject}"
        try:
            points = _rows(await self._tool("education_query_knowledge_points", {
                "keyword": generated.knowledgePoint, "status": 0,
            }))
            matches = [
                row for row in points
                if (row.get("subjectName"), row.get("gradeName"), row.get("name"))
                == (generated.subject, generated.grade, generated.knowledgePoint)
                and all(row.get(key) for key in ("id", "subjectId", "gradeId"))
            ]
            if not matches:
                return (
                    f"未入库：题库没有新增题目。没有找到{label}的「{generated.knowledgePoint}」"
                    f"知识点。原题已保留在对话中，补齐分类后回复“{_RETRY}”即可接着处理。",
                    memory,
                )
            pairs = {(row["subjectId"], row["gradeId"]) for row in matches}
            if len(pairs) != 1:
                return (
                    f"未入库：{label}对应多个目录。原题已保留，核对目录后回复“{_RETRY}”。", memory,
                )
            subject_id, grade_id = next(iter(pairs))
            banks_data = await self._tool("education_query_question_banks", {
                "subjectId": subject_id, "gradeId": grade_id, "status": 0, "pageSize": 200,
            })
            banks = [
                row for row in _rows(banks_data) if row.get("editable") is True
                and row.get("id") and row.get("name") and not _is_fixture(row["name"])
            ]
            create = _CREATE_BANK.search(request)
            name = (create[1] if create else f"{label}题库")[:100]
            default = [
                row for row in banks if row["name"] == name and row.get("bankType") == 2
                and row.get("ownerUserId") == self.identity.user_id
            ]
            quoted = re.search(r"[「“\"]([^」”\"]+)[」”\"]", request)
            requested = [
                row for row in banks if row["name"] == quoted[1]
            ] if quoted else [row for row in banks if row["name"] in request]
            selected_id = reference.get("bankId")
            selected = (
                [row for row in banks if row["id"] == selected_id]
                if selected_id else requested or default
            )
            if selected_id and not selected:
                return "未入库：刚选的题库现在不可写。原题已保留，回复“继续加入题库”可重新选择。", memory
            if quoted and not (selected_id or requested or create):
                pending["originalRequest"] = _RETRY
                return (
                    f"未入库：没有找到可写的「{quoted[1]}」。原题已保留，回复“{_RETRY}”可选其他题库。",
                    memory,
                )
            complete = (
                isinstance(banks_data, dict) and banks_data.get("total") == len(_rows(banks_data))
            )
            if not create and not selected and complete and len(banks) == 1:
                selected = banks
            if len(selected) > 1 or not selected and (not complete or banks and not create):
                candidates = selected or banks
                options = {
                    f"加入题库「{row['name'][:38]}」（选项{position}）": row["id"]
                    for position, row in enumerate(candidates[:4], 1)
                }
                pending["banks"] = options
                if not options:
                    return "未入库：目前无法确定可写题库。原题已保留，请核对题库后回复“继续加入题库”。", memory
                answer = "未入库：请选择一个可写题库。\n\n" + "\n".join(
                    f"- {option}" for option in options
                )
                return build_answer_with_options(answer, list(options)), memory
            if selected:
                bank = selected[0]
                name = bank["name"]
                target = {"bankId": bank["id"]}
            else:
                target = {"bankName": name, "subjectId": subject_id, "gradeId": grade_id, "bankType": 2}
            proposal = {
                "name": name,
                "arguments": {
                    **target, "sourceMessageId": source_id,
                    "questions": [question.draft([matches[0]["id"]]) for question in questions],
                },
            }
        except PolicyViolation:
            return "未入库：当前账号缺少查询或录入题库所需的权限。原题已保留。", memory
        except _TOOL_ERRORS:
            return "未入库：这次没能查询录题所需的数据。原题已保留，回复“继续加入题库”可重试。", memory
        if work:
            proposal = await work.save_step("question:proposal", proposal)
        return await self._submit(proposal, memory)

    async def _submit(self, proposal: dict, memory: dict) -> tuple[str, dict]:
        args = proposal["arguments"]
        try:
            result = await self._tool(_PROPOSE, args, propose=True)
        except PolicyViolation:
            return "未入库：当前账号缺少录入题库的权限。原题已保留。", memory
        except _TOOL_ERRORS:
            return "暂时无法核对录题草案状态。原题已保留，请先刷新查看草案卡片。", memory
        if not isinstance(result, dict) or type(result.get("id")) is not int or result["id"] <= 0:
            return "未收到可核对的录题草案回执。原题已保留，请先刷新查看草案卡片。", memory
        status = result.get("actionStatus")
        count = len(args["questions"])
        recorded = {"completed": {"sourceMessageId": args["sourceMessageId"], "draftId": result["id"]}}
        if type(status) is int:
            if status == 1:
                return "录题正在执行，尚未收到写入回执。请稍后查看草案卡片。", recorded
            if status == 2 and type(result.get("resultId")) is int and result["resultId"] == count:
                return f"已写入「{proposal['name']}」，共 {count} 道题。", recorded
            if status == 3:
                return "未入库：这条录题草案已取消。原题仍在对话中。", memory
        if type(status) is not int or status != 0:
            return "暂时无法核对实际写入结果。请刷新草案卡片，或到题库查看记录。", recorded
        action = "新建题库并录入" if "bankId" not in args else "录入"
        return (
            f"尚未入库。「{proposal['name']}」的待确认草案已生成。请在草案卡片确认{action}这 {count} 道题。",
            recorded,
        )

    async def _read_legacy(self, text: str) -> GeneratedQuestions | None:
        async def extract():
            return await self.invoke_model([
                SystemMessage(content=(
                    "从旧版出题回复提取题目，不能补写或改写题干、答案和解析，须逐字摘录。"
                    "仅输出 JSON，字段 subject、grade、knowledgePoint、questions。"
                    "每道题字段 stem、answer、analysis、questionType。按原文顺序完整提取。"
                    "只提取非选择、非判断题。题型填 4填空、5简答、6计算或7综合。"
                )),
                HumanMessage(content=text),
            ], context=self.context)

        try:
            work = self.context.turn_work
            response = await work.decision("question:extract-history", extract) if work else await extract()
            generated = _generated_response(response)
        except (ValidationError, ModelBudgetExhausted, ModelRoutingError):
            return None
        if any(
            question.questionType not in (4, 5, 6, 7)
            or question.stem not in text or question.answer not in text
            or question.analysis and question.analysis not in text
            for question in generated.questions
        ):
            return None
        return generated
