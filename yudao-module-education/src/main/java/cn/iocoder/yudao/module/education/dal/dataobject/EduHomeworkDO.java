package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("edu_homework")
@KeySequence("edu_homework_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduHomeworkDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long semesterId;
    private Long subjectId;
    private Long teacherId;
    private Long ownerUserId;
    private String title;
    private String content;
    private LocalDateTime deadline;
    private Boolean allowLate;
    /** 作业满分，默认 100。 */
    private BigDecimal fullScore;
    /** 0 草稿，1 已发布，2 已关闭。 */
    private Integer status;
    private LocalDateTime publishTime;
    /** 定时发布时间；为空表示立即发布。 */
    private LocalDateTime scheduledPublishTime;
}
