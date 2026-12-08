package cn.iocoder.yudao.module.ai.service.education.plan;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.ai.controller.admin.education.plan.EducationLearningPlanAiDraftRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatRespVO;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2ModelProxyService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 学习计划 AI 草案：只生成可编辑建议，不写学习计划或任何业务数据。 */
@Service
public class EducationLearningPlanAiDraftService {

    private static final String SYSTEM_PROMPT = """
            你是中小学学习计划助手。请根据学科、薄弱知识点和计划天数，生成一份学生可直接执行的学习计划。
            只输出一个 JSON 对象，不要输出 Markdown 代码块或额外解释。格式：
            {"planTitle":"计划标题","planContent":"计划目标与方法说明","items":[{"itemTitle":"具体任务","expectedCount":5}]}
            规则：
            1. 生成 3 到 5 个计划项，每项必须具体、可执行、可计数。
            2. expectedCount 为 1 到 20 的整数。
            3. 不得编造学生未提供的成绩、排名或隐私信息。
            4. 计划项应围绕薄弱知识点安排练习、复盘和再测。
            """;

    @Resource private EducationAgentV2ModelProxyService modelProxyService;

    public EducationLearningPlanAiDraftRespVO draft(String subjectName, String weakPoints, int days) {
        EducationAgentV2ModelChatReqVO request = new EducationAgentV2ModelChatReqVO();
        List<EducationAgentV2ModelChatReqVO.Message> messages = new ArrayList<>();
        messages.add(message("system", SYSTEM_PROMPT));
        messages.add(message("user", buildPrompt(subjectName, weakPoints, days)));
        request.setMessages(messages);
        EducationAgentV2ModelChatRespVO response = modelProxyService.chat(
                request, SecurityFrameworkUtils.getLoginUserId());
        return parse(response);
    }

    private String buildPrompt(String subjectName, String weakPoints, int days) {
        StringBuilder builder = new StringBuilder();
        builder.append("学科：").append(StrUtil.nullToEmpty(subjectName)).append('\n');
        builder.append("计划天数：").append(Math.max(1, Math.min(days, 60))).append('\n');
        if (StrUtil.isNotBlank(weakPoints)) {
            builder.append("薄弱知识点：").append(StrUtil.maxLength(weakPoints.trim(), 500)).append('\n');
        }
        builder.append("请输出学习计划 JSON。");
        return builder.toString();
    }

    @SuppressWarnings("unchecked")
    private EducationLearningPlanAiDraftRespVO parse(EducationAgentV2ModelChatRespVO response) {
        String content = StrUtil.nullToEmpty(response.getContent());
        EducationLearningPlanAiDraftRespVO result = new EducationLearningPlanAiDraftRespVO();
        result.setRawContent(StrUtil.maxLength(content, 5000));
        result.setPlanTitle("学习计划");
        result.setPlanContent("");
        String json = extractJson(content);
        if (StrUtil.isBlank(json)) {
            result.getItems().add(item("按计划完成每日练习", 5));
            return result;
        }
        try {
            Map<String, Object> map = JsonUtils.parseObject(json, Map.class);
            if (map == null) throw new IllegalArgumentException("empty");
            result.setPlanTitle(clip(map.get("planTitle"), 100, "学习计划"));
            result.setPlanContent(clip(map.get("planContent"), 2000, ""));
            Object items = map.get("items");
            if (items instanceof List<?> list) {
                list.stream().filter(item -> item instanceof Map).limit(5)
                        .map(item -> (Map<String, Object>) item)
                        .forEach(item -> {
                            String title = clip(item.get("itemTitle"), 200, "");
                            if (title.isBlank()) return;
                            int count = toInt(item.get("expectedCount"), 1);
                            result.getItems().add(item(title, Math.max(1, Math.min(count, 20))));
                        });
            }
        } catch (RuntimeException ignored) {
            // 模型输出不可解析时返回可编辑的空草案，不阻断学生手动填写。
        }
        if (result.getItems().isEmpty()) {
            result.getItems().add(item("按计划完成每日练习", 5));
        }
        return result;
    }

    private static String clip(Object value, int max, String fallback) {
        String text = StrUtil.maxLength(StrUtil.nullToEmpty(value == null ? null : String.valueOf(value)).trim(), max);
        return text.isEmpty() ? fallback : text;
    }

    private static int toInt(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        if (value != null) {
            try {
                return Integer.parseInt(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                // 使用默认值
            }
        }
        return fallback;
    }

    private static EducationLearningPlanAiDraftRespVO.Item item(String title, int count) {
        EducationLearningPlanAiDraftRespVO.Item item = new EducationLearningPlanAiDraftRespVO.Item();
        item.setItemTitle(title);
        item.setExpectedCount(count);
        return item;
    }

    private EducationAgentV2ModelChatReqVO.Message message(String role, String content) {
        EducationAgentV2ModelChatReqVO.Message message = new EducationAgentV2ModelChatReqVO.Message();
        message.setRole(role);
        message.setContent(content);
        return message;
    }

    private static String extractJson(String content) {
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        return content.substring(start, end + 1);
    }
}
