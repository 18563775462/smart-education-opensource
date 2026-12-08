package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** 教学白板主档案。 */
@TableName("edu_whiteboard")
@KeySequence("edu_whiteboard_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long ownerUserId;
    private Long ownerTeacherId;
    private Long teachingAssignmentId;
    private Long academicYearId;
    private Long semesterId;
    private Integer semester;
    private Long campusId;
    private Long gradeId;
    private Long classId;
    private Long subjectId;
    private String title;
    private String description;
    private String coverUrl;
    /** 0=个人白板，1=学校公共白板。 */
    private Integer whiteboardType;
    private Integer pageCount;
    private Integer currentPageNo;
    /** 0=草稿，1=已发布，2=已归档。 */
    private Integer status;
    private Integer version;
    private LocalDateTime lastSavedTime;
    private String remark;
    @TableField(exist = false)
    private Boolean editable;
}
