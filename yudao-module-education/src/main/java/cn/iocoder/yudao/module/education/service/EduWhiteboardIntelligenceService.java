package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduKnowledgePointListReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardIntelligenceCompleteReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardIntelligenceReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardIntelligenceRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduKnowledgePointDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardIntelligenceLogDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardPageDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduKnowledgePointMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduSubjectMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardIntelligenceLogMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardPageMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.WHITEBOARD_INTELLIGENCE_ACTION_UNSUPPORTED;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.WHITEBOARD_INTELLIGENCE_SOURCE_INVALID;

/** 白板知识联动的信任边界、确定性工具和执行审计。 */
@Service
public class EduWhiteboardIntelligenceService {

    public static final String ACTION_MATH_FUNCTION_GRAPH = "MATH_FUNCTION_GRAPH";
    public static final String ACTION_HANDWRITING_RECOGNIZE = "HANDWRITING_RECOGNIZE";
    private static final Set<String> VISUAL_AGENT_V2_ACTIONS = Set.of(
            "PHYSICS_CIRCUIT_ANALYZE", "CHEMISTRY_APPARATUS_ANALYZE",
            "BIOLOGY_DIAGRAM_ANALYZE", "GEOGRAPHY_MAP_ANALYZE",
            "ARTWORK_ANALYZE", "MUSIC_SCORE_ANALYZE", "PE_MOVEMENT_ANALYZE");
    private static final Set<String> AGENT_V2_ACTIONS = Set.of(
            ACTION_HANDWRITING_RECOGNIZE,
            "CHINESE_CLASSICAL_TRANSLATE", "CHINESE_TEXT_EXPLAIN",
            "ENGLISH_TRANSLATE", "ENGLISH_GRAMMAR_ANALYZE",
            "PHYSICS_FORMULA_ANALYZE", "CHEMISTRY_EQUATION_ANALYZE",
            "BIOLOGY_PROCESS_EXPLAIN", "HISTORY_TIMELINE", "GEOGRAPHY_CONCEPT_EXPLAIN",
            "PHYSICS_CIRCUIT_ANALYZE", "CHEMISTRY_APPARATUS_ANALYZE",
            "BIOLOGY_DIAGRAM_ANALYZE", "GEOGRAPHY_MAP_ANALYZE",
            "CIVICS_CASE_ANALYZE", "INFORMATION_TECH_CODE_EXPLAIN",
            "ARTWORK_ANALYZE", "MUSIC_SCORE_ANALYZE", "PE_MOVEMENT_ANALYZE",
            "KNOWLEDGE_EXPLAIN");
    private static final Pattern SAFE_EXPRESSION = Pattern.compile(
            "[0-9+\\-*/^().,;:{}|<>=\\s_a-zA-Zπθ°]+", Pattern.UNICODE_CASE);
    private static final Pattern DELIMITED_FORMULA = Pattern.compile(
            "(?<!\\\\)\\$\\$(.+?)(?<!\\\\)\\$\\$"
                    + "|(?<![\\\\$])\\$(?!\\$)((?:\\\\.|[^\\\\$\\r\\n])+?)(?<!\\\\)\\$(?!\\$)"
                    + "|\\\\\\[(.+?)\\\\\\]|\\\\\\((.+?)\\\\\\)", Pattern.DOTALL);
    private static final Pattern FORMULA_HEADING = Pattern.compile("^[ \\t]{0,3}#{1,6}[ \\t]+");
    private static final Pattern GRAPH_LABEL = Pattern.compile(
            "(?:已知(?:条件|(?:一次|二次)?函数)?|(?:一次|二次)?函数|函数表达式|函数解析式)[：:]?");
    private static final Pattern GRAPH_COMPATIBLE_GLYPHS = Pattern.compile(
            "[\\u3000\\uFF01-\\uFF5E\\x{1D400}-\\x{1D7FF}]+");
    private static final Pattern SUPERSCRIPT_INTEGER = Pattern.compile("[⁺⁻]?[⁰¹²³⁴⁵⁶⁷⁸⁹]+");
    private static final Pattern EQUATION_NUMBER = Pattern.compile(
            "\\\\tag\\*?\\{[^{}\\\\\\r\\n]{1,64}\\}[ \\t]*(?=$|\\\\\\\\|\\\\end\\{)", Pattern.MULTILINE);
    private static final Pattern STAR_WRAPPER = Pattern.compile(
            "((?:\\\\?\\*){1,3})(?!\\\\?\\*)(.+?)(?<![\\\\*])\\1", Pattern.DOTALL);
    private static final Pattern MULTILINE_RELATIONS = Pattern.compile(
            "(?:\\\\left\\\\\\{\\s*)?\\\\begin\\{(array|aligned|gathered)\\}"
                    + "(?:\\{[lcr]+\\})?(.+?)\\\\end\\{\\1\\}(?:\\s*\\\\right\\.)?",
            Pattern.DOTALL);
    private static final Set<String> ALLOWED_FUNCTIONS = Set.of(
            "x", "y", "t", "r", "theta", "e", "sin", "cos", "tan", "sqrt", "cbrt", "abs", "log", "ln", "exp", "pi",
            "asin", "acos", "atan", "sinh", "cosh", "tanh", "floor", "ceil", "round", "sign", "min", "max");

