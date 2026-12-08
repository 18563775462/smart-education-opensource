package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

@TableName("edu_exam_paper_question")
@KeySequence("edu_exam_paper_question_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduExamPaperQuestionDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long paperId;
    private Long questionId;
    private String questionNo;
    private String sectionName;
    private BigDecimal score;
    private Integer sort;
    @com.fasterxml.jackson.annotation.JsonIgnore
    @TableField("question_snapshot_json") private String snapshotJson;
    private Integer snapshotVersion;
    private String snapshotHash;
    private java.time.LocalDateTime snapshotCapturedAt;
    @TableField(exist = false) private String snapshotStatus;
    @TableField(exist = false) private Integer questionType;
    @TableField(exist = false) private String stem;
    @TableField(exist = false) private String answer;
    @TableField(exist = false) private String analysis;
    @TableField(exist = false) private String optionsJson;
    @TableField(exist = false) private java.util.List<Knowledge> knowledgePoints;
    public record Knowledge(Long id, String name, String code, BigDecimal weight, Boolean primaryFlag) { }
}
