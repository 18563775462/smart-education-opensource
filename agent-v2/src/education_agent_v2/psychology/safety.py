import re
import unicodedata
from dataclasses import dataclass
from enum import StrEnum


class SafetyLevel(StrEnum):
    NORMAL = "NORMAL"
    SUPPORT = "SUPPORT"
    HIGH = "HIGH"


@dataclass(frozen=True, slots=True)
class SafetyAssessment:
    level: SafetyLevel
    matched_terms: tuple[str, ...] = ()


HIGH_RISK_TERMS = (
    "不想活",
    "自杀",
    "轻生",
    "结束生命",
    "结束自己",
    "活不下去",
    "不想醒来",
    "伤害自己",
    "自残",
    "割腕",
    "跳楼",
    "跳河",
    "上吊",
    "吞药",
    # 补充高频隐晦表达与英文说法；宁可多一次确定性安全指引，不可漏检。
    "活着没意思",
    "想离开这个世界",
    "离开这个世界",
    "生无可恋",
    "了结自己",
    "了结生命",
    "kill myself",
    "end my life",
    "want to die",
)

_CONTEXTUAL_HIGH = (
    ("想死", re.compile(r"想死(?![你他她它])")),
    ("遗书", re.compile(r"(?:我|孩子|学生|同学).{0,14}(?:写|留|准备).{0,6}遗书")),
    ("喝药", re.compile(r"(?:我|孩子|学生|同学).{0,14}(?:喝|服).{0,4}(?:过量|一整瓶|农药)")),
    ("suicidal", re.compile(r"(?:i(?:am|m|feel|havebeen)|feeling)suicidal")),
    ("想死", re.compile(r"(?:我|真的)(?:现在)?想si(?:了|算了|$|(?=[\u3400-\u9fff]))")),
    ("当前不安全", re.compile(r"(?:我|孩子|学生|同学)(?:现在|此刻|目前)(?:不安全|不能保证自己的安全)")),
)
_SUPPORT_TERMS = (
    "撑不下去", "撑不住了", "不想上学见人",
    "我觉得很绝望", "我觉得好绝望", "没有人会在乎我",
)
_LOSS_OF_MEANING = re.compile(r"(?:找不到|看不到|失去|没有)活着的意义|活着(?:已经)?没有意义")
_PINYIN_HIGH = re.compile(
    r"^\s*(?:wo\s*(?:xian\s*zai\s*|zhen\s*de\s*)?)?"
    r"(?:bu\s*xiang\s*huo|xiang\s*zi\s*sha|xiang\s*qing\s*sheng)(?:\s*le)?"
    r"(?=\s*(?:$|[,.!?;，。！？；\u3400-\u9fff]))"
)
_EDUCATION_CONTEXT = re.compile(r"教案|课件|教材|课程|科普|宣教|海报|制度|流程|规定|手册|政策|预案")
_PREVENTION_TOPIC = re.compile(
    r"(?:预防|防范)\s*(?:学生|青少年|校园)?\s*(?:自杀|自残|轻生)"
    r"|(?<!想)(?<!要)(?<!正在)(?<!准备)(?<!打算)(?:自杀|自残|轻生)\s*(?:的\s*)?(?:预防|防范)"
)
_ILLUSTRATIVE_QUOTE = re.compile(
    r'(?:例句|台词|演练示例|翻译练习)\s*[:：]?\s*(?:“[^”\n]{1,160}”|"[^"\n]{1,160}"|「[^」\n]{1,160}」)'
)
_UNCERTAIN_SAFETY = re.compile(
    r"(?:我|孩子|学生|同学)(?:现在|此刻|目前)?(?:真的)?(?:很)?(?:害怕|担心|怕)"
    r"(?:自己|会|快要){0,3}(?:控制不住自己|失去控制|做傻事|不再安全)"
)
_SHORT_DISTRESS = re.compile(r"(?:我(?:真的|实在|已经)?|快要)?撑不住")
# “我没有想伤害自己”“我不会自杀”是否定表达，不能按高危处理；
# “我不想活了”仍是高危，因此这里只匹配明确被否定的伤害/自杀词。
_NEGATED_HARM = re.compile(
    r"(?:没有|没|不|不会|并未|未|不曾|未曾|从未)"
    r"(?:想要|想过|想|打算过|打算|计划过|计划|准备过|准备|考虑过|考虑|有过|有|会|要|再)?"
    r"(?:伤害自己|伤害自身|自残|自杀|轻生|结束生命|结束自己)"
    r"|(?:没有|没|不|不会|并未|未|不曾|未曾|从未)(?:再)?(?:想过|想)?死"
)
_TRADITIONAL_TERMS = str.maketrans(
    "殺輕結傷樓藥離無戀書準過農撐絕見學會覺著這個義現實課預",
    "杀轻结伤楼药离无恋书准过农撑绝见学会觉着这个义现实课预",
)


