package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

@TableName("edu_teacher_profile")
@KeySequence("edu_teacher_profile_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduTeacherDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long employeeId;
    private Long userId;
    private Long campusId;
    private String teacherNo;
    @TableField(exist = false)
    private String qualificationNo;
    @TableField(exist = false)
    private LocalDate qualificationExpireDate;
    @TableField("title_level")
    private String professionalTitle;
    @TableField(exist = false)
    private String specialty;
    private Integer gender;
    private String mobile;
    @TableField("id_card_no")
    private String idNumber;
    private Integer teacherType;
    private LocalDate entryDate;
    private Integer status;
    @TableField("teacher_name")
    private String name;
    private String remark;
}
