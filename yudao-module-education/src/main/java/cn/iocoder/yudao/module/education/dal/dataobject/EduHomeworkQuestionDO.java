package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 作业题目：选题时从题库冻结题干、选项、答案与知识点，题库后续修改不影响已发布作业。
 */
@TableName("edu_homework_question")
@KeySequence("edu_homework_question_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduHomeworkQuestionDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long homeworkId;
    private Long questionId;
    private String questionNo;
    private BigDecimal score;
    private Integer sort;
    private String snapshotJson;
    private Integer snapshotVersion;
    private String snapshotHash;
    private LocalDateTime snapshotCapturedAt;

    @TableField(exist = false) private Integer questionType;
    @TableField(exist = false) private String stem;
    @TableField(exist = false) private String optionsJson;
    @TableField(exist = false) private String answer;
    @TableField(exist = false) private String analysis;
    @TableField(exist = false) private List<Long> knowledgePointIds;
    @TableField(exist = false) private List<String> knowledgePointNames;

    /** 冻结内容的结构；字段与题库题目保持一致，便于判分和展示。 */
    public record Snapshot(Integer questionType, String stem, String optionsJson, String answer,
                           String analysis, BigDecimal defaultScore,
                           List<Long> knowledgePointIds, List<String> knowledgePointNames) { }
}
