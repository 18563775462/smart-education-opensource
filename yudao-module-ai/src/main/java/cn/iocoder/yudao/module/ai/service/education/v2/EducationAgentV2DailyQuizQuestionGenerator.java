package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatRespVO;
import cn.iocoder.yudao.module.education.service.EduDailyQuizOnlineQuestionGenerator;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 每日刷题联网智能出题：使用后台已配置的聊天模型生成一道客观题。
 *
 * <p>这里只向外发送年级、学科和薄弱知识点，不发送学生姓名、学号等个人信息；
 * 模型失败、返回非 JSON 或字段不合法时返回空，由教育模块回退到题库选题。</p>
 */
@Service
@Slf4j
public class EducationAgentV2DailyQuizQuestionGenerator
        implements EduDailyQuizOnlineQuestionGenerator {

    private static final int MAX_PROMPT_SUBJECTS = 12;
    private static final int MAX_AVOID_STEMS = 5;

    @Resource
    private EducationAgentV2ModelProxyService modelProxyService;

    @Override
    public Optional<OnlineQuestion> generate(OnlineContext context) {
        if (context == null || context.getSubjects() == null || context.getSubjects().isEmpty()) {
            return Optional.empty();
        }
        try {
            EducationAgentV2ModelChatReqVO request = new EducationAgentV2ModelChatReqVO();
            request.setMessages(List.of(systemMessage(), userMessage(context)));
            EducationAgentV2ModelChatRespVO response =
                    modelProxyService.chat(request, SecurityFrameworkUtils.getLoginUserId());
            return parseQuestion(response == null ? null : response.getContent(), context);
        } catch (RuntimeException ex) {
            // 模型未配置、限流或超时都不能影响今日任务创建。
            log.warn("每日刷题智能出题调用失败，使用题库题目：{}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private EducationAgentV2ModelChatReqVO.Message systemMessage() {
        EducationAgentV2ModelChatReqVO.Message message = new EducationAgentV2ModelChatReqVO.Message();
        message.setRole("system");
        message.setContent("""
                你是一名严谨的中小学命题老师。请生成一道适合每日练习的客观题，帮助学生巩固基础。
                只输出一个 JSON 对象，不要输出 Markdown、代码块、解释或多余文字。
                题目必须准确、无歧义，答案唯一；不要生成需要图片、图表或外部资料才能作答的题目。
                """);
        return message;
    }

    private EducationAgentV2ModelChatReqVO.Message userMessage(OnlineContext context) {
        String subjects = context.getSubjects().stream()
                .limit(MAX_PROMPT_SUBJECTS)
                .map(SubjectBrief::getName)
                .filter(StrUtil::isNotBlank)
                .reduce((left, right) -> left + "、" + right)
                .orElse("语文");
        String focus = context.getFocusKnowledgePoints() == null
                ? "" : context.getFocusKnowledgePoints().stream()
                .filter(StrUtil::isNotBlank).limit(5).reduce((left, right) -> left + "、" + right)
                .orElse("");
        String avoid = context.getAvoidStems() == null
                ? "" : context.getAvoidStems().stream()
                .filter(StrUtil::isNotBlank).limit(MAX_AVOID_STEMS)
                .map(stem -> "《" + StrUtil.maxLength(stem, 40) + "》")
                .reduce((left, right) -> left + right).orElse("");

        String content = "年级：" + StrUtil.blankToDefault(context.getGradeName(), "当前年级")
                + "\n可选学科：" + subjects
                + (focus.isEmpty() ? "" : "\n建议围绕这些薄弱知识点命题：" + focus)
                + (avoid.isEmpty() ? "" : "\n避免与以下题目重复：" + avoid)
                + """

                JSON 字段要求：
                - subject：从可选学科中选择一个
                - questionType：1 表示单选，3 表示判断
                - difficultyLevel：1 基础，2 中等，3 较难
                - stem：题干，不超过 120 个汉字
                - options：单选题必填，2-4 个选项，每项为 {"key":"A","content":"..."}
                - answer：单选题填正确选项 key；判断题填 "true" 或 "false"
                - analysis：不超过 150 个汉字的解析
                - knowledgePoints：1-3 个知识点名称数组

                输出示例：
                {"subject":"数学","questionType":1,"difficultyLevel":1,"stem":"若 2x+1=5，则 x 的值是？","options":[{"key":"A","content":"1"},{"key":"B","content":"2"},{"key":"C","content":"3"}],"answer":"B","analysis":"移项得 2x=4，所以 x=2。","knowledgePoints":["一元一次方程"]}
                """;
        EducationAgentV2ModelChatReqVO.Message message = new EducationAgentV2ModelChatReqVO.Message();
        message.setRole("user");
        message.setContent(content);
        return message;
    }

    @SuppressWarnings("unchecked")
    private Optional<OnlineQuestion> parseQuestion(String content, OnlineContext context) {
        if (StrUtil.isBlank(content)) return Optional.empty();
        String json = extractJson(content);
        if (json == null) return Optional.empty();
        Map<String, Object> value;
        try {
            value = JsonUtils.parseObject(json, Map.class);
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
        if (value == null) return Optional.empty();

        Object typeValue = value.get("questionType");
        int questionType = typeValue instanceof Number number
                ? number.intValue() : parseInt(typeValue, -1);
        if (questionType != 1 && questionType != 3) return Optional.empty();

        String stem = StrUtil.trim(Objects.toString(value.get("stem"), ""));
        String answer = StrUtil.trim(Objects.toString(value.get("answer"), ""));
        if (StrUtil.isBlank(stem) || StrUtil.isBlank(answer)) return Optional.empty();

        String subjectName = StrUtil.trim(Objects.toString(value.get("subject"), ""));
        SubjectBrief subject = context.getSubjects().stream()
                .filter(candidate -> matchesSubject(candidate.getName(), subjectName))
                .findFirst()
                .orElse(context.getSubjects().get(0));

        OnlineQuestion result = new OnlineQuestion();
        result.setSubjectId(subject.getId());
        result.setSubjectName(subject.getName());
        result.setQuestionType(questionType);
        result.setDifficultyLevel(clampDifficulty(value.get("difficultyLevel")));
        result.setStem(stem);
        result.setAnswer(answer);
        result.setAnalysis(StrUtil.maxLength(
                StrUtil.trim(Objects.toString(value.get("analysis"), "")), 500));

        List<Map<String, Object>> options = normalizeOptions(value.get("options"));
        if (questionType == 1) {
            if (options.size() < 2) return Optional.empty();
            result.setOptionsJson(JsonUtils.toJsonString(options));
        }
        result.setKnowledgePointNames(normalizeKnowledgePoints(value.get("knowledgePoints")));
        return Optional.of(result);
    }

    private String extractJson(String content) {
        String text = content.trim()
                .replace("```json", "")
                .replace("```JSON", "")
                .replace("```", "")
                .trim();
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        return text.substring(start, end + 1);
    }

    private List<Map<String, Object>> normalizeOptions(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> map) {
                Object key = map.get("key");
                Object content = map.get("content");
                if (key == null || content == null) continue;
                Map<String, Object> option = new LinkedHashMap<>();
                option.put("key", StrUtil.trim(key.toString()).toUpperCase(Locale.ROOT));
                option.put("content", StrUtil.trim(content.toString()));
                result.add(option);
            }
        }
        return result;
    }

    private List<String> normalizeKnowledgePoints(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        return list.stream().filter(Objects::nonNull).map(Object::toString)
                .map(StrUtil::trim).filter(StrUtil::isNotBlank)
                .distinct().limit(5).toList();
    }

    private boolean matchesSubject(String candidate, String value) {
        if (StrUtil.isBlank(candidate) || StrUtil.isBlank(value)) return false;
        String left = candidate.trim().toLowerCase(Locale.ROOT);
        String right = value.trim().toLowerCase(Locale.ROOT);
        return left.equals(right) || left.contains(right) || right.contains(left);
    }

    private int clampDifficulty(Object value) {
        int difficulty = parseInt(value, 2);
        return Math.max(1, Math.min(3, difficulty));
    }

    private int parseInt(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        try {
            return Integer.parseInt(StrUtil.trim(Objects.toString(value, "")));
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }
}
