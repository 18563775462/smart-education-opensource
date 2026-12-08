package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_exam_room")
@KeySequence("edu_exam_room_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduExamRoomDO extends TenantBaseDO {
    @TableId private Long id;
    private Long examId;
    private Long campusId;
    private Long gradeId;
    private String name;
    private String building;
    private Integer capacity;
    private Integer sort;
    private Integer status;
    private String remark;
}
