package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_class_teacher_rel")
@KeySequence("edu_class_teacher_rel_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduTeachingAssignmentDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    /** 真正持久化的学期；旧记录为空时不得猜成当前学期。 */
    private Long semesterId;
    @TableField(exist = false)
    private String termBindingStatus;
    @TableField(exist = false)
    private Long academicYearId;
    @TableField(exist = false)
    private Integer semester;
    @TableField(exist = false)
    private Long campusId;
    @TableField(exist = false)
    private Long gradeId;
    @TableField(exist = false)
    private String gradeName;
    @TableField(exist = false)
    private String className;
    @TableField(exist = false)
    private String subjectName;
    @TableField(exist = false)
    private String teacherName;
    private Long classId;
    private Long subjectId;
    private Long teacherId;
    private Integer roleType;
    private Boolean mainFlag;
    private java.time.LocalDate startDate;
    private java.time.LocalDate endDate;
    private String remark;
    @TableField(exist = false)
    private Long teacherUserId;
    private Integer status;
}
