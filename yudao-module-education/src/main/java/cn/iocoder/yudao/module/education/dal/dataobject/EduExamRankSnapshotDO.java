package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("edu_exam_rank_snapshot")
@KeySequence("edu_exam_rank_snapshot_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduExamRankSnapshotDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long examId;
    private Long studentId;
    private Long gradeId;
    private Long classId;
    private Long subjectId;
    /** 1 班级，2 年级。 */
    private Integer rankScope;
    /** 1 单科，2 总分。 */
    private Integer rankType;
    private Integer rankNo;
    private Integer participantCount;
    private BigDecimal scoreValue;
    private LocalDateTime snapshotTime;
    @TableField(exist = false) private String examName;
    @TableField(exist = false) private String studentName;
    @TableField(exist = false) private String studentNo;
    @TableField(exist = false) private String subjectName;
    @TableField(exist = false) private String className;
}
