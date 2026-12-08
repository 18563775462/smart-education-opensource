"""Deterministic parser and balancer for school-level chemical equations.

The language model may explain a reaction, but coefficients and atom conservation must come
from this module.  The first version intentionally rejects ionic equations and ambiguous systems
instead of guessing.
"""

from __future__ import annotations

import math
import re
from collections import Counter
from dataclasses import asdict, dataclass
from fractions import Fraction
from functools import reduce

_MAX_FORMULA_DEPTH = 32


class ChemistryEquationError(ValueError):
    """Raised when an equation cannot be verified safely."""


@dataclass(frozen=True)
class Species:
    formula: str
    atom_counts: dict[str, int]
    input_coefficient: int


@dataclass(frozen=True)
class EquationAnalysis:
    normalized_equation: str
    balanced_equation: str
    input_balanced: bool
    coefficients: list[int]
    elements: list[str]
    atom_counts: dict[str, dict[str, int]]
    conservation: str
    deterministic_version: str = "chemistry-balancer-v1"

    def to_dict(self) -> dict:
        return asdict(self)


_SUBSCRIPTS = str.maketrans("₀₁₂₃₄₅₆₇₈₉", "0123456789")
_ARROW_RE = re.compile(r"\s*(<=>|<->|⇌|⇋|⇄|↔|→|←|⟶|⟵|->|=>|=)\s*")
_PHASE_RE = re.compile(r"(?:\((?:aq|s|l|g)\))+$", re.IGNORECASE)
_LATEX_SYMBOLS = {
    "longrightarrow": "→", "rightarrow": "→", "Rightarrow": "→",
    "longleftarrow": "←", "leftarrow": "←",
    "rightleftharpoons": "⇌", "leftrightharpoons": "⇋",
    "rightleftarrows": "⇄", "leftrightarrow": "↔", "longleftrightarrow": "↔",
    "uparrow": "↑", "downarrow": "↓", "cdot": "·",
}
_ELEMENTS = set(
    "H He Li Be B C N O F Ne Na Mg Al Si P S Cl Ar K Ca Sc Ti V Cr Mn Fe Co Ni Cu Zn "
    "Ga Ge As Se Br Kr Rb Sr Y Zr Nb Mo Tc Ru Rh Pd Ag Cd In Sn Sb Te I Xe Cs Ba La Ce "
    "Pr Nd Pm Sm Eu Gd Tb Dy Ho Er Tm Yb Lu Hf Ta W Re Os Ir Pt Au Hg Tl Pb Bi Po At Rn "
    "Fr Ra Ac Th Pa U Np Pu Am Cm Bk Cf Es Fm Md No Lr Rf Db Sg Bh Hs Mt Ds Rg Cn Nh Fl "
    "Mc Lv Ts Og".split()
)


def analyze_equation(value: str) -> EquationAnalysis:
    text = _normalize(value)
    arrow_match = _ARROW_RE.search(text)
    if not arrow_match or _ARROW_RE.search(text, arrow_match.end()):
        raise ChemistryEquationError("请提供且仅提供一个反应箭头，例如 H2 + O2 -> H2O")
    arrow = {"->": "→", "=>": "→", "=": "→", "⟶": "→", "<=>": "⇌", "<->": "↔"}.get(
        arrow_match[1], arrow_match[1]
    )
    left_text, right_text = text[: arrow_match.start()], text[arrow_match.end() :]
    if not left_text.strip() or not right_text.strip():
        raise ChemistryEquationError("反应物和生成物都不能为空")
    reactants = _parse_side(left_text)
    products = _parse_side(right_text)
    species = reactants + products
    elements = sorted({element for item in species for element in item.atom_counts})
    if not elements:
        raise ChemistryEquationError("没有识别到有效化学元素")

    matrix = [
        [
            Fraction(item.atom_counts.get(element, 0) * (1 if index < len(reactants) else -1))
            for index, item in enumerate(species)
        ]
        for element in elements
    ]
    coefficients = _positive_integer_null_vector(matrix)
    reactant_counts = _total_atoms(reactants, coefficients[: len(reactants)])
    product_counts = _total_atoms(products, coefficients[len(reactants) :])
    if reactant_counts != product_counts:
        raise ChemistryEquationError("自动配平后仍未满足元素守恒，方程式可能识别错误")

    input_reactants = _total_atoms(reactants, [item.input_coefficient for item in reactants])
    input_products = _total_atoms(products, [item.input_coefficient for item in products])
    normalized = _format_equation(
        reactants,
        products,
        [item.input_coefficient for item in reactants],
        [item.input_coefficient for item in products],
        arrow,
    )
    balanced = _format_equation(
        reactants, products, coefficients[: len(reactants)], coefficients[len(reactants) :], arrow
    )
    atom_counts = {
        element: {
            "reactants": reactant_counts.get(element, 0),
            "products": product_counts.get(element, 0),
        }
        for element in elements
    }
    conservation = "元素守恒：" + "；".join(
        f"{element} {counts['reactants']}={counts['products']}"
        for element, counts in atom_counts.items()
    )
    return EquationAnalysis(
        normalized_equation=normalized,
        balanced_equation=balanced,
        input_balanced=input_reactants == input_products,
        coefficients=coefficients,
        elements=elements,
        atom_counts=atom_counts,
        conservation=conservation,
    )


