package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 升学档案中的一场考试快照。 */
@TableName("edu_enrollment_archive_item")
@KeySequence("edu_enrollment_archive_item_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduEnrollmentArchiveItemDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long archiveId;
    private Long examId;
    private String examName;
    private Integer examType;
    private Long subjectId;
    private BigDecimal scoreValue;
    private Integer classRankNo;
    private Integer gradeRankNo;
    private String snapshotJson;
}
