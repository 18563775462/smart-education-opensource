package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_class")
@KeySequence("edu_class_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduClassDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long campusId;
    @TableField(exist = false)
    private Long academicYearId;
    private Long gradeId;
    @TableField("class_name")
    private String name;
    @TableField("class_code")
    private String code;
    private Long headTeacherId;
    private Integer classNo;
    /** 班级入学年份（跟班制升级锚点），例如 2026 级七年级班为 2026。 */
    private Integer entryYear;
    private String classroomName;
    private Integer studentCount;
    @TableField(exist = false)
    private Integer sort;
    private Integer status;
    private String remark;
}
