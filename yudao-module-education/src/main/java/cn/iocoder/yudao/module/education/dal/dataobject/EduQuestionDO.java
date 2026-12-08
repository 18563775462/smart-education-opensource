package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.util.List;

@TableName("edu_question")
@KeySequence("edu_question_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduQuestionDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long bankId;
    private Long subjectId;
    private Long gradeId;
    private Integer questionType;
    private Integer difficultyLevel;
    private String stem;
    private String contentHash;
    private String optionsJson;
    private String answer;
    private String analysis;
    private BigDecimal defaultScore;
    private Integer sourceType;
    private String sourceName;
    private String tags;
    private Long ownerUserId;
    private Integer auditStatus;
    private String auditRemark;
    private Long auditorUserId;
    private java.time.LocalDateTime auditTime;
    private Integer status;

    @TableField(exist = false) private String bankName;
    @TableField(exist = false) private String subjectName;
    @TableField(exist = false) private String gradeName;
    @TableField(exist = false) private List<Long> knowledgePointIds;
    @TableField(exist = false) private List<String> knowledgePointNames;
    @TableField(exist = false) private List<EduQuestionKnowledgeRelDO> knowledgeRelations;
    @TableField(exist = false) private List<EduQuestionAttachmentDO> attachments;
    @TableField(exist = false) private Boolean editable;
}
