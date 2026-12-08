package cn.iocoder.yudao.module.education.dal.dataobject;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@TableName("edu_question_knowledge_rel")
@KeySequence("edu_question_knowledge_rel_seq")
@Data
public class EduQuestionKnowledgeRelDO {
    @TableId private Long id;
    private Long tenantId;
    private Long schoolId;
    private Long questionId;
    private Long knowledgePointId;
    private BigDecimal weight;
    private Boolean isPrimary;
}
