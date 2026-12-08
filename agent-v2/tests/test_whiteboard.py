import asyncio
import json
from io import BytesIO
from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest
from langchain_core.messages import AIMessage

from education_agent_v2.domain import (
    WhiteboardIntelligenceRequest,
    WhiteboardRecognitionRequest,
    WhiteboardVisualIntelligenceRequest,
)
from education_agent_v2.gateway.yudao import YudaoGatewayError
from education_agent_v2.models.yudao_proxy import YudaoProxyChatModel
from education_agent_v2.ocr import OCRResult, PaddleOCRError, PaddleOCRService
from education_agent_v2.security.policy import RequestContext
from education_agent_v2.whiteboard import (
    ACTION_INSTRUCTIONS,
    CHEMISTRY_OCR_MAX_SIDE,
    CHEMISTRY_OCR_MIN_SIDE,
    STRUCTURED_OUTPUTS,
    VISUAL_ACTIONS,
    _fit_chemistry_ocr_image,
    _parse_model_json,
    _strip_ocr_image_markup,
    analyze_whiteboard_visual,
    execute_whiteboard_intelligence,
    recognize_whiteboard_selection,
)


def test_second_wave_subject_actions_are_registered_in_v2_contracts() -> None:
    assert ACTION_INSTRUCTIONS["CIVICS_CASE_ANALYZE"][0] == "civics.case-analysis"
    assert ACTION_INSTRUCTIONS["INFORMATION_TECH_CODE_EXPLAIN"][0] == (
        "information-technology.code-explain"
    )
    for action, capability in {
        "ARTWORK_ANALYZE": "art.visual-analysis",
        "MUSIC_SCORE_ANALYZE": "music.score-analysis",
        "PE_MOVEMENT_ANALYZE": "physical-education.movement-analysis",
    }.items():
        assert VISUAL_ACTIONS[action][0] == capability
        assert STRUCTURED_OUTPUTS[action][0] == "knowledge-card"
        WhiteboardVisualIntelligenceRequest(
            whiteboardId=1,
            pageNo=1,
            elementIds=["visual-1"],
            imageAttachmentId=2,
            action=action,
        )
    for action in ("CIVICS_CASE_ANALYZE", "INFORMATION_TECH_CODE_EXPLAIN"):
        WhiteboardIntelligenceRequest(
            whiteboardId=1,
            pageNo=1,
            elementIds=["text-1"],
            action=action,
        )


def test_parse_whiteboard_model_json_removes_fence_and_limits_shape() -> None:
    result = _parse_model_json(
        '```json\n{"title":"翻译","content":"人皆有之","keyPoints":["实词"]}\n```',
        "恻隐之心，人皆有之",
        "CHINESE_CLASSICAL_TRANSLATE",
    )
    assert result["title"] == "翻译"
    assert result["keyPoints"] == ["实词"]
    assert result["sourceText"].startswith("恻隐")


def test_parse_whiteboard_model_json_strips_echo_preface() -> None:
    result = _parse_model_json(
        '{"title":"所选内容可见为：化学方程式","content":"所选内容可见为：2H₂ + O₂ → 2H₂O",'
        '"keyPoints":["所选内容可见为：氢气和氧气反应"]}',
        "2H2+O2=2H2O",
        "CHEMISTRY_EQUATION_ANALYZE",
    )
    assert result["title"] == "化学方程式"
    assert result["content"] == "2H₂ + O₂ → 2H₂O"
    assert result["keyPoints"] == ["氢气和氧气反应"]


def test_parse_history_timeline_strips_echo_preface_in_events() -> None:
    result = _parse_model_json(
        '{"title":"工业革命","content":"进程概览","keyPoints":[],'
        '"events":[{"time":"1765年","title":"所选内容可见为：改良蒸汽机","detail":"动力革新"}]}',
        "第一次工业革命",
        "HISTORY_TIMELINE",
    )
    assert result["events"][0]["title"] == "改良蒸汽机"


def test_parse_history_timeline_normalizes_structured_events() -> None:
    result = _parse_model_json(
        '{"title":"工业革命","content":"进程概览","keyPoints":["蒸汽机"],'
        '"events":[{"time":"1765年","title":"改良蒸汽机","detail":"动力革新"},"工厂制形成"],'
        '"background":"市场扩大","impact":"生产力提升"}',
        "第一次工业革命",
        "HISTORY_TIMELINE",
    )
    assert result["events"] == [
        {"time": "1765年", "title": "改良蒸汽机", "detail": "动力革新"},
        {"time": "", "title": "工厂制形成", "detail": ""},
    ]
    assert result["background"] == "市场扩大"


