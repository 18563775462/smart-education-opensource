"""飞桨 OCR 输出的统一化层。

飞桨两条产线的返回并不一样：

* 通用 OCR 只给 ``rec_texts`` 行文本与行分数，符号是 Unicode 字符、全角字符或近似字形；
* 文档解析给 ``parsing_res_list`` 版面块和 Markdown，公式是 LaTeX，常带 ``$``/``$$``
  定界符、``\\tag``、``\\boldsymbol``、``\\mathrm`` 等排版命令，箭头还可能紧贴元素符号。

本模块把两类结果归一为同一份白板契约：

* ``recognizedText``：保留阅读顺序的纯文本，公式统一用 ``$...$`` / ``$$...$$`` 定界；
* ``formulaBlocks``：只包含“整行就是公式”的公式块，内容为裸 LaTeX；
* ``pages[].blocks``：label 归一为 text/title/formula/formula_number/表格等，保留 bbox。

这里只处理排版和符号变体，不猜测识别错的字词。
"""

from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass
from typing import Any, Iterable, Sequence

NORMALIZATION_VERSION = "ocr-normalize-v1"

_FORMULA_LABELS = frozenset({"formula", "display_formula", "inline_formula"})
_FORMULA_NUMBER_LABELS = frozenset({"formula_number", "formula_num"})
_TITLE_LABELS = frozenset({"doc_title", "paragraph_title", "title"})
_PASS_THROUGH_LABELS = frozenset({"table", "figure", "chart", "seal", "image"})

_FORMULA_ACTIONS = frozenset({
    "MATH_FUNCTION_GRAPH",
    "PHYSICS_FORMULA_ANALYZE",
    "CHEMISTRY_EQUATION_ANALYZE",
})
_SCIENCE_ACTIONS = frozenset({"BIOLOGY_PROCESS_EXPLAIN", "GEOGRAPHY_CONCEPT_EXPLAIN"})
_CODE_ACTIONS = frozenset({"INFORMATION_TECH_CODE_EXPLAIN"})

_DELIMITED_FORMULA = re.compile(
    r"(?<!\\)\$\$(.+?)(?<!\\)\$\$"
    r"|(?<![\\$])\$(?!\$)((?:\\.|[^\\$\r\n])+?)(?<!\\)\$(?!\$)"
    r"|\\\[(.+?)\\\]|\\\((.+?)\\\)",
    re.DOTALL,
)
_MARKDOWN_HEADING = re.compile(r"(?m)^[ \t]{0,3}#{1,6}[ \t]+")
_TAG = re.compile(r"\\tag\*?\s*\{[^{}\n]*\}")
_STANDALONE_TAG = re.compile(r"\\tag\*?\s*\{[^{}\n]*\}\s*$")
_STAR_WRAPPER = re.compile(r"((?:\\?\*){1,3})(?!\\?\*)(.+?)(?<![\\*])\1", re.DOTALL)
_ESCAPED_MARKDOWN = re.compile(r"\\([\\*_#$%&])")
_LATEX_COMMAND = re.compile(r"\\[a-zA-Z]+")
_CJK = re.compile(r"[\u3400-\u9fff]")
_CJK_PUNCTUATION = re.compile(r"[，。；：、？！（）【】《》“”‘’]")
_MATH_SIGNAL = re.compile(
    r"[=<>≤≥≈≠∝≡→⇌⇋⇄↔⟶↓↑\^_]"
    r"|\\(?:rightarrow|to|longrightarrow|rightleftharpoons|leftrightarrow|longleftrightarrow"
    r"|leq?|geq?|approx|equiv|propto|neq?|cdot|times|div|pm|mp|angle|perp|parallel|triangle"
    r"|frac|sqrt|sum|prod|int|infty)\b"
)
_FUNCTION_WORDS = frozenset({
    "sin", "cos", "tan", "cot", "sec", "csc", "log", "ln", "lg", "exp", "lim", "max", "min",
    "mod", "gcd", "sup", "inf", "det", "arg", "sinh", "cosh", "tanh", "arcsin", "arccos",
    "arctan", "sqrt", "abs", "deg", "mol", "theta", "pi", "alpha", "beta", "gamma", "delta",
    "lambda", "mu", "rho", "omega", "phi", "sigma", "tau", "epsilon", "infinity",
})

