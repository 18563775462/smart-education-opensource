package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.util.List;

@TableName("edu_learning_plan")
@KeySequence("edu_learning_plan_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduLearningPlanDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long studentId;
    private Long sourceReportId;
    private String planTitle;
    private Integer planType;
    private Long targetSubjectId;
    private String targetKnowledgeJson;
    private String planContent;
    private LocalDate startDate;
    private LocalDate endDate;
    private Integer completionStatus;
    @TableField(exist = false) private String studentName;
    @TableField(exist = false) private String studentNo;
    @TableField(exist = false) private String subjectName;
    @TableField(exist = false) private List<EduLearningPlanItemDO> items;
}
