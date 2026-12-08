package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

@TableName("edu_semester")
@KeySequence("edu_semester_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduSemesterDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long schoolYearId;
    private String semesterName;
    private Integer semesterNo;
    private LocalDate startDate;
    private LocalDate endDate;
    private Boolean currentFlag;
    private Integer status;
    private String remark;
}
