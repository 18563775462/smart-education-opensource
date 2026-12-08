package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardIntelligenceCompleteReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardIntelligenceReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardIntelligenceLogDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardPageDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduKnowledgePointMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduSubjectMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardIntelligenceLogMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardPageMapper;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduWhiteboardIntelligenceServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduWhiteboardIntelligenceService service;
    @Mock private EduWhiteboardService whiteboardService;
    @Mock private EduWhiteboardPageMapper pageMapper;
    @Mock private EduWhiteboardIntelligenceLogMapper logMapper;
    @Mock private EduKnowledgePointMapper knowledgePointMapper;
    @Mock private EduSubjectMapper subjectMapper;
    @Mock private EduDataScopeService dataScopeService;

    @Test
    void executeFunctionGraphRehydratesSelectionAndNormalizesExpression() {
        EduWhiteboardDO board = new EduWhiteboardDO().setId(1L).setSchoolId(7L);
        EduWhiteboardPageDO page = new EduWhiteboardPageDO().setWhiteboardId(1L).setPageNo(1)
                .setContentJson("[{\"id\":\"text-1\",\"type\":\"text\",\"text\":\"y=x的平方+1\"}]");
        when(whiteboardService.getEditableForIntelligence(1L)).thenReturn(board);
        when(pageMapper.selectListByWhiteboardId(1L)).thenReturn(List.of(page));
        EduWhiteboardIntelligenceReqVO request = request("text-1");

        TenantContextHolder.setTenantId(2L);
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(99L);
            var result = service.execute(request);
            assertEquals("COMPLETED", result.getStatus());
            assertEquals("y=x的平方+1", result.getRecognizedText());
            assertEquals("x^2+1", result.getGeneratedSpec().get("expression"));
            assertEquals("function-graph", result.getGeneratedSpec().get("elementType"));
            assertEquals("math.function-graph", result.getCapability());
            verify(logMapper).insert(argThat((EduWhiteboardIntelligenceLogDO log) ->
                    log.getWhiteboardId().equals(1L) && log.getOperatorUserId().equals(99L)
                            && log.getRuntimeVersion().equals("deterministic") && log.getStatus().equals(1)));
        } finally {
            TenantContextHolder.clear();
        }
    }


    @Test
    void normalizesLatexRootsWithOptionalIndexFromOcr() {
        // 飞桨官方输出 \sqrt[2]{3x^{2}+6}：带可选根指数的根号此前会解析失败。
        when(whiteboardService.getEditableForIntelligence(1L)).thenReturn(new EduWhiteboardDO().setId(1L).setSchoolId(7L));
        when(pageMapper.selectListByWhiteboardId(1L)).thenReturn(List.of(new EduWhiteboardPageDO().setPageNo(1)
                .setContentJson("[{\"id\":\"text-1\",\"type\":\"text\",\"text\":\"x\"}]")));
        EduWhiteboardIntelligenceReqVO request = request("text-1");
        request.setConfirmedText("y=\\sqrt[2]{3x^{2}+6}");
        TenantContextHolder.setTenantId(1L);
        try {
            var result = service.execute(request);
            assertEquals("COMPLETED", result.getStatus());
            assertEquals("sqrt(3x^(2)+6)", result.getGeneratedSpec().get("expression"));
        } finally {
            TenantContextHolder.clear();
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"x^2+y^2=25", "y>=x^2", "x=cos(t);y=sin(t)",
            "r=2sin(theta)", "y={x<0:-x;x>=0:x}", "sqrt(x)", "y=x²+2x", "sin(x);cos(x)"})
    void acceptsMathematicalRelationsWithoutForcingYEquals(String expression) {
        when(whiteboardService.getEditableForIntelligence(1L)).thenReturn(new EduWhiteboardDO().setId(1L).setSchoolId(7L));
        when(pageMapper.selectListByWhiteboardId(1L)).thenReturn(List.of(new EduWhiteboardPageDO().setPageNo(1)
                .setContentJson("[{\"id\":\"text-1\",\"type\":\"text\",\"text\":\"x\"}]")));
        var request = request("text-1");
        request.setConfirmedText(expression);
        TenantContextHolder.setTenantId(1L);
        try {
            var result = service.execute(request);
            assertEquals("COMPLETED", result.getStatus());
            assertEquals("relations-v2", result.getGeneratedSpec().get("graphVersion"));
            assertEquals(expression, result.getRecognizedText());
            if (expression.contains("²")) assertEquals("x^2+2x", result.getGeneratedSpec().get("expression"));
        } finally { TenantContextHolder.clear(); }
    }

    @Test
    void executeGraphsOcrMarkdownAndCompleteRowsWithoutChangingTheInput() {
        when(whiteboardService.getEditableForIntelligence(1L)).thenReturn(new EduWhiteboardDO().setId(1L).setSchoolId(7L));
        when(pageMapper.selectListByWhiteboardId(1L)).thenReturn(List.of(new EduWhiteboardPageDO().setPageNo(1)
                .setContentJson("[{\"id\":\"pen-1\",\"type\":\"pen\"}]")));
        var request = request("pen-1");
        TenantContextHolder.setTenantId(1L);
        try {
            request.setConfirmedText("##  $ y = 3x + 2 $");
            assertEquals("3x+2", service.execute(request).getGeneratedSpec().get("expression"));
            request.setConfirmedText("## y = 3x + 2");
            assertEquals("3x+2", service.execute(request).getGeneratedSpec().get("expression"));
            request.setConfirmedText("$$ \\left\\{\\begin{array}{l}x+y=5\\\\ x-y=1\\end{array}\\right. $$");
            assertEquals("x+y=5\nx-y=1", service.execute(request).getGeneratedSpec().get("expression"));
            request.setConfirmedText("$y=x$" + "\n\n" + "\\[y\\leq x+2\\]");
            assertEquals("y=x\ny<=x+2", service.execute(request).getGeneratedSpec().get("expression"));
            request.setConfirmedText("$$ \\begin{aligned}y&=x+1\\\\ &=3\\end{aligned} $$");
            assertThrows(RuntimeException.class, () -> service.execute(request));
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Test
    void preservesMathSourceAndNormalizesOnlyUnambiguousGraphNotation() {
        when(whiteboardService.getEditableForIntelligence(1L)).thenReturn(new EduWhiteboardDO().setId(1L));
        when(pageMapper.selectListByWhiteboardId(1L)).thenReturn(List.of(new EduWhiteboardPageDO()
                .setPageNo(1).setContentJson("[{\"id\":\"text-1\",\"type\":\"text\",\"text\":\"  y=x⁻¹²\\r\\n\"}]")));
        var request = request("text-1");
        TenantContextHolder.setTenantId(1L);
        try {
            var typed = service.execute(request);
            assertEquals("  y=x⁻¹²\r\n", typed.getRecognizedText());
            assertEquals("x^(-12)", typed.getGeneratedSpec().get("expression"));
            String source = "## **已知一次函数：**\r\n\r\n$Ｙ = \\dfrac{１}{２}\\,⋅𝑥⁴+1\\tag{3.1}$";
            request.setConfirmedText(source);
            var result = service.execute(request);
            assertEquals(source, result.getRecognizedText());
            assertEquals("((1)/(2))*x^4+1", result.getGeneratedSpec().get("expression"));
            request.setConfirmedText("$y=2(1)\\tag*{(3-1)}$");
            assertEquals("2(1)", service.execute(request).getGeneratedSpec().get("expression"));
            request.setConfirmedText("$x\\leq2$");
            assertEquals("x<=2", service.execute(request).getGeneratedSpec().get("expression"));
            request.setConfirmedText("$\\boldsymbol{y}=\\boldsymbol{x}^{2}+\\boldsymbol{1}$");
            assertEquals("x^(2)+1", service.execute(request).getGeneratedSpec().get("expression"));
            for (String ambiguous : List.of("$y=x₁$", "当 x＞0 时\n$y=x$", "$y=x$（定义域 x≥0）")) {
                request.setConfirmedText(ambiguous);
                assertThrows(RuntimeException.class, () -> service.execute(request));
            }
        } finally { TenantContextHolder.clear(); }
    }

    @Test
    void acceptsDegreeNotationForGraphExpressions() {
        when(whiteboardService.getEditableForIntelligence(1L)).thenReturn(new EduWhiteboardDO().setId(1L));
        when(pageMapper.selectListByWhiteboardId(1L)).thenReturn(List.of(new EduWhiteboardPageDO()
                .setPageNo(1).setContentJson("[{\"id\":\"pen-1\",\"type\":\"pen\"}]")));
        var request = request("pen-1");
        TenantContextHolder.setTenantId(1L);
        try {
            request.setConfirmedText("sin60度");
            assertEquals("sin60°", service.execute(request).getGeneratedSpec().get("expression"));
            request.setConfirmedText("$\\sin60^{\\circ}$");
            assertEquals("sin60°", service.execute(request).getGeneratedSpec().get("expression"));
        } finally { TenantContextHolder.clear(); }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"*y=2*x*", "**$y=2*x$**",
            "\\*y=2\\*x\\*", "## \\*\\*$y=2*x$\\*\\*", "$**y=2*x**$", "***y=2*x***"})
    void usesStarWrappedFormulaForGraphAndKeepsCompleteSource(String formula) {
        when(whiteboardService.getEditableForIntelligence(1L)).thenReturn(new EduWhiteboardDO().setId(1L));
        when(pageMapper.selectListByWhiteboardId(1L)).thenReturn(List.of(new EduWhiteboardPageDO()
                .setPageNo(1).setContentJson("[{\"id\":\"pen-1\",\"type\":\"pen\"}]")));
        var request = request("pen-1");
        String source = "\n**题目**\r\n\r\n" + formula + "  \n";
        request.setConfirmedText(source);
        request.setFormulaText(formula);
        TenantContextHolder.setTenantId(1L);
        try {
            var result = service.execute(request);
            assertEquals(source, result.getRecognizedText());
            assertEquals(source, result.getGeneratedSpec().get("sourceText"));
            assertEquals("2*x", result.getGeneratedSpec().get("expression"));
            verify(logMapper).insert(argThat((EduWhiteboardIntelligenceLogDO log) -> source.equals(log.getRequestText())));
            request.setFormulaText(null);
            request.setConfirmedText(formula);
            assertEquals("2*x", service.execute(request).getGeneratedSpec().get("expression"));
        } finally { TenantContextHolder.clear(); }
    }

    @Test
    void executeRejectsElementIdNotStoredOnCurrentPage() {
        when(whiteboardService.getEditableForIntelligence(1L)).thenReturn(
                new EduWhiteboardDO().setId(1L).setSchoolId(7L));
        when(pageMapper.selectListByWhiteboardId(1L)).thenReturn(List.of(
                new EduWhiteboardPageDO().setPageNo(1).setContentJson("[]")));
        assertThrows(RuntimeException.class, () -> service.execute(request("forged-element")));
    }

    @Test
    void prepareHandwritingRecognitionAllowsStrokeOnlySelection() {
        EduWhiteboardDO board = new EduWhiteboardDO().setId(1L).setSchoolId(7L);
        EduWhiteboardPageDO page = new EduWhiteboardPageDO().setWhiteboardId(1L).setPageNo(1)
                .setContentJson("[{\"id\":\"pen-1\",\"type\":\"pen\",\"points\":[1,2,3,4]}]");
        when(whiteboardService.getEditableForIntelligence(1L)).thenReturn(board);
        when(pageMapper.selectListByWhiteboardId(1L)).thenReturn(List.of(page));
        EduWhiteboardIntelligenceReqVO request = request("pen-1");
        request.setAction(EduWhiteboardIntelligenceService.ACTION_HANDWRITING_RECOGNIZE);

        var result = service.prepare(request);

        assertEquals("PREPARED", result.getStatus());
        assertEquals("vision.handwriting-ocr", result.getCapability());
        assertEquals("", result.getRecognizedText());
        assertNull(result.getConfidence());
        assertEquals(List.of("pen-1"), result.getSourceElementIds());
    }

    @Test
    void completeDoesNotPersistAConfidenceWhenTheProviderMarksItUnavailable() {
        when(whiteboardService.getEditableForIntelligence(1L)).thenReturn(new EduWhiteboardDO().setId(1L).setSchoolId(7L));
        when(pageMapper.selectListByWhiteboardId(1L)).thenReturn(List.of(
                new EduWhiteboardPageDO().setPageNo(1).setContentJson("[{\"id\":\"pen-1\",\"type\":\"pen\"}]")));
        var request = new EduWhiteboardIntelligenceCompleteReqVO();
        request.setWhiteboardId(1L);
        request.setPageNo(1);
        request.setElementIds(List.of("pen-1"));
        request.setAction(EduWhiteboardIntelligenceService.ACTION_HANDWRITING_RECOGNIZE);
        request.setCapability("vision.handwriting-ocr");
        request.setRecognizedText("x²");
        request.setConfidence(0); // Older clients used 0 as a sentinel.
        request.setGeneratedSpec(Map.of("confidenceAvailable", false));
        TenantContextHolder.setTenantId(1L);
        try {
            var result = service.complete(request);
            assertNull(result.getConfidence());
            verify(logMapper).insert(argThat((EduWhiteboardIntelligenceLogDO log) -> log.getConfidence() == null));
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Test
    void prepareCircuitVisionAllowsDrawingOnlySelection() {
        EduWhiteboardDO board = new EduWhiteboardDO().setId(1L).setSchoolId(7L);
        EduWhiteboardPageDO page = new EduWhiteboardPageDO().setWhiteboardId(1L).setPageNo(1)
                .setContentJson("[{\"id\":\"wire-1\",\"type\":\"line\",\"points\":[1,2,3,4]}]");
        when(whiteboardService.getEditableForIntelligence(1L)).thenReturn(board);
        when(pageMapper.selectListByWhiteboardId(1L)).thenReturn(List.of(page));
        EduWhiteboardIntelligenceReqVO request = request("wire-1");
        request.setAction("PHYSICS_CIRCUIT_ANALYZE");

        var result = service.prepare(request);

        assertEquals("PREPARED", result.getStatus());
        assertEquals("physics.circuit-analysis", result.getCapability());
        assertEquals("", result.getRecognizedText());
    }

    @Test
    void prepareSecondWaveSubjectActionsRemainAgentV2Only() {
        EduWhiteboardDO board = new EduWhiteboardDO().setId(1L).setSchoolId(7L).setSubjectId(31L);
        EduWhiteboardPageDO page = new EduWhiteboardPageDO().setWhiteboardId(1L).setPageNo(1)
                .setContentJson("[{\"id\":\"case-1\",\"type\":\"text\",\"text\":\"未成年人网络保护案例\"},"
                        + "{\"id\":\"art-1\",\"type\":\"image\",\"src\":\"https://example.test/art.png\"}]");
        when(whiteboardService.getEditableForIntelligence(1L)).thenReturn(board);
        when(pageMapper.selectListByWhiteboardId(1L)).thenReturn(List.of(page));
        when(subjectMapper.selectById(31L)).thenReturn(
                new EduSubjectDO().setId(31L).setSchoolId(7L).setName("道德与法治"));
        when(subjectMapper.selectById(32L)).thenReturn(
                new EduSubjectDO().setId(32L).setSchoolId(7L).setName("美术"));

        EduWhiteboardIntelligenceReqVO civics = request("case-1");
        civics.setAction("CIVICS_CASE_ANALYZE");
        assertEquals("civics.case-analysis", service.prepare(civics).getCapability());

        board.setSubjectId(32L);
        EduWhiteboardIntelligenceReqVO artwork = request("art-1");
        artwork.setAction("ARTWORK_ANALYZE");
        var result = service.prepare(artwork);
        assertEquals("art.visual-analysis", result.getCapability());
        assertEquals("", result.getRecognizedText());

        artwork.setAction("MUSIC_SCORE_ANALYZE");
        assertThrows(RuntimeException.class, () -> service.prepare(artwork));
    }

    private EduWhiteboardIntelligenceReqVO request(String elementId) {
        EduWhiteboardIntelligenceReqVO request = new EduWhiteboardIntelligenceReqVO();
        request.setWhiteboardId(1L);
        request.setPageNo(1);
        request.setElementIds(List.of(elementId));
        request.setAction(EduWhiteboardIntelligenceService.ACTION_MATH_FUNCTION_GRAPH);
        return request;
    }
}
