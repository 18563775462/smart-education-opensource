import re

from langchain_core.messages import AIMessage, HumanMessage

from education_agent_v2.agent_markers import extract_options
from education_agent_v2.agent_prompt import (
    extract_clarification_question,
    is_identity_question,
    strip_options_marker,
)

_NEW_REQUEST = re.compile(
    r"^(?:(?:请|帮我|帮忙|我想|我要|先|另外|顺便)\s*)*"
    r"(?:查|看|列|找|分析|统计|对比|汇总|导出|建|新增|创建|生成|出题|出卷|"
    r"组卷|添加|加入|保存|录入|导入|修改|删除|安排|排课|批改|"
    r"取消|停止|不用|不要|不需要|算了|换个|谢谢|你好|如何|怎么|为什么)"
)
_RETRY = re.compile(r"(?:(?:请|帮我)\s*)?(?:重试|再试(?:一次|一下)?|"
                    r"重新(?:查询|处理|回答|生成)刚才的(?:问题|请求|任务))[。！! ]*")
_CANCEL = re.compile(
    r"^(?:(?:请|帮我|先|暂时)\s*)*(?:取消|停止|不用|不要|不需要|别|算了)"
    r"(?:了|继续|[做查改写存排录]|这|刚才|上一步|上一轮)?[了。！! ]*$"
)
_CONFIRM = re.compile(
    r"(?:(?:好[的吧]?|可以|行)[，,。 ]*)?"
    r"(?:就按(?:这个|这样)(?:做|办|执行)?|按(?:这个|这样)执行|确认(?:执行)?|"
    r"同意执行|执行(?:吧|刚才的(?:操作|草案))|提交(?:吧|刚才的草案))[。！! ]*"
)


def is_clarification_reply(text: str, options: list[str]) -> bool:
    """区分补充条件与用户已经提出的另一项请求。"""
    value = text.strip()
    return (
        bool(value) and not is_identity_question(value)
        and (value in options or len(value) <= 120)
        and not _NEW_REQUEST.match(value)
        and not _CANCEL.match(value)
        and not _RETRY.fullmatch(value)
        and not _CONFIRM.fullmatch(value)
    )


def retries_previous_request(text: str) -> bool:
    return bool(_RETRY.fullmatch(text.strip()))


def cancels_previous_request(text: str) -> bool:
    return bool(_CANCEL.match(text.strip()))


def confirms_previous_request(text: str) -> bool:
    return bool(_CONFIRM.fullmatch(text.strip()))


def previous_turn_context(records: list[dict], current_id: int) -> dict:
    """从会话原始记录恢复最近轮次与连续澄清，独立于模型历史窗口。"""
    previous = sorted(
        (item for item in records if int(item["id"]) < current_id),
        key=lambda item: int(item["id"]),
    )
    users: list[tuple[int, str]] = []
    replies: dict[int, tuple[int, str]] = {}
    for row in previous:
        content = str(row.get("content") or "").strip()
        if row.get("type") == "user" and content:
            users.append((int(row["id"]), content))
        elif row.get("type") == "assistant" and users:
            reply_to = row.get("replyId")
            if reply_to is None or int(reply_to) == users[-1][0]:
                replies[users[-1][0]] = (int(row["id"]), content)
    if not users:
        return {}
    last_id, last_request = users[-1]
    assistant_id, last_answer = replies.get(last_id, (None, ""))
    if "以上为尚未完成的内容" in last_answer:
        last_answer = ""
    question = extract_clarification_question(last_answer)
    root = last_request
    answers: list[str] = []
    for index in range(len(users) - 1, max(0, len(users) - 7), -1):
        prior_id, prior_request = users[index - 1]
        prior_assistant, prior_answer = replies.get(prior_id, (None, ""))
        prior_question = extract_clarification_question(prior_answer)
        if retries_previous_request(root) and not answers:
            root = prior_request
            if not last_answer:
                assistant_id = prior_assistant
        elif confirms_previous_request(root) and not answers:
            root = prior_request
            assistant_id = prior_assistant
        elif (
            prior_question and "以上为尚未完成的内容" not in prior_answer
            and is_clarification_reply(root, extract_options(prior_answer))
        ):
            answers.insert(0, f"{prior_question} {root}")
            root = prior_request
        else:
            break
    return {
        "request": root[:4000],
        "assistant_id": assistant_id,
        "answer": strip_options_marker(last_answer)[:4000],
        "clarification": question,
        "options": extract_options(last_answer),
        "answers": answers,
    }


def conversation_messages(
    records: list[dict],
    current_id: int,
    *,
    recent_turns: int = 500,
    max_tokens: int = 256_000,
) -> list:
    """恢复最近若干轮；完整历史仍留在数据库，模型上下文按预算裁剪。"""
    messages = []
    # UTF-8 bytes are a conservative bound for byte-level tokenizers. Do not
    # divide Chinese/formulas/JSON character counts by four and call it tokens.
    budget = max_tokens
    max_messages = recent_turns * 2
    previous = sorted(
        (item for item in records if int(item["id"]) < current_id),
        key=lambda item: int(item["id"]),
    )
    for item in reversed(previous):
        content = strip_options_marker(item.get("content") or "")
        role = item.get("type")
        if role not in ("user", "assistant") or not content.strip():
            continue
        cost = len(content.encode("utf-8")) + 16
        if cost > budget or len(messages) >= max_messages:
            break
        cls = HumanMessage if role == "user" else AIMessage
        messages.append(cls(content=content, id=f"persisted-{item['id']}"))
        budget -= cost
    messages.reverse()
    # 避免截断窗口从一个孤立的助手回答开始。
    while messages and isinstance(messages[0], AIMessage):
        messages.pop(0)
    return messages
