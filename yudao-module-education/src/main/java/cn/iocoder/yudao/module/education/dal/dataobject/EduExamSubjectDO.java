package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

@TableName("edu_exam_subject")
@KeySequence("edu_exam_subject_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduExamSubjectDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long examId;
    private Long subjectId;
    private BigDecimal fullScore;
    private BigDecimal passScore;
    private BigDecimal weight;
    private Integer sort;
    private String remark;
}
