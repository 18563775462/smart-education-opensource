package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_grade")
@KeySequence("edu_grade_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduGradeDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long campusId;
    @TableField(exist = false)
    private Long academicYearId;
    @TableField("grade_name")
    private String name;
    @TableField("grade_code")
    private String code;
    private Integer stage;
    private Integer entryYear;
    private Integer graduateYear;
    @TableField(exist = false)
    private Integer sort;
    private Integer status;
    private String remark;
}