_SUPERSCRIPT = {
    "⁰": "0", "¹": "1", "²": "2", "³": "3", "⁴": "4", "⁵": "5", "⁶": "6", "⁷": "7",
    "⁸": "8", "⁹": "9", "⁺": "+", "⁻": "-", "⁼": "=", "⁽": "(", "⁾": ")", "ⁿ": "n",
    "ⁱ": "i",
}
_SUBSCRIPT = {
    "₀": "0", "₁": "1", "₂": "2", "₃": "3", "₄": "4", "₅": "5", "₆": "6", "₇": "7",
    "₈": "8", "₉": "9", "₊": "+", "₋": "-", "₌": "=", "₍": "(", "₎": ")", "ₐ": "a",
    "ₑ": "e", "ₒ": "o", "ₓ": "x", "ₔ": "e", "ₕ": "h", "ₖ": "k", "ₗ": "l", "ₘ": "m",
    "ₙ": "n", "ₚ": "p", "ₛ": "s", "ₜ": "t",
}
_SUPERSCRIPT_RE = re.compile("[" + re.escape("".join(_SUPERSCRIPT)) + "]+")
_SUBSCRIPT_RE = re.compile("[" + re.escape("".join(_SUBSCRIPT)) + "]+")

_GREEK = {
    "α": r"\alpha", "β": r"\beta", "γ": r"\gamma", "δ": r"\delta", "ε": r"\varepsilon",
    "ζ": r"\zeta", "η": r"\eta", "θ": r"\theta", "ι": r"\iota", "κ": r"\kappa",
    "λ": r"\lambda", "μ": r"\mu", "ν": r"\nu", "ξ": r"\xi", "π": r"\pi", "ρ": r"\rho",
    "σ": r"\sigma", "τ": r"\tau", "υ": r"\upsilon", "φ": r"\varphi", "χ": r"\chi",
    "ψ": r"\psi", "ω": r"\omega", "Γ": r"\Gamma", "Δ": r"\Delta", "Θ": r"\Theta",
    "Λ": r"\Lambda", "Ξ": r"\Xi", "Π": r"\Pi", "Σ": r"\Sigma", "Φ": r"\Phi",
    "Ψ": r"\Psi", "Ω": r"\Omega",
}
_MATH_SYMBOLS = {
    "−": "-", "–": "-", "﹣": "-", "×": r"\times", "÷": r"\div", "·": r"\cdot",
    "⋅": r"\cdot", "∙": r"\cdot", "±": r"\pm", "∓": r"\mp", "≤": r"\leq",
    "≥": r"\geq", "≠": r"\neq", "≈": r"\approx", "≡": r"\equiv", "∝": r"\propto",
    "∼": r"\sim", "≅": r"\cong", "≌": r"\cong", "∽": r"\backsim", "∞": r"\infty",
    "∠": r"\angle", "⊥": r"\perp", "∥": r"\parallel", "△": r"\triangle",
    "∴": r"\therefore", "∵": r"\because", "℃": r"^{\circ}C", "℉": r"^{\circ}F",
    "∶": ":", "′": "'", "″": "''",
    "∈": r"\in", "∉": r"\notin", "⊂": r"\subset", "⊆": r"\subseteq", "∪": r"\cup",
    "∩": r"\cap", "∅": r"\varnothing", "→": r"\rightarrow", "←": r"\leftarrow",
    "↔": r"\leftrightarrow", "⇌": r"\rightleftharpoons", "⇋": r"\leftrightharpoons",
    "⇄": r"\rightleftarrows", "↑": r"\uparrow", "↓": r"\downarrow", "⇒": r"\Rightarrow",
    "⇔": r"\Leftrightarrow", "∑": r"\sum", "∏": r"\prod", "∫": r"\int", "°": r"^{\circ}",
    "∘": r"\circ", "√": r"\surd",
}
_UNICODE_MATH_TRANSLATION = str.maketrans({**_GREEK, **_MATH_SYMBOLS})
_SYMBOL_COMMANDS = tuple(sorted(
    {
        value[1:] for value in (*_GREEK.values(), *_MATH_SYMBOLS.values())
        if value.startswith("\\")
    },
    key=len,
    reverse=True,
))
_SYMBOL_COMMAND_GLUED = re.compile(
    r"\\(" + "|".join(_SYMBOL_COMMANDS) + r")(?=[A-Za-z0-9])"
)

