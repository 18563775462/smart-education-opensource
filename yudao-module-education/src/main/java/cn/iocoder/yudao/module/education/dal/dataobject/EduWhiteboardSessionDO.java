package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName("edu_whiteboard_session")
@KeySequence("edu_whiteboard_session_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardSessionDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long whiteboardId;
    private Long teachingAssignmentId;
    private Long timetableItemId;
    private Long academicYearId;
    private Long semesterId;
    private Long campusId;
    private Long gradeId;
    private Long classId;
    private Long subjectId;
    private Long teacherId;
    private Long teacherUserId;
    private Integer currentPageNo;
    private Boolean allowStudentWrite;
    private Integer participantCount;
    private Integer interactionCount;
    private Integer operationCount;
    private Integer status;
    private LocalDateTime startedTime;
    private LocalDateTime endedTime;
    @TableField(exist = false)
    private String whiteboardTitle;
}