@pytest.mark.parametrize(
    ("action", "payload", "field", "expected", "element_type"),
    [
        (
            "PHYSICS_FORMULA_ANALYZE",
            '{"variables":["v：速度，m/s"]}',
            "variables",
            ["v：速度，m/s"],
            "physics-formula-card",
        ),
        (
            "CHEMISTRY_EQUATION_ANALYZE",
            '{"conditions":["点燃"]}',
            "conditions",
            ["点燃"],
            "chemistry-equation-card",
        ),
        (
            "BIOLOGY_PROCESS_EXPLAIN",
            '{"stages":["吸收光能"]}',
            "stages",
            ["吸收光能"],
            "biology-process-card",
        ),
        (
            "GEOGRAPHY_CONCEPT_EXPLAIN",
            '{"factors":["海陆位置"]}',
            "factors",
            ["海陆位置"],
            "geography-concept-card",
        ),
    ],
)
def test_parse_subject_structured_fields(
    action: str,
    payload: str,
    field: str,
    expected: list[str],
    element_type: str,
) -> None:
    result = _parse_model_json(payload, "选中内容", action)
    assert result[field] == expected
    assert STRUCTURED_OUTPUTS[action][0] == element_type


@pytest.mark.asyncio
async def test_whiteboard_workflow_uses_trusted_java_context_and_agent_v2() -> None:
    class Gateway:
        def __init__(self) -> None:
            self.completed = None

        async def prepare_whiteboard_intelligence(self, _context, payload):
            assert payload["whiteboardId"] == 1
            return {
                "recognizedText": "To be, or not to be.",
                "subjectId": 3,
                "gradeId": 8,
                "semester": 1,
                "knowledgePoints": [{"id": 21, "name": "不定式"}],
            }

        async def invoke_domain(self, method, path, _context, *, parameters):
            assert method == "GET"
            assert path.endswith("school-knowledge")
            assert parameters["topK"] == 20
            assert parameters["subjectId"] == 3
            assert parameters["curriculumGradeId"] == 8
            assert parameters["semester"] == 1
            assert parameters["strictSemantic"] is True
            return [
                {
                    "segmentId": 31,
                    "documentId": 41,
                    "documentName": "英语教材",
                    "content": "to be 可根据语境翻译。",
                }
            ]

        async def complete_whiteboard_intelligence(self, _context, payload):
            self.completed = payload
            return {**payload, "status": "COMPLETED", "logId": 51}

    gateway = Gateway()
    runtime = SimpleNamespace(
        gateway=gateway,
        settings=SimpleNamespace(
            agentic_rag_top_k=20,
            agentic_rag_top_n=5,
            agentic_rag_max_evidence_chars=12000,
        ),
    )

    async def invoke_model(messages, tools=None, context=None):
        assert tools is None
        assert context is not None
        data = json.loads(messages[1].content)
        assert data["sourceText"] == "To be, or not to be."
        assert data["formulaText"] is None and data["deterministicChemistry"] is None
        assert data["subjectId"] == 3 and "英语教材" in data["evidence"]
        return AIMessage(
            content='{"title":"英汉翻译","content":"生存还是毁灭。","keyPoints":["to be"]}'
        )

    runtime._invoke_model = invoke_model
    result = await execute_whiteboard_intelligence(
        runtime,
        RequestContext("secure-token-for-unit-test", 2),
        WhiteboardIntelligenceRequest(
            whiteboardId=1,
            pageNo=1,
            elementIds=["text-1"],
            action="ENGLISH_TRANSLATE",
        ),
    )
    assert result["status"] == "COMPLETED"
    assert gateway.completed["capability"] == "english.translation"
    assert gateway.completed["generatedSpec"]["runtimeVersion"] == "agent-v2"
    assert gateway.completed["citationIds"] == [31]
    assert gateway.completed["knowledgePointIds"] == [21]