_ARROW_COMMANDS = (
    r"\\xrightleftharpoons|\\xleftrightharpoons|\\xrightarrow|\\xleftarrow"
    r"|\\rightleftharpoons|\\leftrightharpoons|\\rightleftarrows|\\longleftrightarrow"
    r"|\\longrightarrow|\\longleftarrow|\\leftrightarrow|\\rightarrow|\\leftarrow"
)
_PLAIN_ARROW_SPACED = re.compile(rf"\s*({_ARROW_COMMANDS})\s*")


@dataclass(frozen=True)
class NormalizedOCR:
    """归一后的识别结果；pages 与 formula_blocks 可直接写入 generatedSpec。"""

    text: str
    pages: tuple[dict[str, Any], ...]
    formula_blocks: tuple[str, ...]


def normalize_ocr_pages(
    pages: Sequence[dict[str, Any]] | None,
    *,
    action: str | None,
    include_formulas: bool = False,
) -> NormalizedOCR:
    """归一白板选区的页面、Markdown 和公式块。"""
    normalized_pages: list[dict[str, Any]] = []
    texts: list[str] = []
    for page in pages or ():
        if not isinstance(page, dict):
            continue
        blocks = [_normalize_block(block, action, include_formulas)
                  for block in page.get("blocks") or () if isinstance(block, dict)]
        markdown = str(page.get("markdown") or "")
        formula_numbers = {
            block["content"] for block in blocks
            if block["label"] == "formula_number" and block["content"].strip()
        }
        if markdown.strip():
            normalized_markdown = _normalize_multiline_text(
                markdown, action, include_formulas, formula_numbers,
            )
        else:
            normalized_markdown = "\n".join(
                block["content"] for block in blocks if block["content"].strip()
            ).strip()
        if normalized_markdown.strip():
            texts.append(normalized_markdown)
        normalized_pages.append({
            **page,
            "markdown": normalized_markdown,
            "blocks": blocks,
        })
    formula_blocks = _collect_formula_blocks(normalized_pages, action, include_formulas)
    return NormalizedOCR(
        text="\n\n".join(texts).strip(),
        pages=tuple(normalized_pages),
        formula_blocks=formula_blocks,
    )


def normalize_ocr_text(
    text: str,
    *,
    action: str | None,
    include_formulas: bool = False,
) -> str:
    """没有页面结构时的文本归一（例如旧版 OCR 只返回纯文本）。"""
    return _normalize_multiline_text(str(text or ""), action, include_formulas)


def normalize_formula_text(value: str | None, *, action: str | None) -> str:
    """把前端传来的 formulaText 归一为裸 LaTeX；保留公式之间的空行分隔。"""
    if not value:
        return ""
    parts = [part for part in re.split(r"\n{2,}", str(value)) if part.strip()]
    normalized_parts = []
    for part in parts:
        text = part.strip()
        if text.count("$") > 2:
            text = re.sub(r"\$+", "", text)
        normalized = _normalize_formula_content(text, action)
        if normalized:
            normalized_parts.append(normalized)
    return "\n\n".join(normalized_parts)


def formula_blocks_from_text(
    value: str | None,
    *,
    action: str | None,
    include_formulas: bool = False,
) -> tuple[str, ...]:
    """从纯文本中提取整行公式，供没有页面结构时使用。"""
    if not _formula_processing_enabled(action, include_formulas):
        return ()
    blocks: list[str] = []
    for line in str(value or "").splitlines():
        block = _standalone_formula_line(line, action)
        if block:
            blocks.append(block)
    return _deduplicate(blocks)


