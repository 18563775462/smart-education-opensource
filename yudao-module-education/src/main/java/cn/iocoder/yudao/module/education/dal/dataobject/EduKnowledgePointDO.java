package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

@TableName("edu_knowledge_point")
@KeySequence("edu_knowledge_point_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduKnowledgePointDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long subjectId;
    private Long gradeId;
    private Integer semester;
    private Long parentId;
    @TableField("knowledge_name") private String name;
    @TableField("knowledge_code") private String code;
    @TableField("knowledge_level") private Integer level;
    private Integer sort;
    private Integer status;
    private String description;
    private String remark;

    @TableField(exist = false) private String subjectName;
    @TableField(exist = false) private String gradeName;
    @TableField(exist = false) private Long questionCount;
    @TableField(exist = false) private Long answerCount;
    /** 仅已核验试卷快照中的人工复核逐题错分记录数，非错题本累计次数。 */
    @TableField(exist = false) private Long wrongCount;
    /** 核验样本数为0时为null，不以0%冒充无作答证据。 */
    @TableField(exist = false) private BigDecimal accuracyRate;
    @TableField(exist = false) private String statsBasis;
    @TableField(exist = false) private String statsCoverageNote;
    @TableField(exist = false) private Boolean editable;
}