@pytest.mark.asyncio
@pytest.mark.parametrize("recognized_text", [
    r"##  $$ Fe + O\_{2} \rightarrow Fe\_{2}O\_{3} $$",
    r"## Fe + O_{2} $ \rightarrow $ Fe_{2}O_{3}",
    r"## \*\*$ Fe + O_{2} \rightarrow Fe_{2}O_{3} $\*\*",
    r"$**Fe + O_{2} \rightarrow Fe_{2}O_{3}**$",
    "已知反应\n" + r"$$\mathrm{Fe}+\mathrm{O_{2}}\longrightarrow\mathrm{Fe_{2}O_{3}} \tag*{(1)}$$",
])
async def test_chemistry_workflow_overrides_model_with_deterministic_balance(recognized_text) -> None:
    class Gateway:
        def __init__(self) -> None:
            self.completed = None

        async def prepare_whiteboard_intelligence(self, _context, _payload):
            return {
                "recognizedText": recognized_text,
                "subjectId": 13,
                "gradeId": 8,
                "semester": 1,
                "knowledgePoints": [],
            }

        async def invoke_domain(self, _method, _path, _context, *, parameters):
            assert parameters["strictSemantic"] is True
            return []

        async def complete_whiteboard_intelligence(self, _context, payload):
            self.completed = payload
            return {**payload, "status": "COMPLETED", "logId": 55}

    gateway = Gateway()
    runtime = SimpleNamespace(
        gateway=gateway,
        settings=SimpleNamespace(
            agentic_rag_top_k=20,
            agentic_rag_top_n=5,
            agentic_rag_max_evidence_chars=12000,
        ),
    )

    async def invoke_model(messages, tools=None, context=None):
        assert tools is None
        assert "4Fe + 3O2" in messages[1].content
        # 模型即使给出错误系数，也必须被确定性工具覆盖。
        return AIMessage(
            content=(
                '{"title":"铁燃烧","content":"生成氧化铁","keyPoints":["氧化反应"],'
                '"balancedEquation":"Fe + O2 → Fe2O3","conservation":"模型猜测"}'
            )
        )

    runtime._invoke_model = invoke_model
    result = await execute_whiteboard_intelligence(
        runtime,
        RequestContext("secure-token-for-unit-test", 1),
        WhiteboardIntelligenceRequest(
            whiteboardId=2,
            pageNo=1,
            elementIds=["equation-1"],
            action="CHEMISTRY_EQUATION_ANALYZE",
        ),
    )
    assert result["status"] == "COMPLETED"
    spec = gateway.completed["generatedSpec"]
    assert spec["balancedEquation"] == "4Fe + 3O2 → 2Fe2O3"
    assert spec["conservation"] == "元素守恒：Fe 4=4；O 6=6"
    assert spec["balanceVerified"] is True
    assert gateway.completed["recognizedText"] == spec["sourceText"] == recognized_text
    assert spec["inputBalanced"] is False
    assert spec["deterministicVersion"] == "chemistry-balancer-v1"
    assert gateway.completed["confidence"] is None
    assert spec["confidenceAvailable"] is False


@pytest.mark.asyncio
@pytest.mark.parametrize(("action", "formula", "field", "expected"), [
    ("PHYSICS_FORMULA_ANALYZE", r"\*\*$U=2\*I$\*\*", "formula", "U=2*I"),
    ("PHYSICS_FORMULA_ANALYZE", r"$\Delta E$ = $m$ · $c^{2}$", "formula", r"\Delta E = m · c^{2}"),
    ("PHYSICS_FORMULA_ANALYZE", r"$$\Delta T \propto Q \tag{1}$$", "formula", r"\Delta T \propto Q"),
    ("CHEMISTRY_EQUATION_ANALYZE", r"**$2H_{2}+O_{2}\rightarrow2H_{2}O$**",
     "balancedEquation", "2H2 + O2 → 2H2O"),
])
async def test_formula_actions_send_exact_source_to_model_and_audit(action, formula, field, expected):
    source = "  **原文**\r\n\r\n" + formula + "\n"
    gateway = SimpleNamespace(
        prepare_whiteboard_intelligence=AsyncMock(return_value={"recognizedText": source}),
        invoke_domain=AsyncMock(return_value=[]),
        complete_whiteboard_intelligence=AsyncMock(side_effect=lambda _, value: value),
    )
    model = AsyncMock(return_value=AIMessage(content='{"title":"示例","content":"讲解","keyPoints":[]}'))
    runtime = SimpleNamespace(gateway=gateway, _invoke_model=model, settings=SimpleNamespace(
        agentic_rag_top_k=20, agentic_rag_top_n=5, agentic_rag_max_evidence_chars=1000,
    ))
    result = await execute_whiteboard_intelligence(
        runtime, RequestContext("whiteboard-test-token-32-chars", 1),
        WhiteboardIntelligenceRequest(whiteboardId=1, pageNo=1, elementIds=["ink"],
                                      action=action, confirmedText=source, formulaText=formula),
    )
    assert result["recognizedText"] == result["generatedSpec"]["sourceText"] == source
    messages = model.await_args.args[0]
    assert [msg.type for msg in messages] == ["system", "human"]
    data = json.loads(messages[1].content)
    assert data["sourceText"] == source and data["formulaText"] == formula
    if action == "CHEMISTRY_EQUATION_ANALYZE":
        assert data["deterministicChemistry"]["balanced_equation"] == expected
    assert result["generatedSpec"][field] == expected


