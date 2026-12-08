package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.education.dal.dataobject.EduHomeworkQuestionDO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EduHomeworkAnswerTest {

    @Test
    void singleChoiceShouldIgnoreCaseAndWhitespace() {
        assertThat(EduHomeworkService.isAnswerCorrect(1, " A ", "a")).isTrue();
        assertThat(EduHomeworkService.isAnswerCorrect(1, "B", "A")).isFalse();
        assertThat(EduHomeworkService.isAnswerCorrect(1, "A", null)).isFalse();
    }

    @Test
    void multipleChoiceShouldIgnoreOrderAndDuplicates() {
        assertThat(EduHomeworkService.normalizeMultiAnswer("[\"A\",\"C\"]"))
                .isEqualTo(List.of("A", "C"));
        assertThat(EduHomeworkService.isAnswerCorrect(2, "[\"A\",\"C\"]", "C, A")).isTrue();
        assertThat(EduHomeworkService.isAnswerCorrect(2, "[\"A\",\"C\"]", "A,C,C")).isTrue();
        assertThat(EduHomeworkService.isAnswerCorrect(2, "[\"A\",\"C\"]", "A,B")).isFalse();
        assertThat(EduHomeworkService.normalizeMultiAnswer("A，B B")).isEqualTo(List.of("A", "B"));
    }

    @Test
    void judgmentShouldNormalizeChineseAndBooleanValues() {
        assertThat(EduHomeworkService.isAnswerCorrect(3, "true", "对")).isTrue();
        assertThat(EduHomeworkService.isAnswerCorrect(3, "false", "0")).isTrue();
        assertThat(EduHomeworkService.isAnswerCorrect(3, "true", "错误")).isFalse();
        assertThat(EduHomeworkService.normalizeBoolean("未知")).isNull();
    }

    @Test
    void subjectiveQuestionIsNotObjective() {
        assertThat(EduHomeworkService.isObjective(4)).isFalse();
        assertThat(EduHomeworkService.isObjective(7)).isFalse();
        assertThat(EduHomeworkService.isObjective(null)).isFalse();
    }

    @Test
    void snapshotShouldRoundTripThroughJson() {
        EduHomeworkQuestionDO.Snapshot snapshot = new EduHomeworkQuestionDO.Snapshot(
                1, "1+1=?", "[{\"key\":\"A\",\"content\":\"2\"}]", "A", "解析",
                new BigDecimal("5"), List.of(11L), List.of("加法"));
        EduHomeworkQuestionDO.Snapshot parsed = JsonUtils.parseObject(
                JsonUtils.toJsonString(snapshot), EduHomeworkQuestionDO.Snapshot.class);
        assertThat(parsed.questionType()).isEqualTo(1);
        assertThat(parsed.answer()).isEqualTo("A");
        assertThat(parsed.knowledgePointIds()).containsExactly(11L);
        assertThat(parsed.knowledgePointNames()).containsExactly("加法");
    }
}
