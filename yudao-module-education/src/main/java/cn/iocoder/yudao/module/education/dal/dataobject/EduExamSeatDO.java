package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_exam_seat")
@KeySequence("edu_exam_seat_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduExamSeatDO extends TenantBaseDO {
    @TableId private Long id;
    private Long examId;
    private Long roomId;
    private Long studentId;
    private Long sourceExamId;
    private Long subjectId;
    private Long campusId;
    private Long gradeId;
    private Long classId;
    private Integer seatNo;
    private Integer sourceRank;
    private Integer ruleType;

    @TableField(exist = false) private String roomName;
    @TableField(exist = false) private String studentNo;
    @TableField(exist = false) private String studentName;
}