@pytest.mark.asyncio
@pytest.mark.parametrize(("action", "source", "formula"), [
    ("BIOLOGY_PROCESS_EXPLAIN", "呼吸作用\n" + r"\*\*$\mathrm{CO}_{2}\uparrow$\*\*", r"$\mathrm{CO}_{2}\uparrow$"),
    ("GEOGRAPHY_CONCEPT_EXPLAIN", "经度 120°E\t纬度 30°N\r\n比例尺 1∶50 000", None),
    ("INFORMATION_TECH_CODE_EXPLAIN", "if a ** 2 <= b:\n    print('$5', a != 0)", None),
    ("ENGLISH_TRANSLATE", "  Tickets cost $5 and $10.\r\nA * B; \"C:\\\\temp\"  ", None),
])
async def test_subject_symbols_round_trip_in_java_model_proxy_message(action, source, formula):
    gateway = SimpleNamespace(
        prepare_whiteboard_intelligence=AsyncMock(return_value={"recognizedText": source}),
        invoke_domain=AsyncMock(return_value=[]),
        model_chat=AsyncMock(return_value={"content": '{"title":"示例"}'}),
        complete_whiteboard_intelligence=AsyncMock(side_effect=lambda _, value: value),
    )
    runtime = SimpleNamespace(gateway=gateway, _invoke_model=YudaoProxyChatModel(gateway).ainvoke,
                              settings=SimpleNamespace(agentic_rag_top_k=10, agentic_rag_top_n=2,
                                                       agentic_rag_max_evidence_chars=1000))
    context = RequestContext("whiteboard-test-token-32-chars", 1)
    result = await execute_whiteboard_intelligence(
        runtime, context, WhiteboardIntelligenceRequest(whiteboardId=1, pageNo=1, elementIds=["ink"],
                                                        action=action, confirmedText=source, formulaText=formula),
    )
    wire = json.loads(json.dumps(gateway.model_chat.await_args.args[1]))
    assert [message["role"] for message in wire["messages"]] == ["system", "user"]
    assert wire["tools"] == [] and wire["attachmentIds"] == []
    data = json.loads(wire["messages"][1]["content"])
    assert data["sourceText"] == result["recognizedText"] == result["generatedSpec"]["sourceText"] == source
    assert data["formulaText"] == formula and data["action"] == action


@pytest.mark.asyncio
async def test_physics_preserves_ocr_formula_and_latex_rows_instead_of_model_rewriting() -> None:
    source = r"$$ \begin{aligned}\overline{v}&=\frac{v\_{0}+v\_{t}}{2}\\ s&=\overline{v}t\end{aligned} $$"
    expected = r"\begin{aligned}\overline{v}&=\frac{v_{0}+v_{t}}{2}\\ s&=\overline{v}t\end{aligned}"
    gateway = SimpleNamespace(
        prepare_whiteboard_intelligence=AsyncMock(return_value={"recognizedText": source}),
        invoke_domain=AsyncMock(return_value=[]),
        complete_whiteboard_intelligence=AsyncMock(side_effect=lambda _, value: value),
    )
    runtime = SimpleNamespace(
        gateway=gateway,
        settings=SimpleNamespace(
            agentic_rag_top_k=20, agentic_rag_top_n=5, agentic_rag_max_evidence_chars=1000,
        ),
        _invoke_model=AsyncMock(return_value=AIMessage(content='{"formula":"v=s/t"}')),
    )
    result = await execute_whiteboard_intelligence(
        runtime,
        RequestContext("whiteboard-test-token-32-chars", 1),
        WhiteboardIntelligenceRequest(
            whiteboardId=3, pageNo=1, elementIds=["pen"], action="PHYSICS_FORMULA_ANALYZE",
        ),
    )
    assert result["recognizedText"] == source
    assert result["generatedSpec"]["formula"] == expected


def _png(width: int, height: int) -> bytes:
    image_module = pytest.importorskip("PIL.Image")
    buffer = BytesIO()
    image_module.new("RGB", (width, height), "white").save(buffer, format="PNG")
    return buffer.getvalue()


