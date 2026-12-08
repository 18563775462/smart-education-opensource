from education_agent_v2.ocr_normalize import (
    NORMALIZATION_VERSION,
    formula_blocks_from_text,
    normalize_formula_text,
    normalize_ocr_pages,
    normalize_ocr_text,
)


def test_math_normalizes_fullwidth_bold_and_tags_into_one_formula_block() -> None:
    result = normalize_ocr_pages(
        ({"pageNo": 1, "markdown": "##  $ \\boldsymbol{Ｙ} = \\dfrac{１}{２}\\,⋅𝑥⁴+1\\tag{3.1} $",
          "blocks": [{"label": "paragraph_title", "content": "$ \\boldsymbol{Ｙ} = 1 $"}]},),
        action="MATH_FUNCTION_GRAPH",
    )
    assert result.text == "$Y = \\frac{1}{2} \\cdot x^{4}+1$"
    assert result.formula_blocks == ("Y = \\frac{1}{2} \\cdot x^{4}+1",)
    assert result.pages[0]["blocks"][0]["label"] == "title"
    assert result.pages[0]["blocks"][0]["sourceLabel"] == "paragraph_title"


def test_chemistry_unifies_unicode_subscripts_and_bare_reaction_lines() -> None:
    result = normalize_ocr_pages(
        ({"pageNo": 1, "markdown": "2H₂+O₂→2H₂O", "blocks": []},),
        action="CHEMISTRY_EQUATION_ANALYZE",
    )
    assert result.text == "$2H_{2} + O_{2} \\rightarrow 2H_{2}O$"
    assert result.formula_blocks == ("2H_{2} + O_{2} \\rightarrow 2H_{2}O",)


def test_chemistry_keeps_arrow_condition_and_compacts_split_symbols() -> None:
    result = normalize_ocr_pages(
        ({"pageNo": 1,
          "markdown": r"$$2KClO_{3}\xrightarrow{\text{点燃}}2KCl+3O_{2}\uparrow$$",
          "blocks": []},),
        action="CHEMISTRY_EQUATION_ANALYZE",
    )
    assert result.text == r"$$2KClO_{3} \xrightarrow{\text{点燃}} 2KCl + 3O_{2}\uparrow$$"
    assert result.formula_blocks == (
        r"2KClO_{3} \xrightarrow{\text{点燃}} 2KCl + 3O_{2}\uparrow",
    )


def test_chemistry_ascii_arrows_from_general_ocr_are_unified() -> None:
    result = normalize_ocr_pages(
        ({"pageNo": 1, "markdown": "# 2H2 + O2 ->2H2O", "blocks": []},),
        action="CHEMISTRY_EQUATION_ANALYZE",
    )
    assert result.text == r"$2H2 + O2 \rightarrow 2H2O$"
    assert result.formula_blocks == (r"2H2 + O2 \rightarrow 2H2O",)

    reversible = normalize_ocr_pages(
        ({"pageNo": 1, "markdown": "N2 + 3H2 <=> 2NH3", "blocks": []},),
        action="CHEMISTRY_EQUATION_ANALYZE",
    )
    assert reversible.text == r"$N2 + 3H2 \rightleftharpoons 2NH3$"


def test_chemistry_rewrites_stacked_and_glued_arrows() -> None:
    result = normalize_ocr_pages(
        ({"pageNo": 1,
          "markdown": r"$$2KClO_{3}\stackrel{\Delta}{\longrightarrow}2KCl+3O_{2}$$",
          "blocks": []},),
        action="CHEMISTRY_EQUATION_ANALYZE",
    )
    assert result.text == r"$$2KClO_{3} \xrightarrow{\Delta} 2KCl + 3O_{2}$$"

    glued = normalize_ocr_pages(
        ({"pageNo": 1, "markdown": r"$$\mathrm{Fe}+\mathrm{O_{2}}\longrightarrowFe_{2}O_{3}$$",
          "blocks": []},),
        action="CHEMISTRY_EQUATION_ANALYZE",
    )
    assert glued.text == r"$$Fe + O_{2} \rightarrow Fe_{2}O_{3}$$"


