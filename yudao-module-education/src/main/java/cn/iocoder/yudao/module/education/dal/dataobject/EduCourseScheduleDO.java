package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalTime;

/** 教师课表。任课关系负责“教什么”，课表负责“何时、何地上课”。 */
@TableName("edu_timetable_item")
@KeySequence("edu_timetable_item_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduCourseScheduleDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long timetableId;
    @TableField(exist = false)
    private Long assignmentId;
    @TableField(exist = false)
    private Long academicYearId;
    @TableField(exist = false)
    private Integer semester;
    @TableField(exist = false)
    private Long campusId;
    @TableField(exist = false)
    private Long gradeId;
    @TableField(exist = false)
    private Long classId;
    private Long subjectId;
    private Long teacherId;
    @TableField(exist = false)
    private Long teacherUserId;
    /** 1=周一，7=周日。 */
    private Integer weekDay;
    /** 第几节课。 */
    private Integer lessonNo;
    private String timeSlotName;
    private LocalTime startTime;
    private LocalTime endTime;
    @TableField(exist = false)
    private Integer startWeek;
    @TableField(exist = false)
    private Integer endWeek;
    /** 0=每周，1=单周，2=双周。 */
    @TableField(exist = false)
    private Integer weekType;
    @TableField("classroom_name")
    private String classroom;
    private String remark;
    private Integer status;
}
