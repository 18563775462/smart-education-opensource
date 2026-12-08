import pytest

from education_agent_v2.chemistry import ChemistryEquationError, analyze_equation


def test_paddle_latex_balances_with_subscripts_and_precipitate_marker() -> None:
    result = analyze_equation(r"2N a O H+C u S O\_{4}=C u(O H)\_{2}\downarrow+N a\_{2}S O\_{4}")
    assert result.input_balanced is True
    assert result.coefficients == [2, 1, 1, 1]
    assert result.balanced_equation == "2NaOH + CuSO4 → Cu(OH)2↓ + Na2SO4"


def test_balances_water_and_reports_conservation() -> None:
    result = analyze_equation("H2 + O2 -> H2O")
    assert result.balanced_equation == "2H2 + O2 → 2H2O"
    assert result.input_balanced is False
    assert result.coefficients == [2, 1, 2]
    assert result.atom_counts == {
        "H": {"reactants": 4, "products": 4},
        "O": {"reactants": 2, "products": 2},
    }
    assert result.deterministic_version == "chemistry-balancer-v1"


def test_latex_arrow_directly_before_coefficient() -> None:
    result = analyze_equation(r"2H_{2}+O_{2}\rightarrow2H_{2}O")
    assert result.balanced_equation == "2H2 + O2 → 2H2O"
    assert result.input_balanced
    with pytest.raises(ChemistryEquationError):
        analyze_equation(r"2+k+0.2\rightarrow2+60")
    with pytest.raises(ChemistryEquationError):
        analyze_equation(r"2H2+O2\rightarrowunknown2H2O")


def test_latex_arrow_glued_to_element_symbol_is_split() -> None:
    result = analyze_equation(r"\mathrm{Fe}+\mathrm{O_{2}}\longrightarrow\mathrm{Fe_{2}O_{3}}")
    assert result.balanced_equation == "4Fe + 3O2 → 2Fe2O3"
    assert result.input_balanced is False


def test_reaction_conditions_are_removed_before_balancing() -> None:
    arrow = analyze_equation(r"2KClO_{3}\xrightarrow{\text{点燃}}2KCl+3O_{2}\uparrow")
    assert arrow.balanced_equation == "2KClO3 → 2KCl + 3O2↑"
    stacked = analyze_equation(r"4Fe+3O_{2}\stackrel{\Delta}{\longrightarrow}2Fe_{2}O_{3}")
    assert stacked.balanced_equation == "4Fe + 3O2 → 2Fe2O3"


def test_parses_parentheses_phases_and_unicode_subscripts() -> None:
    result = analyze_equation("2Al(s) + 3H₂SO₄(aq) = Al₂(SO₄)₃(aq) + 3H₂(g)")
    assert result.input_balanced is True
    assert result.balanced_equation == "2Al(s) + 3H2SO4(aq) → Al2(SO4)3(aq) + 3H2(g)"
    assert result.atom_counts["S"] == {"reactants": 3, "products": 3}


def test_balances_hydrate_decomposition() -> None:
    result = analyze_equation("CuSO4·5H2O -> CuSO4 + H2O")
    assert result.balanced_equation == "CuSO4·5H2O → CuSO4 + 5H2O"


def test_deeply_nested_formula_returns_validation_error() -> None:
    with pytest.raises(ChemistryEquationError, match="括号嵌套过深"):
        analyze_equation("(" * 100 + "H" + ")" * 100 + " = H")


@pytest.mark.parametrize(
    ("value", "message"),
    [
        ("Na^+ + Cl^- -> NaCl", "暂不支持离子电荷"),
        ("Xx + O2 -> XxO2", "未知元素符号"),
        ("C + O2 -> CO + CO2", "存在多组配平结果"),
        ("H2 + O2", "一个反应箭头"),
    ],
)
def test_rejects_equations_that_cannot_be_verified_safely(value: str, message: str) -> None:
    with pytest.raises(ChemistryEquationError, match=message):
        analyze_equation(value)