def _normalize(value: str) -> str:
    text = str(value or "").translate(_SUBSCRIPTS).strip()
    text = text.replace("＋", "+").replace("＝", "=").replace("−", "-")
    text = _strip_arrow_conditions(text)
    text = re.sub(r"\\?_\s*(?:\{\s*([0-9]+)\s*\}|([0-9]+))", lambda match: (
        match[1] or match[2]
    ), text)
    text = re.sub(r"\\(?:mathrm|text)\s*\{([^{}]*(?:\{[^{}]*\}[^{}]*)*)\}", r"\1", text)
    text = re.sub(r"\\(?:[,;! ]|quad\b|qquad\b|left(?=[(\[])|right(?=[)\]]))", "", text)
    # Paddle 可能输出 \longrightarrowFe 这种没有空格的命令，先断开再映射符号。
    text = re.sub(
        r"\\(longrightarrow|rightarrow|longleftarrow|leftarrow|rightleftharpoons"
        r"|leftrightharpoons|rightleftarrows|leftrightarrow|longleftrightarrow|uparrow|downarrow|cdot)"
        r"(?=[A-Z])",
        r"\\\1 ",
        text,
    )
    text = re.sub(r"\\([a-zA-Z]+)", lambda match: (
        _LATEX_SYMBOLS.get(match[1], match[0])
    ), text)
    if not text:
        raise ChemistryEquationError("化学方程式不能为空")
    if any(character in text for character in ("^", "⁺", "⁻")):
        raise ChemistryEquationError("当前版本暂不支持离子电荷方程式，请输入分子方程式")
    return text


def _strip_arrow_conditions(text: str) -> str:
    """把 \\xrightarrow{点燃} 等带条件箭头降级为普通箭头；条件只用于讲解。"""
    text = re.sub(
        r"\\(?:xrightarrow|xleftarrow|xrightleftharpoons|xleftrightharpoons)"
        r"\s*(?:\[[^\]]*\])?\s*\{[^{}]*(?:\{[^{}]*\}[^{}]*)*\}",
        lambda match: "⇌" if "harpoons" in match.group() else (
            "←" if "xleftarrow" in match.group() else "→"
        ),
        text,
    )
    text = re.sub(
        r"\\(?:stackrel|overset|underset)\s*\{[^{}]*(?:\{[^{}]*\}[^{}]*)*\}\s*"
        r"\{(\\longrightarrow|\\rightarrow|\\longleftarrow|\\leftarrow"
        r"|\\rightleftharpoons|\\leftrightarrow)\}",
        lambda match: "⇌" if "harpoons" in match.group(1) else (
            "←" if "leftarrow" in match.group(1) and "rightarrow" not in match.group(1) else "→"
        ),
        text,
    )
    text = re.sub(
        r"\\buildrel\s*\{[^{}]*\}\s*\\over\s*(\\rightarrow|\\rightleftharpoons)",
        lambda match: "⇌" if "harpoons" in match.group(1) else "→",
        text,
    )
    return text


def _parse_side(value: str) -> list[Species]:
    tokens = [token.strip() for token in value.split("+")]
    if not tokens or any(not token for token in tokens):
        raise ChemistryEquationError("加号两侧必须是完整化学式")
    return [_parse_species(token) for token in tokens]


def _parse_species(value: str) -> Species:
    compact = re.sub(r"\s+", "", value)
    coefficient_match = re.match(r"^(\d+)(?=[A-Z(\[])(.+)$", compact)
    coefficient = int(coefficient_match.group(1)) if coefficient_match else 1
    formula = coefficient_match.group(2) if coefficient_match else compact
    if coefficient < 1:
        raise ChemistryEquationError("化学计量系数必须大于 0")
    count_formula = _PHASE_RE.sub("", formula.rstrip("↑↓"))
    if not count_formula:
        raise ChemistryEquationError(f"化学式不完整：{value}")
    counts: Counter[str] = Counter()
    for hydrate_part in re.split(r"[·.]", count_formula):
        if not hydrate_part:
            raise ChemistryEquationError(f"水合物写法不完整：{formula}")
        multiplier_match = re.match(r"^(\d+)(.+)$", hydrate_part)
        multiplier = int(multiplier_match.group(1)) if multiplier_match else 1
        body = multiplier_match.group(2) if multiplier_match else hydrate_part
        part_counts, end = _parse_formula_group(body, 0, None)
        if end != len(body):
            raise ChemistryEquationError(f"无法解析化学式：{formula}")
        for element, count in part_counts.items():
            counts[element] += count * multiplier
    return Species(formula=formula, atom_counts=dict(counts), input_coefficient=coefficient)


