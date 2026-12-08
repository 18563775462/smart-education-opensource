package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Schema(description = "教育数据通用分页条件")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduPageReqVO extends PageParam {
    private String keyword;
    /** 由服务端根据当前租户强制写入，前端传值会被覆盖。 */
    private Long schoolId;
    private Long campusId;
    private Long academicYearId;
    private Long semesterId;
    private Long gradeId;
    private Long classId;
    private Long teacherId;
    private Long studentId;
    private Integer status;
    private Integer semester;
    private Integer examType;
    private Long examId;
    private Long subjectId;
    private Integer scoreStatus;
    /** 历史兼容的复练标记：0=待巩固，1=已标记完成；不能代表知识掌握。 */
    private Integer masterStatus;
    /** 排名范围：1=班级，2=年级。 */
    private Integer rankScope;
    /** 排名类型：1=单科，2=总分。 */
    private Integer rankType;
    /** 偏科报告月份 yyyy-MM；空表示所有历史月份。 */
    private String reportPeriodValue;
}