    @Resource private EduWhiteboardService whiteboardService;
    @Resource private EduWhiteboardPageMapper pageMapper;
    @Resource private EduWhiteboardIntelligenceLogMapper logMapper;
    @Resource private EduKnowledgePointMapper knowledgePointMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduDataScopeService dataScopeService;

    /** 确定性数学函数作图：不调用模型，结果可复现。 */
    @Transactional(rollbackFor = Exception.class)
    public EduWhiteboardIntelligenceRespVO execute(EduWhiteboardIntelligenceReqVO request) {
        TrustedSelection selection = prepareTrustedSelection(request);
        if (!ACTION_MATH_FUNCTION_GRAPH.equals(request.getAction())) {
            throw exception(WHITEBOARD_INTELLIGENCE_ACTION_UNSUPPORTED, request.getAction());
        }
        String raw = StrUtil.blankToDefault(request.getConfirmedText(), selection.sourceText());
        if (StrUtil.isBlank(raw)) {
            return createPendingResponse(request, selection);
        }
        String expression = normalizeFunctionExpression(StrUtil.blankToDefault(request.getFormulaText(), raw));
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("elementType", "function-graph");
        spec.put("sourceText", raw);
        spec.put("expression", expression);
        spec.put("latex", expression.replace("*", " \\cdot "));
        spec.put("domain", List.of(-10, 10));
        spec.put("range", defaultRange(expression));
        spec.put("graphVersion", "relations-v2");
        spec.put("showGrid", true);
        spec.put("showAxes", true);
        spec.put("editable", true);
        List<EduWhiteboardIntelligenceRespVO.KnowledgePoint> points = suggestKnowledgePoints(
                selection.whiteboard(), expression);
        EduWhiteboardIntelligenceRespVO response = baseResponse(request, selection);
        response.setCapability("math.function-graph");
        response.setStatus("COMPLETED");
        response.setRecognizedText(raw);
        response.setConfidence(Objects.equals(request.getConfirmedText(), raw) ? 100 : 92);
        response.setKnowledgePoints(points);
        response.setGeneratedSpec(spec);
        response.setLogId(insertLog(request, selection, response, "deterministic", 1, null));
        return response;
    }

