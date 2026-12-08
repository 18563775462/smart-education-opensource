"""Agent 摘要输入的确定性脱敏，避免把可识别信息写入长期语义摘要。"""

import re


_PATTERNS = (
    (re.compile(r"(?<!\d)1[3-9]\d{9}(?!\d)"), "[手机号已脱敏]"),
    (re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"), "[邮箱已脱敏]"),
    (re.compile(r"(?<!\d)\d{17}[0-9Xx](?!\d)"), "[证件号已脱敏]"),
)

_LATIN_NAME = r"[A-Za-z][A-Za-z\-·]*(?: [A-Za-z][A-Za-z\-·]*){0,3}"
_LABELED_NAME = re.compile(
    r'(?:姓名|(?:student|guardian|teacher|real|display)Name)"?\s*(?:[:：]|是|为)\s*["“]?'
    rf"(?P<name>[\u3400-\u9fff]{{2,12}}(?:·[\u3400-\u9fff]{{1,12}})?|{_LATIN_NAME})"
    r'(?=[\s，。！？、；：,.;:)"”]|$)',
    re.IGNORECASE,
)
_SELF_INTRODUCTION = re.compile(
    r"(?:我叫|我名叫|我的名字是)\s*"
    rf"(?P<name>(?!你|他|她)[\u3400-\u9fff]{{2,4}}|{_LATIN_NAME})"
    r'(?=[\s，。！？、；,.;)"”]|$)'
)


def summary_person_names(value: str) -> set[str]:
    return {
        match["name"] for pattern in (_LABELED_NAME, _SELF_INTRODUCTION)
        for match in pattern.finditer(value)
    }


def redact_for_summary(
    value: str, max_chars: int = 80_000, *, known_names: set[str] | None = None,
) -> str:
    names = summary_person_names(value) | (known_names or set())
    text = value
    for pattern, replacement in _PATTERNS:
        text = pattern.sub(replacement, text)
    if names:
        alternatives = []
        for name in sorted(names, key=lambda item: (-len(item), item)):
            if len(name.strip()) < 2:
                continue
            literal = re.escape(name.strip())
            alternatives.append(rf"(?<![A-Za-z]){literal}(?![A-Za-z])" if name.isascii() else literal)
        if alternatives:
            text = re.sub("|".join(alternatives), "[姓名已脱敏]", text, flags=re.IGNORECASE)
    return text[:max_chars]
