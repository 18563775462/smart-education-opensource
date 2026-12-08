package cn.iocoder.yudao.module.ai.service.education.action;

import lombok.Data;

/** 根据历史考试学科排名生成下一次考试座位的草案。 */
@Data
public class EducationExamSeatGenerateDraftRequest {
    private Long targetExamId;
    private Long sourceExamId;
    private Long subjectId;
    /** 1 顺序填满，2 轮转均衡，3 高低名次交叉。 */
    private Integer ruleType;
}