def _normalize_block(
    block: dict[str, Any],
    action: str | None,
    include_formulas: bool,
) -> dict[str, Any]:
    source_label = str(block.get("label") or "text")
    content = str(block.get("content") or "")
    label = _canonical_label(source_label)
    if label == "formula":
        content = _normalize_formula_content(content, action)
    elif label == "formula_number":
        content = _clean_formula_number(content)
    elif label in _PASS_THROUGH_LABELS:
        content = content.strip()
    else:
        content = _normalize_multiline_text(content, action, include_formulas)
    normalized = {**block, "label": label, "content": content}
    if label != source_label:
        normalized["sourceLabel"] = source_label
    return normalized


def _canonical_label(label: str) -> str:
    value = label.strip().lower()
    if value in _FORMULA_LABELS:
        return "formula"
    if value in _FORMULA_NUMBER_LABELS:
        return "formula_number"
    if value in _TITLE_LABELS:
        return "title"
    if value in _PASS_THROUGH_LABELS:
        return value
    return "text"


def _clean_formula_number(value: str) -> str:
    text = _strip_outer_delimiters(value)
    text = _TAG.sub("", text)
    return text.strip().strip("*").strip()


def _normalize_multiline_text(
    value: str,
    action: str | None,
    include_formulas: bool,
    formula_numbers: Iterable[str] = (),
) -> str:
    text = value.replace("\r\n", "\n").replace("\r", "\n")
    numbers = tuple(str(item).strip() for item in formula_numbers if str(item).strip())
    lines = []
    for raw_line in text.split("\n"):
        line = raw_line if action in _CODE_ACTIONS else _MARKDOWN_HEADING.sub("", raw_line)
        if numbers and _is_formula_number_line(line, numbers):
            lines.append("")
            continue
        lines.append(_normalize_line(line, action, include_formulas))
    normalized = "\n".join(lines)
    return re.sub(r"\n{3,}", "\n\n", normalized).strip("\n")


def _normalize_line(line: str, action: str | None, include_formulas: bool) -> str:
    if not line.strip():
        return ""
    if not _formula_processing_enabled(action, include_formulas):
        return _clean_outside_formulas(line, action).rstrip()

    parts: list[str] = []
    last = 0
    found = False
    for match in _DELIMITED_FORMULA.finditer(line):
        raw = next((group for group in match.groups() if group is not None), "")
        if not _looks_like_formula_span(raw, action):
            continue
        parts.append(_clean_outside_formulas(line[last:match.start()], action))
        content = _normalize_formula_content(raw, action)
        if content:
            display = line.startswith("$$", match.start())
            marker = "$$" if display else "$"
            parts.append(f"{marker}{content}{marker}")
            found = True
        last = match.end()
    parts.append(_clean_outside_formulas(line[last:], action))
    normalized = _strip_emphasis_next_to_formula("".join(parts).strip())
    normalized = _unwrap_formula_stars(normalized)

    if not found and _bare_formula_enabled(action, include_formulas) and _looks_like_bare_formula(
        normalized
    ):
        content = _normalize_formula_content(normalized, action)
        if content:
            return f"${content}$"
    return normalized


def _formula_processing_enabled(action: str | None, include_formulas: bool) -> bool:
    # 代码里的 $、*、_ 是语法，不参与公式归一。
    if action in _CODE_ACTIONS:
        return False
    return action in _FORMULA_ACTIONS or include_formulas


def _bare_formula_enabled(action: str | None, include_formulas: bool) -> bool:
    if action in _CODE_ACTIONS:
        return False
    if action in _FORMULA_ACTIONS:
        return True
    return action in _SCIENCE_ACTIONS and include_formulas


def _clean_outside_formulas(value: str, action: str | None) -> str:
    # 代码里的反斜杠、星号、下划线都是语法，不能按 Markdown 转义处理。
    if action in _CODE_ACTIONS:
        return value
    return _strip_markdown_emphasis(_ESCAPED_MARKDOWN.sub(r"\1", value))


