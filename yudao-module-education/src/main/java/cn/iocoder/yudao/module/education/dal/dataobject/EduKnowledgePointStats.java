package cn.iocoder.yudao.module.education.dal.dataobject;

import lombok.Data;
import lombok.experimental.Accessors;

import java.math.BigDecimal;

/** Read-only aggregates. Catalog counts and frozen exam evidence have separate queries/bases. */
@Data
@Accessors(chain = true)
public class EduKnowledgePointStats {
    private Long knowledgePointId;
    private Long questionCount;
    private Long answerCount;
    private Long wrongCount;
    private BigDecimal accuracyRate;
}
