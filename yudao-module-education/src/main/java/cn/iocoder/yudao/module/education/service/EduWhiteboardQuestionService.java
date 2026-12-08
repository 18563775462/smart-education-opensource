package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.DigestUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardQuestionReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardQuestionRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardQuestionSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduGradeDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduKnowledgePointDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionBankDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionKnowledgeRelDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardPageDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduGradeMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduKnowledgePointMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionBankMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionKnowledgeRelMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduSubjectMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardPageMapper;
import jakarta.annotation.Resource;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.QUESTION_CONTENT_INVALID;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.WHITEBOARD_INTELLIGENCE_SOURCE_INVALID;

/**
 * 白板出题：围绕当前知识点从授权题库抽题；题库不足时由 Agent 生成并自动加入系统题库。
 *
 * 读取只覆盖本校、同学科同年级且关联当前知识点的学校公共题库和系统题库，不读取教师个人草稿；
 * 写入使用系统题库，题目标记为 AI 自动生成并立即生效，便于课堂随讲随练。
 */
@Service
public class EduWhiteboardQuestionService {

    private static final int PRACTICE_SIZE = 5;
    private static final int AUTO_BANK_TYPE = 3;
    private static final String AUTO_BANK_REMARK = "WHITEBOARD_AUTO_QUESTIONS";
    private static final String AUTO_SOURCE_NAME = "白板AI出题";

    @Resource private EduWhiteboardService whiteboardService;
    @Resource private EduWhiteboardPageMapper pageMapper;
    @Resource private EduQuestionBankMapper bankMapper;
    @Resource private EduQuestionMapper questionMapper;
    @Resource private EduQuestionKnowledgeRelMapper relationMapper;
    @Resource private EduKnowledgePointMapper knowledgePointMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduGradeMapper gradeMapper;

    /** 重新鉴权选区并返回可读上下文和已有题目。 */
    public EduWhiteboardQuestionRespVO prepare(EduWhiteboardQuestionReqVO reqVO) {
        WhiteboardSelection selection = loadSelection(reqVO);
        EduWhiteboardDO board = selection.whiteboard();
        List<EduKnowledgePointDO> points = resolveKnowledgePoints(board, selection);
        List<EduQuestionDO> questions = randomQuestions(board, points);
        EduWhiteboardQuestionRespVO response = new EduWhiteboardQuestionRespVO();
        response.setSubjectId(board.getSubjectId());
        response.setGradeId(board.getGradeId());
        response.setSemester(board.getSemester());
        response.setSubjectName(subjectName(board.getSubjectId()));
        response.setGradeName(gradeName(board.getGradeId()));
        response.setSourceText(selection.sourceText());
        response.setKnowledgePoints(points.stream().map(item -> new EduWhiteboardQuestionRespVO.KnowledgePoint(
                item.getId(), item.getName())).toList());
        response.setQuestions(toResponseQuestions(questions));
        return response;
    }

    /** 把 Agent 已校验的题目写入系统题库，返回新题目编号。 */
    @Transactional(rollbackFor = Exception.class)
    public List<Long> save(EduWhiteboardQuestionSaveReqVO reqVO) {
        WhiteboardSelection selection = loadSelection(reqVO);
        EduWhiteboardDO board = selection.whiteboard();
        List<EduKnowledgePointDO> points = resolveKnowledgePoints(board, selection);
        EduQuestionBankDO bank = findOrCreateAutoBank(board);
        List<Long> saved = new ArrayList<>();
        for (EduWhiteboardQuestionSaveReqVO.Question question : reqVO.getQuestions()) {
            List<EduWhiteboardQuestionRespVO.Option> options = parseOptions(question.getOptionsJson());
            validateQuestion(question, options);
            String hash = contentHash(question.getStem());
            if (questionMapper.selectByBankIdAndContentHash(bank.getId(), hash) != null) continue;
            EduQuestionDO entity = new EduQuestionDO();
            entity.setSchoolId(board.getSchoolId());
            entity.setBankId(bank.getId());
            entity.setSubjectId(board.getSubjectId());
            entity.setGradeId(board.getGradeId());
            entity.setQuestionType(question.getQuestionType());
            entity.setDifficultyLevel(question.getDifficultyLevel());
            entity.setStem(question.getStem().trim());
            entity.setContentHash(hash);
            entity.setOptionsJson(normalizeOptionsJson(question.getQuestionType(), options));
            entity.setAnswer(normalizeAnswer(question.getQuestionType(), question.getAnswer(), options));
            entity.setAnalysis(StrUtil.blankToDefault(question.getAnalysis(), ""));
            entity.setDefaultScore(question.getDefaultScore());
            entity.setSourceType(3);
            entity.setSourceName(AUTO_SOURCE_NAME);
            entity.setTags("AI自动出题");
            entity.setOwnerUserId(0L);
            entity.setAuditStatus(2);
            entity.setAuditRemark("白板出题自动生成");
            entity.setStatus(0);
            questionMapper.insert(entity);
            insertRelations(entity, board, points);
            saved.add(entity.getId());
        }
        return saved;
    }

