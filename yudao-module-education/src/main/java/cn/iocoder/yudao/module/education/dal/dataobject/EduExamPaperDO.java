package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.util.List;

@TableName("edu_exam_paper")
@KeySequence("edu_exam_paper_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduExamPaperDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long examId;
    private Long examSubjectId;
    private Long subjectId;
    private Long gradeId;
    private String name;
    private BigDecimal totalScore;
    private Integer status;
    private String remark;
    /** 最近一次自动组卷的出卷蓝图 JSON，仅作生成条件记录，不参与判卷。 */
    private String blueprintJson;
    /** 打印与导出设置 JSON：手动分页、装订线、得分栏等，仅影响排版。 */
    private String printOptionsJson;
    @TableField(exist = false) private List<EduExamPaperQuestionDO> questions;
}