def _parse_formula_group(
    value: str,
    index: int,
    expected_closer: str | None,
    depth: int = 0,
) -> tuple[Counter[str], int]:
    if depth > _MAX_FORMULA_DEPTH:
        raise ChemistryEquationError("化学式括号嵌套过深，请简化后重试")
    result: Counter[str] = Counter()
    closers = {"(": ")", "[": "]"}
    while index < len(value):
        character = value[index]
        if expected_closer and character == expected_closer:
            return result, index + 1
        if character in closers:
            nested, index = _parse_formula_group(value, index + 1, closers[character], depth + 1)
            multiplier, index = _read_number(value, index)
            for element, count in nested.items():
                result[element] += count * multiplier
            continue
        if character in ")]":
            raise ChemistryEquationError(f"括号不匹配：{value}")
        if not character.isupper() or not character.isascii():
            raise ChemistryEquationError(f"化学式包含无法识别的字符：{character}")
        end = index + 1
        while end < len(value) and value[end].islower() and value[end].isascii():
            end += 1
        element = value[index:end]
        if element not in _ELEMENTS:
            raise ChemistryEquationError(f"未知元素符号：{element}")
        multiplier, index = _read_number(value, end)
        result[element] += multiplier
    if expected_closer:
        raise ChemistryEquationError(f"括号不匹配：{value}")
    return result, index


def _read_number(value: str, index: int) -> tuple[int, int]:
    end = index
    while end < len(value) and value[end].isdigit():
        end += 1
    if end == index:
        return 1, index
    number = int(value[index:end])
    if number < 1:
        raise ChemistryEquationError("元素下标必须大于 0")
    return number, end


def _positive_integer_null_vector(matrix: list[list[Fraction]]) -> list[int]:
    rows = [row[:] for row in matrix]
    column_count = len(rows[0])
    pivot_columns: list[int] = []
    pivot_row = 0
    for column in range(column_count):
        candidate = next((row for row in range(pivot_row, len(rows)) if rows[row][column]), None)
        if candidate is None:
            continue
        rows[pivot_row], rows[candidate] = rows[candidate], rows[pivot_row]
        divisor = rows[pivot_row][column]
        rows[pivot_row] = [value / divisor for value in rows[pivot_row]]
        for row_index, row in enumerate(rows):
            if row_index == pivot_row or not row[column]:
                continue
            factor = row[column]
            rows[row_index] = [
                current - factor * pivot
                for current, pivot in zip(row, rows[pivot_row], strict=True)
            ]
        pivot_columns.append(column)
        pivot_row += 1
        if pivot_row == len(rows):
            break
    free_columns = [column for column in range(column_count) if column not in pivot_columns]
    if len(free_columns) != 1:
        raise ChemistryEquationError("该方程式存在多组配平结果，请补充反应物或生成物")
    free_column = free_columns[0]
    vector = [Fraction(0) for _ in range(column_count)]
    vector[free_column] = Fraction(1)
    for row_index in range(len(pivot_columns) - 1, -1, -1):
        column = pivot_columns[row_index]
        vector[column] = -sum(
            rows[row_index][index] * vector[index] for index in range(column + 1, column_count)
        )
    if all(value < 0 for value in vector):
        vector = [-value for value in vector]
    if any(value <= 0 for value in vector):
        raise ChemistryEquationError("无法得到全部为正数的化学计量系数，请检查方程式")
    denominator_lcm = math.lcm(*(value.denominator for value in vector))
    integers = [int(value * denominator_lcm) for value in vector]
    divisor = reduce(math.gcd, integers)
    return [value // divisor for value in integers]


def _total_atoms(species: list[Species], coefficients: list[int]) -> dict[str, int]:
    result: Counter[str] = Counter()
    for item, coefficient in zip(species, coefficients, strict=True):
        for element, count in item.atom_counts.items():
            result[element] += count * coefficient
    return dict(result)


def _format_equation(
    reactants: list[Species],
    products: list[Species],
    reactant_coefficients: list[int],
    product_coefficients: list[int],
    arrow: str,
) -> str:
    def format_side(items: list[Species], coefficients: list[int]) -> str:
        return " + ".join(
            f"{'' if coefficient == 1 else coefficient}{item.formula}"
            for item, coefficient in zip(items, coefficients, strict=True)
        )

    return (
        f"{format_side(reactants, reactant_coefficients)} {arrow} "
        f"{format_side(products, product_coefficients)}"
    )