    private WhiteboardSelection loadSelection(EduWhiteboardQuestionReqVO reqVO) {
        EduWhiteboardDO board = whiteboardService.getEditableForIntelligence(reqVO.getWhiteboardId());
        if (board.getSubjectId() == null || board.getGradeId() == null) {
            throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "白板缺少学科或年级，暂时无法出题");
        }
        EduWhiteboardPageDO page = pageMapper.selectListByWhiteboardId(board.getId()).stream()
                .filter(item -> Objects.equals(item.getPageNo(), reqVO.getPageNo()))
                .findFirst().orElseThrow(() -> exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "页面不存在"));
        List<Map> elements;
        try {
            elements = JsonUtils.parseArray(page.getContentJson(), Map.class);
        } catch (RuntimeException ex) {
            throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "页面内容无法解析");
        }
        Set<String> requested = new HashSet<>(reqVO.getElementIds());
        if (requested.size() != reqVO.getElementIds().size()) {
            throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "元素编号不能重复");
        }
        List<Map<String, Object>> selected = new ArrayList<>();
        Set<Long> knowledgePointIds = new LinkedHashSet<>();
        for (Map element : elements) {
            String id = String.valueOf(element.get("id"));
            if (!requested.contains(id)) continue;
            Map<String, Object> value = new LinkedHashMap<>();
            element.forEach((key, item) -> value.put(String.valueOf(key), item));
            selected.add(value);
            addKnowledgePointIds(knowledgePointIds, element.get("knowledgePointIds"));
            addKnowledgePointIds(knowledgePointIds, element.get("knowledgePoints"));
        }
        if (selected.size() != requested.size()) {
            throw exception(WHITEBOARD_INTELLIGENCE_SOURCE_INVALID, "选区包含不属于当前页的元素");
        }
        String sourceText = selected.stream().map(this::extractText)
                .filter(StrUtil::isNotBlank).collect(Collectors.joining("\n"));
        return new WhiteboardSelection(board, StrUtil.maxLength(sourceText, 4000),
                new ArrayList<>(knowledgePointIds));
    }

    /** 收集元素上已保存的知识点编号，兼容编号数组和知识点对象数组两种写法。 */
    private void addKnowledgePointIds(Set<Long> ids, Object value) {
        if (value instanceof Collection<?> collection) {
            collection.forEach(item -> addKnowledgePointIds(ids, item));
            return;
        }
        Object id = value instanceof Map<?, ?> map ? map.get("id") : value;
        if (id instanceof Number number && number.longValue() > 0) {
            ids.add(number.longValue());
            return;
        }
        if (id != null) {
            try {
                long parsed = Long.parseLong(String.valueOf(id).trim());
                if (parsed > 0) ids.add(parsed);
            } catch (NumberFormatException ignored) {
                // 非编号内容直接忽略，不影响出题。
            }
        }
    }

    /** 只提取学生能看懂的自然语言内容，避免把内部字段带入出题提示。 */
    private String extractText(Map<String, Object> element) {
        List<String> parts = new ArrayList<>();
        addText(parts, element.get("title"));
        addText(parts, element.get("text"));
        addText(parts, element.get("content"));
        addText(parts, element.get("balancedEquation"));
        addText(parts, element.get("formula"));
        for (String key : List.of("keyPoints", "conditions", "phenomena", "stages", "structures",
                "keyRelations", "locations", "factors", "distribution", "changeRules", "humanRelations",
                "components", "connections", "safetyNotes", "apparatus", "experimentSteps", "observations")) {
            Object value = element.get(key);
            if (value instanceof Collection<?> collection) {
                collection.stream().filter(Objects::nonNull).map(String::valueOf).filter(StrUtil::isNotBlank)
                        .limit(8).forEach(item -> addText(parts, item));
            }
        }
        return StrUtil.maxLength(String.join("\n", parts), 1200);
    }

    private void addText(List<String> parts, Object value) {
        if (value == null) return;
        String text = StrUtil.trim(String.valueOf(value));
        if (StrUtil.isNotBlank(text)) parts.add(StrUtil.maxLength(text, 600));
    }

    private List<EduKnowledgePointDO> matchKnowledgePoints(EduWhiteboardDO board, String sourceText) {
        if (board.getSubjectId() == null || board.getGradeId() == null) return List.of();
        List<EduKnowledgePointDO> points = knowledgePointMapper.selectList(
                new LambdaQueryWrapperX<EduKnowledgePointDO>()
                        .eq(EduKnowledgePointDO::getSchoolId, board.getSchoolId())
                        .eq(EduKnowledgePointDO::getSubjectId, board.getSubjectId())
                        .eq(EduKnowledgePointDO::getGradeId, board.getGradeId())
                        .eqIfPresent(EduKnowledgePointDO::getSemester, board.getSemester())
                        .eq(EduKnowledgePointDO::getStatus, 0)
                        .last("LIMIT 200"));
        if (StrUtil.isBlank(sourceText)) return List.of();
        return points.stream()
                .filter(item -> StrUtil.isNotBlank(item.getName()) && sourceText.contains(item.getName()))
                .limit(5).toList();
    }

    /**
     * 出题知识点：优先采用生成卡片上已保存的知识点，再用选区文本兜底匹配。
     * 这样从知识讲解详情出题时，考查范围始终锁定在该讲解对应的知识点上。
     */
    private List<EduKnowledgePointDO> resolveKnowledgePoints(EduWhiteboardDO board, WhiteboardSelection selection) {
        Map<Long, EduKnowledgePointDO> resolved = new LinkedHashMap<>();
        if (!selection.knowledgePointIds().isEmpty()) {
            Map<Long, EduKnowledgePointDO> loaded = knowledgePointMapper
                    .selectBatchIds(selection.knowledgePointIds()).stream()
                    .collect(Collectors.toMap(EduKnowledgePointDO::getId, item -> item));
            // 按卡片保存的知识点顺序保留主次关系，首项作为主知识点。
            for (Long id : selection.knowledgePointIds()) {
                EduKnowledgePointDO point = loaded.get(id);
                if (point == null
                        || !Objects.equals(point.getSchoolId(), board.getSchoolId())
                        || !Objects.equals(point.getSubjectId(), board.getSubjectId())
                        || !Objects.equals(point.getGradeId(), board.getGradeId())
                        || !Objects.equals(point.getStatus(), 0)) {
                    continue;
                }
                resolved.putIfAbsent(point.getId(), point);
            }
        }
        matchKnowledgePoints(board, selection.sourceText()).forEach(item -> resolved.putIfAbsent(item.getId(), item));
        return resolved.values().stream().limit(5).toList();
    }

    private List<EduQuestionDO> randomQuestions(EduWhiteboardDO board, List<EduKnowledgePointDO> points) {
        if (board.getSubjectId() == null || board.getGradeId() == null || points.isEmpty()) return List.of();
        // 只抽与当前知识点关联的题；没有关联题时交给 Agent 按知识点生成，不再随机凑题。
        List<Long> relatedQuestionIds = relationMapper.selectListByKnowledgePointIds(
                        points.stream().map(EduKnowledgePointDO::getId).toList()).stream()
                .map(EduQuestionKnowledgeRelDO::getQuestionId).distinct().toList();
        if (relatedQuestionIds.isEmpty()) return List.of();
        List<EduQuestionBankDO> banks = bankMapper.selectList(new LambdaQueryWrapperX<EduQuestionBankDO>()
                .eq(EduQuestionBankDO::getSchoolId, board.getSchoolId())
                .eq(EduQuestionBankDO::getSubjectId, board.getSubjectId())
                .eq(EduQuestionBankDO::getGradeId, board.getGradeId())
                .eq(EduQuestionBankDO::getStatus, 0)
                .in(EduQuestionBankDO::getBankType, List.of(1, AUTO_BANK_TYPE)));
        if (banks.isEmpty()) return List.of();
        List<Long> bankIds = banks.stream().map(EduQuestionBankDO::getId).toList();
        List<EduQuestionDO> questions = questionMapper.selectList(new LambdaQueryWrapperX<EduQuestionDO>()
                .in(EduQuestionDO::getBankId, bankIds)
                .eq(EduQuestionDO::getSubjectId, board.getSubjectId())
                .eq(EduQuestionDO::getGradeId, board.getGradeId())
                .eq(EduQuestionDO::getStatus, 0)
                .eq(EduQuestionDO::getAuditStatus, 2)
                .in(EduQuestionDO::getId, relatedQuestionIds)
                .last("ORDER BY RAND() LIMIT " + (PRACTICE_SIZE * 4)));
        return questions.stream().limit(PRACTICE_SIZE).toList();
    }

    private List<EduWhiteboardQuestionRespVO.Question> toResponseQuestions(List<EduQuestionDO> questions) {
        if (questions.isEmpty()) return List.of();
        Map<Long, List<Long>> relations = relationMapper.selectListByQuestionIds(
                        questions.stream().map(EduQuestionDO::getId).toList()).stream()
                .collect(Collectors.groupingBy(EduQuestionKnowledgeRelDO::getQuestionId,
                        Collectors.mapping(EduQuestionKnowledgeRelDO::getKnowledgePointId, Collectors.toList())));
        Set<Long> pointIds = relations.values().stream().flatMap(List::stream).collect(Collectors.toSet());
        Map<Long, String> pointNames = pointIds.isEmpty() ? Map.of()
                : knowledgePointMapper.selectBatchIds(pointIds).stream().collect(Collectors.toMap(
                        EduKnowledgePointDO::getId, EduKnowledgePointDO::getName));
        return questions.stream().map(item -> {
            EduWhiteboardQuestionRespVO.Question view = new EduWhiteboardQuestionRespVO.Question();
            view.setId(item.getId());
            view.setQuestionType(item.getQuestionType());
            view.setDifficultyLevel(item.getDifficultyLevel());
            view.setStem(item.getStem());
            view.setOptions(parseOptions(item.getOptionsJson()));
            view.setAnswer(item.getAnswer());
            view.setAnalysis(item.getAnalysis());
            view.setDefaultScore(item.getDefaultScore());
            view.setKnowledgePointNames(relations.getOrDefault(item.getId(), List.of()).stream()
                    .map(pointNames::get).filter(StrUtil::isNotBlank).toList());
            view.setGenerated(false);
            return view;
        }).toList();
    }

    private EduQuestionBankDO findOrCreateAutoBank(EduWhiteboardDO board) {
        EduQuestionBankDO bank = bankMapper.selectOne(new LambdaQueryWrapperX<EduQuestionBankDO>()
                .eq(EduQuestionBankDO::getSchoolId, board.getSchoolId())
                .eq(EduQuestionBankDO::getSubjectId, board.getSubjectId())
                .eq(EduQuestionBankDO::getGradeId, board.getGradeId())
                .eq(EduQuestionBankDO::getBankType, AUTO_BANK_TYPE)
                .eq(EduQuestionBankDO::getRemark, AUTO_BANK_REMARK)
                .last("LIMIT 1"));
        if (bank != null) return bank;
        bank = new EduQuestionBankDO();
        bank.setSchoolId(board.getSchoolId());
        bank.setName("AI 自动出题 · " + subjectName(board.getSubjectId()) + " " + gradeName(board.getGradeId()));
        bank.setSubjectId(board.getSubjectId());
        bank.setGradeId(board.getGradeId());
        bank.setBankType(AUTO_BANK_TYPE);
        bank.setOwnerUserId(0L);
        bank.setStatus(0);
        bank.setRemark(AUTO_BANK_REMARK);
        bankMapper.insert(bank);
        return bank;
    }

    private void validateQuestion(EduWhiteboardQuestionSaveReqVO.Question question,
                                  List<EduWhiteboardQuestionRespVO.Option> options) {
        if (question.getQuestionType() == 3) {
            String value = StrUtil.nullToEmpty(question.getAnswer()).trim().toLowerCase(Locale.ROOT);
            if (!List.of("true", "false", "正确", "错误", "对", "错", "√", "×").contains(value)) {
                throw exception(QUESTION_CONTENT_INVALID, "判断题答案必须为正确或错误");
            }
            return;
        }
        if (!List.of(1, 2).contains(question.getQuestionType())) return;
        if (options.size() < 2 || options.stream().anyMatch(item -> StrUtil.isBlank(item.getContent()))) {
            throw exception(QUESTION_CONTENT_INVALID, "选择题至少需要两个完整选项");
        }
        Set<String> keys = options.stream().map(EduWhiteboardQuestionRespVO.Option::getKey)
                .map(key -> StrUtil.nullToEmpty(key).toUpperCase(Locale.ROOT)).collect(Collectors.toSet());
        String answer = StrUtil.nullToEmpty(question.getAnswer()).toUpperCase(Locale.ROOT);
        if (question.getQuestionType() == 1) {
            if (!keys.contains(answer)) throw exception(QUESTION_CONTENT_INVALID, "单选题答案必须是选项之一");
            return;
        }
        List<String> selected = parseAnswerKeys(answer);
        if (selected.isEmpty() || !keys.containsAll(selected)) {
            throw exception(QUESTION_CONTENT_INVALID, "多选题答案必须是选项子集");
        }
    }

    private String normalizeOptionsJson(int questionType, List<EduWhiteboardQuestionRespVO.Option> options) {
        if (!List.of(1, 2).contains(questionType)) return null;
        return JsonUtils.toJsonString(options);
    }

    private String normalizeAnswer(int questionType, String answer,
                                   List<EduWhiteboardQuestionRespVO.Option> options) {
        String value = StrUtil.nullToEmpty(answer).trim();
        if (questionType == 1) return value.toUpperCase(Locale.ROOT);
        if (questionType == 2) return JsonUtils.toJsonString(parseAnswerKeys(value.toUpperCase(Locale.ROOT)));
        if (questionType == 3) {
            String normalized = value.toLowerCase(Locale.ROOT);
            return List.of("true", "正确", "对", "√").contains(normalized) ? "true" : "false";
        }
        return value;
    }

    private List<String> parseAnswerKeys(String value) {
        if (StrUtil.isBlank(value)) return List.of();
        if (value.startsWith("[")) {
            try {
                List<String> parsed = JsonUtils.parseArray(value, String.class);
                return parsed.stream().filter(StrUtil::isNotBlank).map(item -> item.trim().toUpperCase(Locale.ROOT))
                        .distinct().toList();
            } catch (RuntimeException ignored) {
                return List.of();
            }
        }
        return java.util.Arrays.stream(value.split("[,，\\s]+")).filter(StrUtil::isNotBlank)
                .map(item -> item.trim().toUpperCase(Locale.ROOT)).distinct().toList();
    }

    private List<EduWhiteboardQuestionRespVO.Option> parseOptions(String optionsJson) {
        if (StrUtil.isBlank(optionsJson)) return List.of();
        try {
            List<EduWhiteboardQuestionRespVO.Option> options =
                    JsonUtils.parseArray(optionsJson, EduWhiteboardQuestionRespVO.Option.class);
            return options == null ? List.of() : options;
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private void insertRelations(EduQuestionDO question, EduWhiteboardDO board,
                                 List<EduKnowledgePointDO> points) {
        if (points.isEmpty()) return;
        BigDecimal weight = BigDecimal.ONE.divide(BigDecimal.valueOf(points.size()), 4,
                java.math.RoundingMode.HALF_UP);
        List<EduQuestionKnowledgeRelDO> relations = new ArrayList<>();
        for (int index = 0; index < points.size(); index++) {
            relations.add(new EduQuestionKnowledgeRelDO()
                    .setTenantId(TenantContextHolder.getRequiredTenantId())
                    .setSchoolId(board.getSchoolId())
                    .setQuestionId(question.getId())
                    .setKnowledgePointId(points.get(index).getId())
                    .setWeight(weight)
                    .setIsPrimary(index == 0));
        }
        relationMapper.insertBatch(relations);
    }

    private String contentHash(String stem) {
        String normalized = Jsoup.parse(StrUtil.blankToDefault(stem, "")).text()
                .replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
        return DigestUtil.sha256Hex(normalized);
    }

    private String subjectName(Long subjectId) {
        EduSubjectDO subject = subjectId == null ? null : subjectMapper.selectById(subjectId);
        return subject == null ? "当前学科" : subject.getName();
    }

    private String gradeName(Long gradeId) {
        EduGradeDO grade = gradeId == null ? null : gradeMapper.selectById(gradeId);
        return grade == null ? "当前年级" : grade.getName();
    }

    private record WhiteboardSelection(EduWhiteboardDO whiteboard, String sourceText,
                                       List<Long> knowledgePointIds) {
    }
}