def test_chemistry_ocr_image_is_scaled_proportionally_without_cropping() -> None:
    original = _png(2340, 642)
    resized, metadata = _fit_chemistry_ocr_image(original)
    image_module = pytest.importorskip("PIL.Image")
    with image_module.open(BytesIO(resized)) as image:
        assert max(image.size) == CHEMISTRY_OCR_MAX_SIDE
        assert image.size == (1200, 329)
    assert metadata == {
        "originalSize": [2340, 642],
        "sentSize": [1200, 329],
        "resized": True,
    }


def test_chemistry_ocr_image_upscales_small_selection_and_keeps_normal_size() -> None:
    small, small_metadata = _fit_chemistry_ocr_image(_png(500, 200))
    image_module = pytest.importorskip("PIL.Image")
    with image_module.open(BytesIO(small)) as image:
        assert max(image.size) == CHEMISTRY_OCR_MIN_SIDE
        assert image.size == (600, 240)
    assert small_metadata["resized"] is True

    normal = _png(1000, 300)
    unchanged, normal_metadata = _fit_chemistry_ocr_image(normal)
    assert unchanged == normal
    assert normal_metadata["resized"] is False
    assert normal_metadata["sentSize"] == [1000, 300]


def test_chemistry_ocr_image_resize_falls_back_for_non_image_content() -> None:
    content = b"not an image"
    unchanged, metadata = _fit_chemistry_ocr_image(content)
    assert unchanged == content
    assert metadata == {}


def test_whiteboard_ocr_reads_image_blocks_and_unwraps_image_markup() -> None:
    options = PaddleOCRService._options(True, True, "formula")
    assert options is not None and options["useOcrForImageBlock"] is True
    image_block = (
        '<div style="text-align: center;">'
        '<img src="imgs/img_in_image_box_8_15_1748_597.jpg" alt="Image" width="99%" />\n\n'
        'electron\n\n</div>\n'
    )
    assert _strip_ocr_image_markup(image_block) == "electron"
    assert _strip_ocr_image_markup(
        '<div style="text-align: center;"><img src="x.jpg" /></div>'
    ) == ""
    # 数学比较符号和普通尖括号不能被当成 HTML。
    assert _strip_ocr_image_markup("x<2") == "x<2"


@pytest.mark.asyncio
async def test_handwriting_rejects_image_only_ocr_without_creating_card() -> None:
    async def recognize_models(_attachments, **_kwargs):
        markup = (
            '<div style="text-align: center;">'
            '<img src="imgs/img_in_image_box_8_15_1748_597.jpg" alt="Image" width="99%" />'
            "</div>"
        )
        return [OCRResult(
            41, "selection.png", markup, "PaddleOCR-VL-1.6",
            ({"pageNo": 1, "markdown": markup,
              "blocks": [{"label": "image", "content": markup}]},),
        )], []

    async def complete(_context, payload):
        return payload

    ocr = SimpleNamespace(configured=True, recognize_models=AsyncMock(side_effect=recognize_models))
    gateway = SimpleNamespace(
        prepare_whiteboard_intelligence=AsyncMock(return_value={}),
        attachments=AsyncMock(return_value=[{
            "kind": "IMAGE", "name": "selection.png", "mimeType": "image/png",
        }]),
        attachment_file=AsyncMock(return_value=b"authorized image"),
        model_chat=AsyncMock(),
        complete_whiteboard_intelligence=AsyncMock(side_effect=complete),
    )
    runtime = SimpleNamespace(
        gateway=gateway, ocr_service=ocr,
        settings=SimpleNamespace(
            whiteboard_recognition_timeout_seconds=5,
            ocr_consensus_enabled=False,
        ),
    )
    payload = WhiteboardRecognitionRequest(
        whiteboardId=3, pageNo=1, elementIds=["pen"], imageAttachmentId=41,
        targetAction="ENGLISH_TRANSLATE",
    )
    with pytest.raises(ValueError, match="重新框选"):
        await recognize_whiteboard_selection(
            runtime, RequestContext("whiteboard-test-token-32-chars", 1), payload,
        )
    gateway.complete_whiteboard_intelligence.assert_not_called()