def _strip_markdown_emphasis(value: str) -> str:
    text = value
    for _ in range(3):
        updated = re.sub(r"(?<!\\)(\*\*|__)(?=\S)(.+?)(?<=\S)(?<!\\)\1", r"\2", text)
        updated = re.sub(r"(?<![\\*])\*(?=\S)(.+?)(?<=\S)(?<!\\)\*(?!\*)", r"\1", updated)
        updated = re.sub(r"(?<![\\_])_(?=\S)(.+?)(?<=\S)(?<!\\)_(?!_)", r"\1", updated)
        if updated == text:
            break
        text = updated
    return text


def _strip_emphasis_next_to_formula(value: str) -> str:
    """去掉紧贴公式定界符的 Markdown 强调标记，例如 **$U$**。"""
    return re.sub(r"(?<=\$)(?:\*\*|__|\*|_)|(?:\*\*|__|\*|_)(?=\$)", "", value)


def _looks_like_formula_span(value: str, action: str | None) -> bool:
    content = _strip_outer_delimiters(value).strip()
    if not content or len(content) > 500:
        return False
    if re.search(r"https?://|www\.", content, re.IGNORECASE):
        return False
    if _CJK.search(content) and "\\" not in content:
        return False
    if _MATH_SIGNAL.search(content):
        return True
    if not re.fullmatch(r"[A-Za-z0-9\\\s^_{}()\[\].,+\-*/=<>|·]+", content):
        return False
    return not _has_prose_words(content, action)


def _looks_like_bare_formula(value: str) -> bool:
    text = value.strip()
    if not text or len(text) > 200:
        return False
    if "$" in text or "|" in text:
        return False
    if re.search(r"https?://|www\.", text, re.IGNORECASE):
        return False
    if _CJK.search(text) or _CJK_PUNCTUATION.search(text):
        return False
    if not re.search(r"[A-Za-z0-9]", text):
        return False
    if not _MATH_SIGNAL.search(text):
        return False
    return not _has_prose_words(text, None)


def _has_prose_words(value: str, action: str | None) -> bool:
    if action in _CODE_ACTIONS:
        return False
    words = re.findall(r"[a-z]{3,}", _LATEX_COMMAND.sub("", value))
    return any(word not in _FUNCTION_WORDS for word in words)


def _normalize_formula_content(value: str, action: str | None) -> str:
    text = _unwrap_formula_stars(value)
    text = _strip_outer_delimiters(text)
    text = _TAG.sub("", text)
    text = text.replace("\\_", "_").replace("\\*", "*")
    text = _normalize_unicode_formula(text)
    text = _canonicalize_latex(text)
    if action == "CHEMISTRY_EQUATION_ANALYZE":
        text = _normalize_chemistry_formula(text)
    text = re.sub(r"[ \t]{2,}", " ", text)
    return text.strip().strip(",").strip()


def _normalize_unicode_formula(value: str) -> str:
    text = _SUPERSCRIPT_RE.sub(
        lambda match: "^{" + "".join(_SUPERSCRIPT[char] for char in match.group()) + "}",
        value,
    )
    text = _SUBSCRIPT_RE.sub(
        lambda match: "_{" + "".join(_SUBSCRIPT[char] for char in match.group()) + "}",
        text,
    )
    text = re.sub(
        r"[\uFF01-\uFF5E\u3000\U0001D400-\U0001D7FF]",
        lambda match: unicodedata.normalize("NFKC", match.group()),
        text,
    )
    text = text.translate(_UNICODE_MATH_TRANSLATION)
    text = re.sub(r"√\s*\(([^()]*)\)", r"\\sqrt{\1}", text)
    text = re.sub(r"√\s*([A-Za-z0-9]+)", r"\\sqrt{\1}", text)
    text = re.sub(r"∛\s*\(([^()]*)\)", r"\\sqrt[3]{\1}", text)
    text = re.sub(r"∛\s*([A-Za-z0-9]+)", r"\\sqrt[3]{\1}", text)
    return text