def test_chemistry_formula_keeps_charges_inside_braces() -> None:
    result = normalize_ocr_pages(
        ({"pageNo": 1, "markdown": r"$Fe^{2+}+2OH^{-}\rightarrow Fe(OH)_{2}$", "blocks": []},),
        action="CHEMISTRY_EQUATION_ANALYZE",
    )
    assert result.text == r"$Fe^{2+} + 2OH^{-} \rightarrow Fe(OH)_{2}$"


def test_physics_rebuilds_composed_inline_formula_and_unwraps_units() -> None:
    result = normalize_ocr_pages(
        ({"pageNo": 1, "markdown": r"$\Delta E$ = $m$ · $c^{2}$", "blocks": []},),
        action="PHYSICS_FORMULA_ANALYZE",
    )
    assert result.formula_blocks == (r"\Delta E = m \cdot c^{2}",)

    units = normalize_ocr_pages(
        ({"pageNo": 1, "markdown": r"$$v=\frac{\mathrm{m}}{\mathrm{s}}$$", "blocks": []},),
        action="PHYSICS_FORMULA_ANALYZE",
    )
    assert units.text == r"$$v=\frac{m}{s}$$"


def test_formula_number_is_excluded_and_inline_formula_in_prose_is_not_a_block() -> None:
    result = normalize_ocr_pages(
        ({"pageNo": 1, "markdown": "呼吸作用：$\\mathrm{CO}_{2}$\n(1)",
          "blocks": [
              {"label": "inline_formula", "content": r"$\mathrm{CO}_{2}$"},
              {"label": "formula_number", "content": "(1)"},
          ]},),
        action="BIOLOGY_PROCESS_EXPLAIN",
        include_formulas=True,
    )
    assert result.text == "呼吸作用：$CO_{2}$"
    assert result.formula_blocks == ()
    assert result.pages[0]["blocks"][1]["label"] == "formula_number"


def test_prose_currency_and_code_are_not_treated_as_formulas() -> None:
    english = normalize_ocr_pages(
        ({"pageNo": 1, "markdown": "Tickets cost $5 and $10.", "blocks": []},),
        action="ENGLISH_TRANSLATE",
    )
    assert english.text == "Tickets cost $5 and $10."
    assert english.formula_blocks == ()

    code = normalize_ocr_pages(
        ({"pageNo": 1,
          "markdown": "if a ** 2 <= b:\n    print('$5', a != 0)", "blocks": []},),
        action="INFORMATION_TECH_CODE_EXPLAIN",
        include_formulas=True,
    )
    assert code.text == "if a ** 2 <= b:\n    print('$5', a != 0)"
    assert code.formula_blocks == ()


def test_code_keeps_hash_comments_and_indentation() -> None:
    result = normalize_ocr_pages(
        ({"pageNo": 1, "markdown": "# 注释\n    x = 1", "blocks": []},),
        action="INFORMATION_TECH_CODE_EXPLAIN",
    )
    assert result.text == "# 注释\n    x = 1"


def test_markdown_emphasis_and_headings_are_removed_outside_formulas() -> None:
    result = normalize_ocr_pages(
        ({"pageNo": 1, "markdown": "## **已知一次函数：**\r\n\r\n**$y=2\\*x$**",
          "blocks": []},),
        action="MATH_FUNCTION_GRAPH",
    )
    assert result.text == "已知一次函数：\n\n$y=2*x$"
    assert result.formula_blocks == ("y=2*x",)


def test_plain_text_fallback_uses_same_normalization_and_version() -> None:
    assert NORMALIZATION_VERSION == "ocr-normalize-v1"
    assert normalize_ocr_text("##  $ y=x^{2}+1 $", action="MATH_FUNCTION_GRAPH") == "$y=x^{2}+1$"
    assert formula_blocks_from_text(
        "if a ** 2 <= b:", action="INFORMATION_TECH_CODE_EXPLAIN",
    ) == ()
    assert normalize_formula_text(
        r"U=2\*I" + "\n\n" + r"$\Delta E$ = $m$ · $c^{2}$",
        action="PHYSICS_FORMULA_ANALYZE",
    ) == "U=2*I\n\n\\Delta E = m \\cdot c^{2}"