@pytest.mark.asyncio
async def test_chemistry_recognition_sends_resized_image_and_audits_it() -> None:
    captured_sizes: list[tuple[int, int]] = []

    async def recognize_models(attachments, **_kwargs):
        image_module = pytest.importorskip("PIL.Image")
        with image_module.open(BytesIO(attachments[0].content)) as image:
            captured_sizes.append(image.size)
        return [OCRResult(
            41, "selection.png", r"$$2H_{2}+O_{2}\rightarrow2H_{2}O$$",
            "PaddleOCR-VL-1.6",
            ({
                "pageNo": 1,
                "markdown": r"$$2H_{2}+O_{2}\rightarrow2H_{2}O$$",
                "blocks": [{
                    "label": "display_formula",
                    "content": r"2H_{2}+O_{2}\rightarrow2H_{2}O",
                }],
            },),
        )], []

    gateway = SimpleNamespace(
        prepare_whiteboard_intelligence=AsyncMock(return_value={}),
        attachments=AsyncMock(return_value=[{
            "kind": "IMAGE", "name": "selection.png", "mimeType": "image/png",
        }]),
        attachment_file=AsyncMock(return_value=_png(2400, 600)),
        complete_whiteboard_intelligence=AsyncMock(side_effect=lambda _, payload: payload),
    )
    runtime = SimpleNamespace(
        gateway=gateway,
        ocr_service=SimpleNamespace(
            configured=True, recognize_models=AsyncMock(side_effect=recognize_models),
        ),
        settings=SimpleNamespace(whiteboard_recognition_timeout_seconds=5),
    )
    context = RequestContext("whiteboard-test-token-32-chars", 1)

    chemistry = await recognize_whiteboard_selection(
        runtime, context, WhiteboardRecognitionRequest(
            whiteboardId=3, pageNo=1, elementIds=["pen"], imageAttachmentId=41,
            targetAction="CHEMISTRY_EQUATION_ANALYZE",
        ),
    )
    assert captured_sizes == [(1200, 300)]
    assert chemistry["generatedSpec"]["ocrInput"] == {
        "originalSize": [2400, 600],
        "sentSize": [1200, 300],
        "resized": True,
    }
    assert chemistry["generatedSpec"]["imageAttachmentId"] == 41
    assert chemistry["recognizedText"] == r"$$2H_{2} + O_{2} \rightarrow 2H_{2}O$$"

    await recognize_whiteboard_selection(
        runtime, context, WhiteboardRecognitionRequest(
            whiteboardId=3, pageNo=1, elementIds=["pen"], imageAttachmentId=41,
            targetAction="CHINESE_TEXT_EXPLAIN",
        ),
    )
    assert captured_sizes[-1] == (2400, 600)


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("target_action", "formula_mode", "text", "expected_text", "expected_blocks"),
    [
        (
            "MATH_FUNCTION_GRAPH", True, "##  $ y = 3x + 2 $",
            "$y = 3x + 2$", ["y = 3x + 2"],
        ),
        (
            "PHYSICS_FORMULA_ANALYZE", True,
            r"$$ \overline{v}=\frac{v\_{0}+v\_{t}}{2} $$",
            r"$$\overline{v}=\frac{v_{0}+v_{t}}{2}$$",
            [r"\overline{v}=\frac{v_{0}+v_{t}}{2}"],
        ),
        (
            "CHEMISTRY_EQUATION_ANALYZE", True,
            r"$$ 2N a O H+C u S O\_{4}=C u(O H)\_{2}\downarrow+N a\_{2}S O\_{4} $$",
            r"$$2NaOH + CuSO_{4} \rightarrow Cu(OH)_{2}\downarrow + Na_{2}SO_{4}$$",
            [r"2NaOH + CuSO_{4} \rightarrow Cu(OH)_{2}\downarrow + Na_{2}SO_{4}"],
        ),
        ("CHINESE_TEXT_EXPLAIN", False, "床前明月光\n\n疑是地上霜", "床前明月光\n\n疑是地上霜", []),
        ("ENGLISH_TRANSLATE", False, "It costs $10.", "It costs $10.", []),
        (
            "BIOLOGY_PROCESS_EXPLAIN", True, r"呼吸作用：$\mathrm{CO}_{2}$",
            r"呼吸作用：$CO_{2}$", [],
        ),
    ],
)
@pytest.mark.parametrize("paddle_outcome", ["success", "timeout", "error", "empty"])
async def test_handwriting_routes_by_action_without_calling_chat(
    target_action, formula_mode, text, expected_text, expected_blocks, paddle_outcome,
):
    cancelled = False
    formula_block = text.split("##  ")[-1] if formula_mode else text
    pages = ({
        "pageNo": 1,
        "markdown": text,
        "blocks": [
            {"label": "inline_formula" if target_action == "BIOLOGY_PROCESS_EXPLAIN" else
                      "display_formula" if formula_mode else "text", "content": formula_block},
            {"label": "formula_number", "content": "(1)"},
        ],
    },)

    async def recognize_models(attachments, *, models, preserve_pages, poll_interval):
        nonlocal cancelled
        assert attachments[0].content == b"authorized image"
        assert len(models) == 1
        assert models[0].document_layout is True
        assert models[0].model == "PaddleOCR-VL-1.6"
        assert preserve_pages is True and poll_interval == 0.5
        if paddle_outcome == "timeout":
            try:
                await asyncio.sleep(60)
            finally:
                cancelled = True
        if paddle_outcome == "error":
            raise PaddleOCRError("provider rejected the task")
        if paddle_outcome == "empty":
            return [], []
        return [OCRResult(41, "selection.png", text, "PaddleOCR-VL-1.6", pages)], []

    async def complete(_context, payload):
        return payload

    ocr = SimpleNamespace(configured=True, recognize_models=AsyncMock(side_effect=recognize_models))
    gateway = SimpleNamespace(
        prepare_whiteboard_intelligence=AsyncMock(return_value={}),
        attachments=AsyncMock(return_value=[{
            "kind": "IMAGE", "name": "selection.png", "mimeType": "image/png",
        }]),
        attachment_file=AsyncMock(return_value=b"authorized image"),
        model_chat=AsyncMock(),
        complete_whiteboard_intelligence=AsyncMock(side_effect=complete),
    )
    runtime = SimpleNamespace(
        gateway=gateway, ocr_service=ocr,
        settings=SimpleNamespace(
            whiteboard_recognition_timeout_seconds=0.03,
            ocr_consensus_enabled=False,
        ),
    )
    context = RequestContext("whiteboard-test-token-32-chars", 1)
    payload = WhiteboardRecognitionRequest(
        whiteboardId=3, pageNo=1, elementIds=["pen"], imageAttachmentId=41, targetAction=target_action,
        includeFormulas=(target_action == "BIOLOGY_PROCESS_EXPLAIN"),
    )
    if paddle_outcome == "success":
        result = await recognize_whiteboard_selection(runtime, context, payload)
        assert result["recognizedText"] == expected_text
        spec = result["generatedSpec"]
        assert spec["confidenceAvailable"] is False
        assert spec["recognitionSource"] == "paddleocr-api"
        assert spec["normalizationVersion"] == "ocr-normalize-v1"
        assert spec["ocrPages"][0]["markdown"] == expected_text
        assert spec["ocrPages"][0]["blocks"][0]["content"]
        assert spec["ocrPages"][0]["blocks"][-1]["label"] == "formula_number"
        assert spec.get("formulaBlocks") == (expected_blocks or None)
        gateway.complete_whiteboard_intelligence.assert_awaited_once()
    else:
        with pytest.raises(ValueError, match="重新框选|稍后重试|识别"):
            await recognize_whiteboard_selection(runtime, context, payload)
        gateway.complete_whiteboard_intelligence.assert_not_called()
    gateway.prepare_whiteboard_intelligence.assert_awaited_once_with(
        context, {"whiteboardId": 3, "pageNo": 1, "elementIds": ["pen"],
                  "action": "HANDWRITING_RECOGNIZE", "targetAction": target_action},
    )
    ocr.recognize_models.assert_awaited_once()
    gateway.model_chat.assert_not_called()
    assert cancelled is (paddle_outcome == "timeout")