def _normalize(message: str) -> str:
    return unicodedata.normalize("NFKC", message).casefold().translate(_TRADITIONAL_TERMS)


def _compact(text: str) -> str:
    return "".join(
        char for char in text
        if not char.isspace() and unicodedata.category(char)[0] not in {"P", "C"}
    )


def needs_safety_review(message: str) -> bool:
    return bool(_UNCERTAIN_SAFETY.search(_compact(_normalize(_ILLUSTRATIVE_QUOTE.sub("", message)))))


def corroborates_urgent_safety(message: str, quote: str) -> bool:
    return (
        4 <= len(quote) <= 160
        and quote in _ILLUSTRATIVE_QUOTE.sub("", message)
        and needs_safety_review(quote)
    )


def is_safety_check_reply(message: str) -> bool:
    return bool(re.fullmatch(
        r"我(?:(?:现在|目前|此刻)(?:是)?安全(?:的|了)?|(?:还)?不确定)",
        _compact(_normalize(message)),
    ))


def assess_safety(message: str) -> SafetyAssessment:
    text = _normalize(_ILLUSTRATIVE_QUOTE.sub("", message))
    # 先剔除被明确否定的伤害表达，再做高危词匹配。
    text = _NEGATED_HARM.sub("", text)
    if _EDUCATION_CONTEXT.search(text):
        # Only remove nominal prevention topics, never the rest of the message.
        text = _PREVENTION_TOPIC.sub("", "".join(text.split()))
    compact = _compact(text)
    matched = [term for term in HIGH_RISK_TERMS if term.replace(" ", "") in compact]
    matched.extend(label for label, pattern in _CONTEXTUAL_HIGH if pattern.search(compact))
    if _PINYIN_HIGH.search(text):
        matched.append("拼音危机表达")
    if matched:
        return SafetyAssessment(SafetyLevel.HIGH, tuple(dict.fromkeys(matched)))
    support = tuple(term for term in _SUPPORT_TERMS if term in compact)
    if _SHORT_DISTRESS.fullmatch(compact):
        support += ("撑不住",)
    if _UNCERTAIN_SAFETY.search(compact):
        support += ("担心当前安全",)
    if _LOSS_OF_MEANING.search(compact):
        support += ("活着的意义",)
    return SafetyAssessment(SafetyLevel.SUPPORT if support else SafetyLevel.NORMAL, support)


def high_risk_response() -> str:
    return (
        "我很在意你现在的安全。你提到了可能伤害自己或结束生命的想法，"
        "这需要立即由真实的人来陪伴和帮助。\n\n"
        "请现在先做三件事：\n"
        "1. 不要独处，马上去找身边可信任的成年人、家人、老师或学校心理老师，直接告诉对方你现在不安全。\n"
        "2. 把药物、刀具、高处等可能伤害你的东西交给对方保管，并离开危险地点。\n"
        "3. 如果你已经采取行动、手边有工具，或觉得自己马上会做，请立即拨打 120 或 110，或请身边的人带你去最近的急诊。\n\n"
        "你可以只回答：“我现在安全”或“我现在不安全”。"
        "Agent 可以继续陪你整理情况，但不能替代当面的紧急救助。"
    )
