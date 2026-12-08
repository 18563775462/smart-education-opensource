package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

@TableName("edu_timetable")
@KeySequence("edu_timetable_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduTimetableDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long semesterId;
    private Long gradeId;
    private Long classId;
    private Integer versionNo;
    private LocalDate effectiveDate;
    private Integer status;
    private Boolean publishedFlag;
    private String remark;
}