def _canonicalize_latex(value: str) -> str:
    text = _STANDALONE_TAG.sub("", value)
    text = _unwrap_command(text, ("textbf", "textit", "emph", "boldsymbol", "mathbf", "bm", "pmb"))
    text = _unwrap_command(text, ("mathrm", "operatorname"), _is_upright_content)
    text = _unwrap_command(text, ("text", "mbox", "hbox"), _is_unit_content)
    text = re.sub(r"\\(?:left|right)\s*\.", "", text)
    text = re.sub(r"\\(?:left|right|middle)(?![a-zA-Z])", "", text)
    text = re.sub(r"\\(?:big|Big|bigg|Bigg)[lrm]?(?![a-zA-Z])", "", text)
    text = re.sub(
        r"\\(?:displaystyle|textstyle|scriptstyle|scriptscriptstyle|limits|nolimits|rm|bf|it)"
        r"(?![a-zA-Z])",
        "",
        text,
    )
    text = re.sub(r"\\(?:dfrac|tfrac|cfrac)(?![a-zA-Z])", r"\\frac", text)
    text = re.sub(r"\\(?:leqslant|leqq|le)(?![a-zA-Z])", r"\\leq", text)
    text = re.sub(r"\\(?:geqslant|geqq|ge)(?![a-zA-Z])", r"\\geq", text)
    text = re.sub(r"\\ne(?![a-zA-Z])", r"\\neq", text)
    text = re.sub(r"\\to(?![a-zA-Z])", r"\\rightarrow", text)
    text = re.sub(r"\\gets(?![a-zA-Z])", r"\\leftarrow", text)
    text = re.sub(r"\\lt(?![a-zA-Z])", "<", text)
    text = re.sub(r"\\gt(?![a-zA-Z])", ">", text)
    text = re.sub(r"\\degree(?![a-zA-Z])", r"^{\\circ}", text)
    text = re.sub(r"\\(?:quad|qquad)(?![a-zA-Z])", " ", text)
    text = re.sub(r"\\[,;:! ]", " ", text)
    # Unicode 符号映射成命令后可能紧贴变量，例如 ⋅x → \cdotx，补一个空格避免形成未知命令。
    text = _SYMBOL_COMMAND_GLUED.sub(r"\\\1 ", text)
    text = re.sub(r"\\(?:stackrel|overset|underset)\s*\{([^{}]*)\}\s*"
                  r"\{(\\rightarrow|\\leftarrow|\\rightleftharpoons|\\leftrightarrow)\}",
                  lambda match: _conditional_arrow(match), text)
    return text.strip()


def _conditional_arrow(match: re.Match) -> str:
    condition = match.group(1).strip()
    arrow = match.group(2)
    if "harpoons" in arrow:
        name = "xrightleftharpoons"
    elif "leftrightarrow" in arrow:
        name = "xleftrightarrow"
    elif "leftarrow" in arrow and "rightarrow" not in arrow:
        name = "xleftarrow"
    else:
        name = "xrightarrow"
    return f"\\{name}{{{condition}}}"


def _normalize_chemistry_formula(value: str) -> str:
    text = (
        value.replace("\\longleftrightarrow", "\\leftrightarrow")
        .replace("\\longrightarrow", "\\rightarrow")
        .replace("\\longleftarrow", "\\leftarrow")
    )
    # 通用 OCR 常把反应箭头读成 ASCII 的 ->、=> 或 =，先统一再按物种压缩空格。
    text = re.sub(r"\s*<=>\s*", r" \\rightleftharpoons ", text)
    text = re.sub(r"\s*<->\s*", r" \\leftrightarrow ", text)
    text = re.sub(r"\s*(?:->|=>|=)\s*", r" \\rightarrow ", text)
    text = re.sub(
        r"\\stackrel\s*\{([^{}]*)\}\s*\{(\\longrightarrow|\\rightarrow)\}",
        r"\\xrightarrow{\1}",
        text,
    )
    text = re.sub(
        r"\\overset\s*\{([^{}]*)\}\s*\{(\\longrightarrow|\\rightarrow)\}",
        r"\\xrightarrow{\1}",
        text,
    )
    return _compact_chemistry_value(text)


