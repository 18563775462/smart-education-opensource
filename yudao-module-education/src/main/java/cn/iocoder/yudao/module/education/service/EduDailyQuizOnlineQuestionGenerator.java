package cn.iocoder.yudao.module.education.service;

import lombok.Data;

import java.util.List;
import java.util.Optional;

/**
 * 每日刷题的联网智能出题扩展点。
 *
 * <p>教育模块只定义契约和校验，具体模型调用由 AI 模块实现；模型不可用时返回空，
 * 由每日刷题自动降级到知识库选题。</p>
 */
public interface EduDailyQuizOnlineQuestionGenerator {

    Optional<OnlineQuestion> generate(OnlineContext context);

    @Data
    class OnlineContext {
        private String gradeName;
        private List<SubjectBrief> subjects;
        private List<String> focusKnowledgePoints;
        private List<String> avoidStems;
    }

    @Data
    class SubjectBrief {
        private Long id;
        private String name;
    }

    @Data
    class OnlineQuestion {
        private Long subjectId;
        private String subjectName;
        private Integer questionType;
        private Integer difficultyLevel;
        private String stem;
        private String optionsJson;
        private String answer;
        private String analysis;
        private List<String> knowledgePointNames;
    }
}
