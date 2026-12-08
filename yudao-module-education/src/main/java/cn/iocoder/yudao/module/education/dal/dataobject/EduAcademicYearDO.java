package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

@TableName("edu_school_year")
@KeySequence("edu_school_year_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduAcademicYearDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    @TableField("year_name")
    private String name;
    private LocalDate startDate;
    private LocalDate endDate;
    @TableField("current_flag")
    @JsonProperty("current")
    private Boolean currentFlag;
    private Integer status;
    private String remark;
}