    /** Agent V2 调用前必须先从数据库重新装载选区，不信任前端传入的学科和原文。 */
    public EduWhiteboardIntelligenceRespVO prepare(EduWhiteboardIntelligenceReqVO request) {
        if (!AGENT_V2_ACTIONS.contains(request.getAction())) {
            throw exception(WHITEBOARD_INTELLIGENCE_ACTION_UNSUPPORTED, request.getAction());
        }
        TrustedSelection selection = prepareTrustedSelection(request);
        if (ACTION_HANDWRITING_RECOGNIZE.equals(request.getAction()) && request.getTargetAction() != null) {
            validateSubjectAction(selection.whiteboard(), request.getTargetAction());
        }
        String sourceText = StrUtil.blankToDefault(request.getConfirmedText(), selection.sourceText());
        if (StrUtil.isBlank(sourceText) && !ACTION_HANDWRITING_RECOGNIZE.equals(request.getAction())
                && !VISUAL_AGENT_V2_ACTIONS.contains(request.getAction())) {
            throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "手写内容需先确认识别文本");
        }
        EduWhiteboardIntelligenceRespVO response = baseResponse(request, selection);
        response.setCapability(capabilityFor(request.getAction()));
        response.setStatus("PREPARED");
        response.setRecognizedText(sourceText);
        response.setKnowledgePoints(suggestKnowledgePoints(selection.whiteboard(), sourceText));
        return response;
    }

    /** 记录 Agent V2 的结构化结果；再次执行完整选区和编辑权校验。 */
    @Transactional(rollbackFor = Exception.class)
    public EduWhiteboardIntelligenceRespVO complete(EduWhiteboardIntelligenceCompleteReqVO request) {
        EduWhiteboardIntelligenceReqVO prepareRequest = new EduWhiteboardIntelligenceReqVO();
        prepareRequest.setWhiteboardId(request.getWhiteboardId());
        prepareRequest.setPageNo(request.getPageNo());
        prepareRequest.setElementIds(request.getElementIds());
        prepareRequest.setAction(request.getAction());
        prepareRequest.setConfirmedText(request.getRecognizedText());
        TrustedSelection selection = prepareTrustedSelection(prepareRequest);
        if (!AGENT_V2_ACTIONS.contains(request.getAction())
                || !Objects.equals(capabilityFor(request.getAction()), request.getCapability())) {
            throw exception(WHITEBOARD_INTELLIGENCE_ACTION_UNSUPPORTED, request.getAction());
        }
        EduWhiteboardIntelligenceRespVO response = baseResponse(prepareRequest, selection);
        response.setCapability(request.getCapability());
        response.setStatus("COMPLETED");
        response.setRecognizedText(StrUtil.blankToDefault(request.getRecognizedText(), selection.sourceText()));
        if (ACTION_HANDWRITING_RECOGNIZE.equals(request.getAction()) && request.getConfidence() != null
                && !Boolean.FALSE.equals(request.getGeneratedSpec().get("confidenceAvailable"))) {
            response.setConfidence(Math.clamp(request.getConfidence(), 0, 100));
        }
        response.setGeneratedSpec(request.getGeneratedSpec());
        response.setKnowledgePoints(resolveKnowledgePoints(request.getKnowledgePointIds(), selection.whiteboard()));
        response.setCitations((request.getCitationIds() == null ? List.<Long>of() : request.getCitationIds()).stream()
                .map(id -> Map.<String, Object>of("segmentId", id)).toList());
        response.setLogId(insertLog(prepareRequest, selection, response, "agent-v2", 1, null));
        return response;
    }

    private TrustedSelection prepareTrustedSelection(EduWhiteboardIntelligenceReqVO request) {
        EduWhiteboardDO whiteboard = whiteboardService.getEditableForIntelligence(request.getWhiteboardId());
        validateSubjectAction(whiteboard, request.getAction());
        EduWhiteboardPageDO page = pageMapper.selectListByWhiteboardId(whiteboard.getId()).stream()
                .filter(item -> Objects.equals(item.getPageNo(), request.getPageNo()))
                .findFirst().orElseThrow(() -> exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "页面不存在"));
        List<Map> elements;
        try {
            elements = JsonUtils.parseArray(page.getContentJson(), Map.class);
        } catch (RuntimeException ex) {
            throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "页面内容无法解析");
        }
        Set<String> requested = new HashSet<>(request.getElementIds());
        if (requested.size() != request.getElementIds().size()) {
            throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "元素编号不能重复");
        }
        List<Map<String, Object>> selected = new ArrayList<>();
        for (Map element : elements) {
            String id = String.valueOf(element.get("id"));
            if (requested.contains(id)) {
                Map<String, Object> value = new LinkedHashMap<>();
                element.forEach((key, item) -> value.put(String.valueOf(key), item));
                selected.add(value);
            }
        }
        if (selected.size() != requested.size()) {
            throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "选区包含不属于当前页的元素");
        }
        String sourceText = selected.stream().map(this::extractText).filter(StrUtil::isNotBlank)
                .reduce((left, right) -> left + "\n" + right).orElse("");
        return new TrustedSelection(whiteboard, page, selected, sourceText);
    }

    private String extractText(Map<String, Object> element) {
        String type = String.valueOf(element.get("type"));
        Object value = Objects.equals(type, "formula") ? element.get("formula") : element.get("text");
        return value == null ? "" : String.valueOf(value);
    }

    private EduWhiteboardIntelligenceRespVO createPendingResponse(
            EduWhiteboardIntelligenceReqVO request, TrustedSelection selection) {
        EduWhiteboardIntelligenceRespVO response = baseResponse(request, selection);
        response.setCapability("math.function-graph");
        response.setStatus("NEEDS_CONFIRMATION");
        response.setRecognizedText("");
        response.setConfidence(0);
        response.setGeneratedSpec(Map.of());
        response.setLogId(insertLog(request, selection, response, "deterministic", 0, null));
        return response;
    }

    private EduWhiteboardIntelligenceRespVO baseResponse(
            EduWhiteboardIntelligenceReqVO request, TrustedSelection selection) {
        EduWhiteboardIntelligenceRespVO response = new EduWhiteboardIntelligenceRespVO();
        response.setAction(request.getAction());
        response.setSubjectId(selection.whiteboard().getSubjectId());
        response.setGradeId(selection.whiteboard().getGradeId());
        response.setSemester(selection.whiteboard().getSemester());
        response.setSourceElementIds(List.copyOf(request.getElementIds()));
        response.setKnowledgePoints(List.of());
        response.setCitations(List.of());
        response.setGeneratedSpec(Map.of());
        return response;
    }

    private String normalizeFunctionExpression(String source) {
        source = extractGraphExpressions(source);
        // Fold visual variants only. NFKC on the whole expression would change x₁ into x1.
        String widthNormalized = GRAPH_COMPATIBLE_GLYPHS.matcher(source)
                .replaceAll(m -> Matcher.quoteReplacement(Normalizer.normalize(m.group(), Normalizer.Form.NFKC)));
        String value = SUPERSCRIPT_INTEGER.matcher(widthNormalized).replaceAll(m -> {
            String exponent = Normalizer.normalize(m.group(), Normalizer.Form.NFKC).replace('−', '-');
            return exponent.startsWith("-") || exponent.startsWith("+") ? "^(" + exponent + ")" : "^" + exponent;
        })
                .replace("的平方", "^2").replace("平方", "^2")
                .replace("的立方", "^3").replace("立方", "^3")
                // 角度写法统一为 ° 后缀（sin60度 / sin60^{\circ} → sin60°），前端按 ×π/180 求值。
                .replace("度", "°")
                .replace("^{\\circ}", "°").replace("^\\circ", "°").replace("\\degree", "°")
                .replace("×", "*").replace("·", "*").replace("⋅", "*").replace("÷", "/").replace("−", "-")
                .replace("≤", "<=").replace("≥", ">=")
                .replace("\\left", "").replace("\\right", "")
                .replace("\\cdot", "*").replace("\\times", "*").replace("\\div", "/").replace("\\*", "*")
                .replace("\\dfrac", "\\frac").replace("\\tfrac", "\\frac")
                .replaceAll("\\\\(?:[,!;: ]|q?quad(?![a-zA-Z]))", "");
        value = value.replaceAll("\\\\(?:textbf|textit|emph|boldsymbol|mathbf|bm|pmb)\\{([^{}]+)}", "$1")
                .replaceAll("\\\\(?:mathrm|operatorname)\\{([^{}]+)}", "$1")
                .replaceAll("\\^\\{([^{}]+)}", "^($1)");
        for (int i = 0; i < 12 && (value.contains("\\frac") || value.contains("\\sqrt")); i++) {
            // 飞桨等 OCR 会输出带可选根指数的 \sqrt[2]{...}：先处理 2/3 次根，其余按 1/n 次幂展开。
            String next = value.replaceAll("\\\\frac\\{([^{}]+)}\\{([^{}]+)}", "(($1)/($2))")
                    .replaceAll("\\\\sqrt\\[2]\\{([^{}]+)}", "sqrt($1)")
                    .replaceAll("\\\\sqrt\\[3]\\{([^{}]+)}", "cbrt($1)")
                    .replaceAll("\\\\sqrt\\[([^\\[\\]]{1,12})]\\{([^{}]+)}", "(($2)^(1/($1)))")
                    .replaceAll("\\\\sqrt\\{([^{}]+)}", "sqrt($1)");
            if (next.equals(value)) break;
            value = next;
        }
        value = value.replaceAll("\\\\(sin|cos|tan|log|ln|exp|pi|theta|abs)", "$1")
                .replaceAll("\\\\(?:leqslant|leq|le)(?![a-zA-Z])", "<=")
                .replaceAll("\\\\(?:geqslant|geq|ge)(?![a-zA-Z])", ">=")
                .replaceAll("\\\\lt(?![a-zA-Z])", "<").replaceAll("\\\\gt(?![a-zA-Z])", ">")
                .toLowerCase(Locale.ROOT).replace("π", "pi").replace("θ", "theta").replace("f(x)", "y")
                .replace("X", "x").replace("Y", "y").replace(" ", "").replace("\r", "").trim();
        if (value.length() > 1600 || !SAFE_EXPRESSION.matcher(value).matches()) {
            throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "表达式包含不支持的内容或超过1600字");
        }
        int depth = 0;
        for (char c : value.toCharArray()) {
            if (c == '(' || c == '{') depth++;
            if (c == ')' || c == '}') depth--;
            if (depth < 0 || depth > 64) throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "表达式括号不匹配或嵌套过深");
        }
        if (depth != 0) throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "表达式括号不匹配");
        for (String token : value.toLowerCase(Locale.ROOT).split("[^a-z_]+")) {
            if (StrUtil.isNotBlank(token) && !ALLOWED_FUNCTIONS.contains(token)) {
                throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "未赋值的变量或不支持函数 " + token);
            }
        }
        // Preserve the legacy scalar format; relations, multiple curves and piecewise
        // definitions keep their complete mathematical meaning for the shared renderer.
        if (value.matches("y=[^=<>;\\n{}]+") && !value.substring(2).contains("y")) value = value.substring(2);
        return value;
    }

    private String extractGraphExpressions(String source) {
        source = unwrapFormulaStars(source.lines()
                .map(line -> unwrapFormulaStars(FORMULA_HEADING.matcher(line).replaceFirst("")))
                .filter(line -> !GRAPH_LABEL.matcher(line).matches())
                .collect(Collectors.joining("\n")));
        var matcher = DELIMITED_FORMULA.matcher(source);
        List<String> expressions = new ArrayList<>();
        int end = 0;
        while (matcher.find()) {
            String separator = source.substring(end, matcher.start()).strip();
            if (!separator.isEmpty() && !separator.matches("#{1,6}") && !GRAPH_LABEL.matcher(separator).matches()) {
                throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "请选择公式本身，或在选区校正栏输入表达式");
            }
            for (int group = 1; group <= matcher.groupCount(); group++) {
                if (matcher.group(group) != null) {
                    expressions.add(expandGraphRelations(unwrapFormulaStars(matcher.group(group))));
                    break;
                }
            }
            end = matcher.end();
        }
        if (expressions.isEmpty()) {
            return expandGraphRelations(source.strip().replaceFirst("^#{1,6}[ \\t]+", ""));
        }
        if (!source.substring(end).isBlank()) {
            throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "请选择公式本身，或在选区校正栏输入表达式");
        }
        return String.join("\n", expressions);
    }

    private static String unwrapFormulaStars(String value) {
        String stripped = value.strip();
        var match = STAR_WRAPPER.matcher(stripped);
        return match.matches() ? match.group(2).strip() : stripped;
    }

    private String expandGraphRelations(String formula) {
        formula = EQUATION_NUMBER.matcher(formula).replaceAll("").strip();
        var multiline = MULTILINE_RELATIONS.matcher(formula);
        if (!multiline.matches()) {
            return formula;
        }
        List<String> relations = new ArrayList<>();
        for (String row : multiline.group(2).split(Pattern.quote("\\\\"), -1)) {
            String relation = row.replace("&", "").strip();
            if (relation.startsWith("{") && relation.endsWith("}")) {
                relation = relation.substring(1, relation.length() - 1).strip();
            }
            if (!relation.matches("(?s)[^=<>≤≥].*(?:[=<>≤≥]|\\\\(?:leq?|geq?|lt|gt)).+")) {
                throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "多行公式须每行都是完整方程或不等式");
            }
            relations.add(relation.replace('\n', ' ').replace('\r', ' '));
        }
        return String.join("\n", relations);
    }

    private List<Integer> defaultRange(String expression) {
        if (expression.contains("^2")) return List.of(-2, 12);
        if (expression.contains("sin") || expression.contains("cos")) return List.of(-2, 2);
        return List.of(-10, 10);
    }

    private List<EduWhiteboardIntelligenceRespVO.KnowledgePoint> suggestKnowledgePoints(
            EduWhiteboardDO whiteboard, String source) {
        if (whiteboard.getSubjectId() == null || whiteboard.getGradeId() == null) return List.of();
        EduKnowledgePointListReqVO query = new EduKnowledgePointListReqVO();
        query.setSubjectId(whiteboard.getSubjectId());
        query.setGradeId(whiteboard.getGradeId());
        query.setSemester(whiteboard.getSemester());
        query.setStatus(0);
        String lower = source.toLowerCase(Locale.ROOT);
        return knowledgePointMapper.selectList(query, dataScopeService.resolveCurrent()).stream()
                .sorted((left, right) -> Integer.compare(score(right, lower), score(left, lower)))
                .filter(item -> score(item, lower) > 0)
                .limit(8)
                .map(item -> new EduWhiteboardIntelligenceRespVO.KnowledgePoint(
                        item.getId(), item.getName(), item.getCode()))
                .toList();
    }

    private int score(EduKnowledgePointDO point, String source) {
        int score = StrUtil.isNotBlank(point.getName()) && source.contains(point.getName().toLowerCase(Locale.ROOT)) ? 20 : 0;
        String name = StrUtil.nullToEmpty(point.getName());
        if (source.contains("^2") && name.contains("二次函数")) score += 15;
        if (source.contains("^3") && name.contains("幂函数")) score += 15;
        if ((source.contains("sin") || source.contains("cos")) && name.contains("三角")) score += 15;
        if (source.contains("函数") && name.contains("函数")) score += 8;
        return score;
    }

    private List<EduWhiteboardIntelligenceRespVO.KnowledgePoint> resolveKnowledgePoints(
            List<Long> ids, EduWhiteboardDO whiteboard) {
        if (ids == null || ids.isEmpty()) return List.of();
        return knowledgePointMapper.selectBatchIds(ids).stream()
                .filter(item -> Objects.equals(item.getSchoolId(), whiteboard.getSchoolId())
                        && Objects.equals(item.getSubjectId(), whiteboard.getSubjectId())
                        && Objects.equals(item.getGradeId(), whiteboard.getGradeId()))
                .map(item -> new EduWhiteboardIntelligenceRespVO.KnowledgePoint(
                        item.getId(), item.getName(), item.getCode())).toList();
    }

    private Long insertLog(EduWhiteboardIntelligenceReqVO request, TrustedSelection selection,
                           EduWhiteboardIntelligenceRespVO response, String runtime,
                           int status, String errorMessage) {
        EduWhiteboardIntelligenceLogDO log = new EduWhiteboardIntelligenceLogDO();
        log.setTenantId(TenantContextHolder.getRequiredTenantId());
        log.setSchoolId(selection.whiteboard().getSchoolId());
        log.setWhiteboardId(selection.whiteboard().getId());
        log.setPageNo(request.getPageNo());
        log.setOperatorUserId(SecurityFrameworkUtils.getLoginUserId());
        log.setAction(request.getAction());
        log.setCapability(response.getCapability());
        log.setSourceElementIdsJson(JsonUtils.toJsonString(request.getElementIds()));
        log.setRequestText(StrUtil.maxLength(response.getRecognizedText(), 4000));
        log.setResultJson(JsonUtils.toJsonString(response.getGeneratedSpec()));
        log.setCitationIdsJson(JsonUtils.toJsonString(response.getCitations()));
        log.setKnowledgePointIdsJson(JsonUtils.toJsonString(response.getKnowledgePoints().stream()
                .map(EduWhiteboardIntelligenceRespVO.KnowledgePoint::id).toList()));
        log.setConfidence(response.getConfidence());
        log.setStatus(status);
        log.setRuntimeVersion(runtime);
        log.setErrorMessage(StrUtil.maxLength(errorMessage, 1000));
        logMapper.insert(log);
        return log.getId();
    }

    private String capabilityFor(String action) {
        return switch (action) {
            case ACTION_HANDWRITING_RECOGNIZE -> "vision.handwriting-ocr";
            case "CHINESE_CLASSICAL_TRANSLATE" -> "chinese.classical-translation";
            case "CHINESE_TEXT_EXPLAIN" -> "chinese.text-explain";
            case "ENGLISH_TRANSLATE" -> "english.translation";
            case "ENGLISH_GRAMMAR_ANALYZE" -> "english.grammar-analysis";
            case "PHYSICS_FORMULA_ANALYZE" -> "physics.formula-analysis";
            case "CHEMISTRY_EQUATION_ANALYZE" -> "chemistry.equation-analysis";
            case "BIOLOGY_PROCESS_EXPLAIN" -> "biology.process-explain";
            case "HISTORY_TIMELINE" -> "history.timeline";
            case "GEOGRAPHY_CONCEPT_EXPLAIN" -> "geography.concept-explain";
            case "PHYSICS_CIRCUIT_ANALYZE" -> "physics.circuit-analysis";
            case "CHEMISTRY_APPARATUS_ANALYZE" -> "chemistry.apparatus-analysis";
            case "BIOLOGY_DIAGRAM_ANALYZE" -> "biology.diagram-analysis";
            case "GEOGRAPHY_MAP_ANALYZE" -> "geography.map-analysis";
            case "CIVICS_CASE_ANALYZE" -> "civics.case-analysis";
            case "INFORMATION_TECH_CODE_EXPLAIN" -> "information-technology.code-explain";
            case "ARTWORK_ANALYZE" -> "art.visual-analysis";
            case "MUSIC_SCORE_ANALYZE" -> "music.score-analysis";
            case "PE_MOVEMENT_ANALYZE" -> "physical-education.movement-analysis";
            case "KNOWLEDGE_EXPLAIN" -> "common.knowledge-explain";
            default -> throw exception(WHITEBOARD_INTELLIGENCE_ACTION_UNSUPPORTED, action);
        };
    }

    /** 动作与白板真实学科必须一致，不能只依赖前端动态隐藏工具。 */
    private void validateSubjectAction(EduWhiteboardDO whiteboard, String action) {
        if (Objects.equals(action, ACTION_HANDWRITING_RECOGNIZE)
                || Objects.equals(action, "KNOWLEDGE_EXPLAIN") || whiteboard.getSubjectId() == null) {
            return;
        }
        EduSubjectDO subject = subjectMapper.selectById(whiteboard.getSubjectId());
        if (subject == null || !Objects.equals(subject.getSchoolId(), whiteboard.getSchoolId())) {
            throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "白板学科不存在或不属于当前学校");
        }
        String name = StrUtil.nullToEmpty(subject.getName()).toLowerCase(Locale.ROOT);
        Set<String> allowed;
        if (name.contains("数学") || name.contains("math")) {
            allowed = Set.of(ACTION_MATH_FUNCTION_GRAPH);
        } else if (name.contains("语文") || name.contains("chinese")) {
            allowed = Set.of("CHINESE_CLASSICAL_TRANSLATE", "CHINESE_TEXT_EXPLAIN");
        } else if (name.contains("英语") || name.contains("english")) {
            allowed = Set.of("ENGLISH_TRANSLATE", "ENGLISH_GRAMMAR_ANALYZE");
        } else if (name.contains("物理") || name.contains("physics")) {
            allowed = Set.of("PHYSICS_FORMULA_ANALYZE", "PHYSICS_CIRCUIT_ANALYZE");
        } else if (name.contains("化学") || name.contains("chemistry")) {
            allowed = Set.of("CHEMISTRY_EQUATION_ANALYZE", "CHEMISTRY_APPARATUS_ANALYZE");
        } else if (name.contains("生物") || name.contains("biology")) {
            allowed = Set.of("BIOLOGY_PROCESS_EXPLAIN", "BIOLOGY_DIAGRAM_ANALYZE");
        } else if (name.contains("历史") || name.contains("history")) {
            allowed = Set.of("HISTORY_TIMELINE");
        } else if (name.contains("地理") || name.contains("geography")) {
            allowed = Set.of("GEOGRAPHY_CONCEPT_EXPLAIN", "GEOGRAPHY_MAP_ANALYZE");
        } else if (name.contains("道德与法治") || name.contains("政治") || name.contains("思想品德")
                || name.contains("civics")) {
            allowed = Set.of("CIVICS_CASE_ANALYZE");
        } else if (name.contains("信息科技") || name.contains("信息技术") || name.contains("计算机")
                || name.contains("computer")) {
            allowed = Set.of("INFORMATION_TECH_CODE_EXPLAIN");
        } else if (name.contains("美术") || name.contains("art")) {
            allowed = Set.of("ARTWORK_ANALYZE");
        } else if (name.contains("音乐") || name.contains("music")) {
            allowed = Set.of("MUSIC_SCORE_ANALYZE");
        } else if (name.contains("体育") || name.contains("physical education")) {
            allowed = Set.of("PE_MOVEMENT_ANALYZE");
        } else {
            allowed = Set.of();
        }
        if (!allowed.contains(action)) {
            throw exception(WHITEBOARD_INTELLIGENCE_ACTION_UNSUPPORTED,
                    action + " 与白板学科“" + subject.getName() + "”不匹配");
        }
    }

    private record TrustedSelection(EduWhiteboardDO whiteboard, EduWhiteboardPageDO page,
                                    List<Map<String, Object>> elements, String sourceText) {}
}