def _compact_chemistry_value(value: str) -> str:
    """按顶层反应运算符切分，去掉物种内部由逐字识别引入的空格。"""
    tokens: list[tuple[bool, str]] = []
    species: list[str] = []
    depth = 0
    index = 0
    while index < len(value):
        character = value[index]
        if depth == 0:
            operator = _match_chemistry_operator(value, index)
            if operator is not None:
                _flush_species(tokens, species)
                tokens.append((True, operator[0]))
                index = operator[1]
                continue
        if character == "\\" and index + 1 < len(value) and value[index + 1] in "{}":
            species.append(value[index:index + 2])
            index += 2
            continue
        if character == "{":
            depth += 1
        elif character == "}":
            depth = max(0, depth - 1)
        if not character.isspace():
            species.append(character)
        index += 1
    _flush_species(tokens, species)
    result = ""
    for is_operator, token in tokens:
        result += f" {token} " if is_operator else token
    return re.sub(r"[ \t]{2,}", " ", result).strip()


def _flush_species(tokens: list[tuple[bool, str]], species: list[str]) -> None:
    value = "".join(species).strip()
    species.clear()
    if value:
        tokens.append((False, value))


def _match_chemistry_operator(value: str, index: int) -> tuple[str, int] | None:
    character = value[index]
    if character == "+":
        return "+", index + 1
    if character == "=":
        return "\\rightarrow", index + 1
    if character != "\\":
        return None
    for name, conditional in (
        ("xrightleftharpoons", True), ("xleftrightharpoons", True),
        ("xrightarrow", True), ("xleftarrow", True),
        ("rightleftharpoons", False), ("leftrightharpoons", False),
        ("rightleftarrows", False), ("longleftrightarrow", False),
        ("longrightarrow", False), ("longleftarrow", False),
        ("leftrightarrow", False), ("rightarrow", False), ("leftarrow", False),
    ):
        token = "\\" + name
        if not value.startswith(token, index):
            continue
        end = index + len(token)
        if conditional:
            cursor = end
            while cursor < len(value) and value[cursor] in " \t":
                cursor += 1
            if cursor < len(value) and value[cursor] == "[":
                closing = value.find("]", cursor)
                cursor = closing + 1 if closing >= 0 else cursor
            if cursor < len(value) and value[cursor] == "{":
                inner, group_end = _balanced_group(value, cursor)
                if inner is None:
                    return token, end
                return f"{token}{{{inner}}}", group_end
        return token, end
    return None


def _is_upright_content(value: str) -> bool:
    text = value.strip()
    return bool(text) and len(text) <= 80 and not _CJK.search(text) and "$" not in text


def _is_unit_content(value: str) -> bool:
    text = value.strip()
    if not text or len(text) > 40 or _CJK.search(text) or "$" in text:
        return False
    return bool(re.search(r"[/·%]|\d", text))


def _unwrap_command(value: str, names: Sequence[str], predicate=None) -> str:
    """括号感知地去掉纯排版命令；predicate 不通过时保留原样。"""
    text = value
    for _ in range(4):
        updated = _unwrap_command_once(text, names, predicate)
        if updated == text:
            break
        text = updated
    return text


def _unwrap_command_once(value: str, names: Sequence[str], predicate) -> str:
    ordered = sorted(names, key=len, reverse=True)
    result: list[str] = []
    index = 0
    while index < len(value):
        match = _match_command(value, index, ordered)
        if match is None:
            result.append(value[index])
            index += 1
            continue
        inner, end = match
        if predicate is not None and not predicate(inner):
            result.append(value[index:end])
        else:
            result.append(inner)
        index = end
    return "".join(result)


def _match_command(value: str, index: int, names: Sequence[str]) -> tuple[str, int] | None:
    if value[index] != "\\":
        return None
    for name in names:
        token = "\\" + name
        if not value.startswith(token, index):
            continue
        cursor = index + len(token)
        if cursor < len(value) and value[cursor] == "*":
            cursor += 1
        while cursor < len(value) and value[cursor] in " \t":
            cursor += 1
        if cursor >= len(value) or value[cursor] != "{":
            continue
        inner, end = _balanced_group(value, cursor)
        if inner is not None:
            return inner, end
    return None


