package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName("edu_discipline_rectification")
@KeySequence("edu_discipline_rectification_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduDisciplineRectificationDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long recordId;
    private String rectificationContent;
    private String rectificationResult;
    private Integer status;
    private Long submitUserId;
    private LocalDateTime submitTime;
    private Long reviewUserId;
    private LocalDateTime reviewTime;
    private String reviewRemark;
}