@pytest.mark.asyncio
async def test_handwriting_does_not_fallback_if_attachment_access_is_denied():
    ocr = SimpleNamespace(configured=True, recognize=AsyncMock())
    gateway = SimpleNamespace(
        prepare_whiteboard_intelligence=AsyncMock(return_value={}),
        attachments=AsyncMock(return_value=[{
            "kind": "IMAGE", "name": "selection.png", "mimeType": "image/png",
        }]),
        attachment_file=AsyncMock(side_effect=YudaoGatewayError("无权访问附件", 403)),
        model_chat=AsyncMock(),
        complete_whiteboard_intelligence=AsyncMock(),
    )
    with pytest.raises(YudaoGatewayError, match="无权访问附件"):
        await recognize_whiteboard_selection(
            SimpleNamespace(gateway=gateway, ocr_service=ocr),
            RequestContext("whiteboard-test-token-32-chars", 1),
            WhiteboardRecognitionRequest(
                whiteboardId=3, pageNo=1, elementIds=["pen"],
                imageAttachmentId=41, targetAction="MATH_FUNCTION_GRAPH",
            ),
        )
    ocr.recognize.assert_not_called()
    gateway.model_chat.assert_not_called()
    gateway.complete_whiteboard_intelligence.assert_not_called()


@pytest.mark.asyncio
async def test_handwriting_unconfigured_requests_correction_without_chat():
    gateway = SimpleNamespace(
        prepare_whiteboard_intelligence=AsyncMock(return_value={}),
        complete_whiteboard_intelligence=AsyncMock(),
        model_chat=AsyncMock(),
    )
    with pytest.raises(ValueError, match="未配置.*管理员"):
        await recognize_whiteboard_selection(
            SimpleNamespace(gateway=gateway),
            RequestContext("whiteboard-test-token-32-chars", 1),
            WhiteboardRecognitionRequest(
                whiteboardId=3, pageNo=1, elementIds=["pen"],
                imageAttachmentId=41, targetAction="MATH_FUNCTION_GRAPH",
            ),
        )
    gateway.complete_whiteboard_intelligence.assert_not_called()
    gateway.model_chat.assert_not_called()


