package cn.iocoder.yudao.module.ai.service.education.homework;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.ai.controller.admin.education.homework.EducationHomeworkAiGradeRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatRespVO;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2ModelProxyService;
import cn.iocoder.yudao.module.education.service.EduHomeworkService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class EducationHomeworkAiGradingService {

    private static final String SYSTEM_PROMPT = """
            你是中小学作业批改助手。请根据作业要求、满分和学生提交内容给出评分建议。
            只输出一个 JSON 对象，不要输出 Markdown 代码块或额外解释。格式：
            {"suggestedScore": 数字或null, "comment": "面向学生的具体评语", "confidence": 0到1之间的数字, "risks": ["需要教师人工复核的问题"]}
            规则：
            1. 分数必须在 0 到满分之间，不得超出满分。
            2. 学生内容空白、与作业无关、看不清或证据不足时，suggestedScore 必须为 null，并在 risks 中说明原因。
            3. 不得编造学生未提交的内容；不得把附件文件名当作已阅读附件内容。
            4. 评语应具体、可执行，指出优点和需要改进的地方。
            """;

    @Resource private EduHomeworkService homeworkService;
    @Resource private EducationAgentV2ModelProxyService modelProxyService;

    public EducationHomeworkAiGradeRespVO preGrade(Long submissionId, Long modelId) {
        EduHomeworkService.HomeworkGradingContext context = homeworkService.getGradingContext(submissionId);
        EducationAgentV2ModelChatReqVO request = new EducationAgentV2ModelChatReqVO();
        request.setModelId(modelId);
        List<EducationAgentV2ModelChatReqVO.Message> messages = new ArrayList<>();
        messages.add(message("system", SYSTEM_PROMPT));
        messages.add(message("user", buildUserPrompt(context)));
        request.setMessages(messages);

        EducationAgentV2ModelChatRespVO response = modelProxyService.chat(
                request, SecurityFrameworkUtils.getLoginUserId());
        return parse(response, context);
    }

    private String buildUserPrompt(EduHomeworkService.HomeworkGradingContext context) {
        StringBuilder builder = new StringBuilder();
        builder.append("作业标题：").append(StrUtil.nullToEmpty(context.homeworkTitle())).append('\n');
        builder.append("作业满分：").append(context.fullScore().stripTrailingZeros().toPlainString()).append('\n');
        builder.append("学生：").append(StrUtil.nullToEmpty(context.studentName())).append('\n');
        builder.append("是否迟交：").append(Boolean.TRUE.equals(context.lateFlag()) ? "是" : "否").append('\n');
        builder.append("作业要求：\n").append(StrUtil.nullToEmpty(context.homeworkContent())).append('\n');
        builder.append("学生提交内容：\n").append(StrUtil.nullToEmpty(context.submissionContent())).append('\n');
        if (!context.submissionAttachmentNames().isEmpty()) {
            builder.append("学生附件（仅文件名，未解析内容）：")
                    .append(String.join("、", context.submissionAttachmentNames())).append('\n');
        }
        builder.append("请按系统要求输出评分建议 JSON。");
        return builder.toString();
    }

    private EducationAgentV2ModelChatReqVO.Message message(String role, String content) {
        EducationAgentV2ModelChatReqVO.Message message = new EducationAgentV2ModelChatReqVO.Message();
        message.setRole(role);
        message.setContent(content);
        return message;
    }

    @SuppressWarnings("unchecked")
    private EducationHomeworkAiGradeRespVO parse(EducationAgentV2ModelChatRespVO response,
            EduHomeworkService.HomeworkGradingContext context) {
        String content = StrUtil.nullToEmpty(response.getContent());
        EducationHomeworkAiGradeRespVO result = new EducationHomeworkAiGradeRespVO();
        result.setModelId(response.getModelId());
        result.setRawContent(StrUtil.maxLength(content, 5000));
        result.setRisks(new ArrayList<>());
        result.setConfidence(BigDecimal.ZERO);

        String json = extractJson(content);
        if (StrUtil.isBlank(json)) {
            result.setComment("模型未返回可解析的评分建议，请人工批改");
            result.getRisks().add("模型未按 JSON 格式返回");
            return result;
        }
        try {
            Map<String, Object> map = JsonUtils.parseObject(json, Map.class);
            if (map == null) throw new IllegalArgumentException("empty");
            Object comment = map.get("comment");
            result.setComment(StrUtil.maxLength(StrUtil.nullToEmpty(
                    comment == null ? null : String.valueOf(comment)), 2000));
            BigDecimal confidence = toDecimal(map.get("confidence"));
            if (confidence != null) {
                result.setConfidence(confidence.min(BigDecimal.ONE).max(BigDecimal.ZERO));
            }
            BigDecimal score = toDecimal(map.get("suggestedScore"));
            if (score != null) {
                if (score.signum() < 0 || score.compareTo(context.fullScore()) > 0) {
                    result.getRisks().add("模型建议分数超出 0 至满分范围，已忽略");
                } else {
                    result.setSuggestedScore(score);
                }
            }
            Object risks = map.get("risks");
            if (risks instanceof List<?> list) {
                list.stream().filter(item -> item != null).limit(10)
                        .map(item -> StrUtil.maxLength(String.valueOf(item), 200))
                        .forEach(result.getRisks()::add);
            }
        } catch (RuntimeException ex) {
            result.setComment("模型返回内容无法解析，请人工批改");
            result.getRisks().add("评分建议 JSON 解析失败");
            return result;
        }
        if (result.getSuggestedScore() == null && result.getRisks().isEmpty()) {
            result.getRisks().add("模型未给出确定分数，请人工判断");
        }
        if (!context.submissionAttachmentNames().isEmpty()) {
            result.getRisks().add("附件内容未纳入 AI 分析，请人工核对附件");
        }
        if (result.getConfidence().compareTo(new BigDecimal("0.6")) < 0) {
            result.getRisks().add("模型置信度较低，请人工复核");
        }
        return result;
    }

    private BigDecimal toDecimal(Object value) {
        if (value instanceof Number number) {
            try {
                return new BigDecimal(number.toString());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    private String extractJson(String content) {
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        return content.substring(start, end + 1);
    }
}