def _balanced_group(value: str, start: int) -> tuple[str | None, int]:
    if start >= len(value) or value[start] != "{":
        return None, start
    depth = 0
    index = start
    while index < len(value):
        character = value[index]
        if character == "\\" and index + 1 < len(value) and value[index + 1] in "{}":
            index += 2
            continue
        if character == "{":
            depth += 1
        elif character == "}":
            depth -= 1
            if depth == 0:
                return value[start + 1:index], index + 1
        index += 1
    return None, start


def _strip_outer_delimiters(value: str) -> str:
    text = value.strip()
    changed = True
    while changed and len(text) > 1:
        changed = False
        for left, right in (("$$", "$$"), ("$", "$"), ("\\[", "\\]"), ("\\(", "\\)")):
            if text.startswith(left) and text.endswith(right) and len(text) > len(left) + len(right):
                text = text[len(left):-len(right)].strip()
                changed = True
                break
    return text


def _unwrap_formula_stars(value: str) -> str:
    text = value.strip()
    match = _STAR_WRAPPER.fullmatch(text)
    return match.group(2).strip() if match else text


def _is_formula_number_line(line: str, numbers: Sequence[str]) -> bool:
    text = line.strip().strip("*").strip()
    if not text:
        return False
    return any(text == number or text.endswith(number) and len(text) <= len(number) + 4
               for number in numbers)


def _collect_formula_blocks(
    pages: Sequence[dict[str, Any]],
    action: str | None,
    include_formulas: bool,
) -> tuple[str, ...]:
    if not _formula_processing_enabled(action, include_formulas):
        return ()
    blocks: list[str] = []
    for page in pages:
        markdown = str(page.get("markdown") or "")
        standalone: list[str] = []
        for line in markdown.splitlines():
            block = _standalone_formula_line(line, action)
            if block:
                standalone.append(block)
        for block in page.get("blocks") or ():
            if block.get("label") != "formula":
                continue
            content = str(block.get("content") or "").strip()
            if not content:
                continue
            source_label = str(block.get("sourceLabel") or "formula")
            # inline_formula 可能只是正文中的一个符号；只有整行公式才进入 formulaBlocks。
            if source_label == "inline_formula" and content not in standalone:
                continue
            blocks.append(content)
        blocks.extend(standalone)
    return _deduplicate(blocks)


def _standalone_formula_line(line: str, action: str | None) -> str | None:
    text = line.strip()
    if not text or len(text) > 400:
        return None
    if "|" in text or re.search(r"https?://|www\.", text, re.IGNORECASE):
        return None
    match = re.fullmatch(
        r"\$\$(.+)\$\$|\$(.+)\$|\\\[(.+?)\\\]|\\\((.+?)\\\)", text, re.DOTALL,
    )
    if match:
        raw = next(group for group in match.groups() if group is not None)
        if match.group(2) is None or text.count("$") == 2:
            content = _normalize_formula_content(raw, action)
            return content or None

    # 同一行由多个行内公式和运算符拼成，例如 $U$ = $I$ \cdot $R$。
    composed = re.sub(r"\$([^$]*)\$", r"\1", text)
    if _CJK.search(_strip_latex_text_groups(composed)):
        return None
    if not _MATH_SIGNAL.search(composed):
        return None
    if _has_prose_words(composed, action):
        return None
    content = _normalize_formula_content(composed, action)
    return content or None


def _strip_latex_text_groups(value: str) -> str:
    text = value
    for _ in range(3):
        updated = re.sub(r"\\(?:text|mbox|hbox)\s*\{[^{}]*\}", "", text)
        if updated == text:
            break
        text = updated
    return text


def _deduplicate(values: Iterable[str]) -> tuple[str, ...]:
    seen: set[str] = set()
    result: list[str] = []
    for value in values:
        normalized = value.strip()
        if not normalized or normalized in seen:
            continue
        seen.add(normalized)
        result.append(normalized)
    return tuple(result)