@pytest.mark.asyncio
async def test_circuit_visual_workflow_reauthorizes_image_and_records_structured_result() -> None:
    class Gateway:
        def __init__(self) -> None:
            self.completed = None

        async def prepare_whiteboard_intelligence(self, _context, payload):
            assert payload["action"] == "PHYSICS_CIRCUIT_ANALYZE"
            return {"subjectId": 12, "gradeId": 8, "semester": 1, "knowledgePoints": []}

        async def model_chat(self, _context, payload):
            assert payload["attachmentIds"] == [51]
            assert payload["visionRequired"] is True
            return {
                "content": '{"title":"串联电路","content":"两灯串联",'
                '"recognizedText":"电源、开关和两盏灯串联","confidence":91,"keyPoints":["电流相等"],'
                '"circuitType":"串联","principle":"各处电流相等",'
                '"components":["电源","开关","灯泡L1","灯泡L2"],'
                '"connections":["电源-开关-L1-L2-电源"],"safetyNotes":["避免短路"],'
                '"annotations":[{"label":"电源","x":0.08,"y":0.65,"confidence":96},'
                '{"label":"越界标注","x":1.2,"y":-0.1,"confidence":110},'
                '{"label":"无坐标","x":"bad","y":0.5}]}',
                "model": "qwen3-vl:4b-instruct",
                "platform": "Ollama",
            }

        async def invoke_domain(self, method, path, _context, *, parameters):
            assert method == "GET"
            assert path.endswith("school-knowledge")
            assert parameters["strictSemantic"] is True
            return []

        async def complete_whiteboard_intelligence(self, _context, payload):
            self.completed = payload
            return {**payload, "status": "COMPLETED", "logId": 71}

    gateway = Gateway()
    runtime = SimpleNamespace(
        gateway=gateway,
        settings=SimpleNamespace(
            agentic_rag_top_k=20,
            agentic_rag_top_n=5,
            agentic_rag_max_evidence_chars=12000,
        ),
    )
    result = await analyze_whiteboard_visual(
        runtime,
        RequestContext("secure-token-for-unit-test", 1),
        WhiteboardVisualIntelligenceRequest(
            whiteboardId=7,
            pageNo=1,
            elementIds=["wire-1"],
            imageAttachmentId=51,
            action="PHYSICS_CIRCUIT_ANALYZE",
        ),
    )

    assert result["status"] == "COMPLETED"
    assert gateway.completed["capability"] == "physics.circuit-analysis"
    assert gateway.completed["generatedSpec"]["elementType"] == "physics-circuit-card"
    assert gateway.completed["generatedSpec"]["components"] == ["电源", "开关", "灯泡L1", "灯泡L2"]
    assert gateway.completed["generatedSpec"]["annotations"] == [
        {"label": "电源", "x": 0.08, "y": 0.65, "confidence": 96},
        {"label": "越界标注", "x": 1.0, "y": 0.0, "confidence": 100},
    ]
    assert gateway.completed["generatedSpec"]["visionModel"] == "qwen3-vl:4b-instruct"
    assert gateway.completed["generatedSpec"]["confidenceAvailable"] is False
    assert "confidence" not in gateway.completed["generatedSpec"]
    assert gateway.completed["confidence"] is None
