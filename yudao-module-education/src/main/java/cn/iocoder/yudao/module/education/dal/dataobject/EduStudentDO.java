package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

@TableName("edu_student_profile")
@KeySequence("edu_student_profile_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduStudentDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    /** 可选的门户账号编号；不使用后台 system_users。 */
    private Long userId;
    private Long campusId;
    @TableField(exist = false)
    private Long academicYearId;
    private Long gradeId;
    private Long classId;
    private String studentNo;
    @TableField("student_name")
    private String name;
    @TableField("gender")
    private Integer sex;
    private String mobile;
    @TableField("id_card_no")
    private String idNumber;
    @TableField(exist = false)
    private LocalDate enrollmentDate;
    private LocalDate birthday;
    private String seatNo;
    private Boolean boardingFlag;
    private Integer enrollmentStatus;
    private Integer status;
    private String remark;
}
