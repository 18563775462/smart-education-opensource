package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName("edu_wrong_question")
@KeySequence("edu_wrong_question_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWrongQuestionDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long studentId;
    private Long questionId;
    private Long subjectId;
    private Long gradeId;
    private Long classId;
    private Integer sourceType;
    private Long sourceId;
    private Integer wrongCount;
    @TableField("latest_wrong_time") private LocalDateTime lastWrongTime;
    /** 历史兼容字段，仅作复练进度标记，不能作为知识掌握证据。 */
    private Integer masterStatus;
    @TableField(exist = false)
    private cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionEvidenceRespVO reviewEvidence;

    @TableField(exist = false) private String studentNo;
    @TableField(exist = false) private String studentName;
    @TableField(exist = false) private String subjectName;
    @TableField(exist = false) private String questionStem;
    @TableField(exist = false) private Integer questionType;
    @TableField(exist = false) private String snapshotStatus;
    @TableField(exist = false) private Long sourcePaperQuestionId;
}
