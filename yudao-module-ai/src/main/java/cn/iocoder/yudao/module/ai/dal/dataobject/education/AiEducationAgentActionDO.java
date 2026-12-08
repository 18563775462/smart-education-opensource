package cn.iocoder.yudao.module.ai.dal.dataobject.education;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;
import java.time.LocalTime;

@TableName("ai_education_agent_action")
@KeySequence("ai_education_agent_action_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class AiEducationAgentActionDO extends TenantBaseDO {

    public static final String TYPE_CREATE_SCHEDULE = "CREATE_SCHEDULE";
    public static final String TYPE_CREATE_TEACHER = "CREATE_TEACHER";
    public static final String TYPE_BATCH_SAVE_SCORE = "BATCH_SAVE_SCORE";
    public static final String TYPE_CREATE_STUDENT = "CREATE_STUDENT";
    public static final String TYPE_CREATE_EXAM = "CREATE_EXAM";
    public static final String TYPE_CREATE_QUESTION_BANK = "CREATE_QUESTION_BANK";
    public static final String TYPE_CREATE_EXAM_ROOM = "CREATE_EXAM_ROOM";
    public static final String TYPE_SAVE_STUDENT = "SAVE_STUDENT";
    public static final String TYPE_SAVE_EXAM = "SAVE_EXAM";
    public static final String TYPE_SAVE_QUESTION_BANK = "SAVE_QUESTION_BANK";
    public static final String TYPE_SAVE_QUESTION = "SAVE_QUESTION";
    public static final String TYPE_BATCH_SAVE_QUESTION = "BATCH_SAVE_QUESTION";
    public static final String TYPE_SAVE_EXAM_PAPER = "SAVE_EXAM_PAPER";
    public static final String TYPE_SAVE_EXAM_ROOM = "SAVE_EXAM_ROOM";
    public static final String TYPE_GENERATE_EXAM_SEATS = "GENERATE_EXAM_SEATS";
    public static final String TYPE_UPDATE_SELF_CONTACT = "UPDATE_SELF_CONTACT";
    public static final String TYPE_UPDATE_MY_LEARNING_PROGRESS = "UPDATE_MY_LEARNING_PROGRESS";
    public static final String TYPE_CREATE_LEARNING_PLAN = "CREATE_LEARNING_PLAN";
    public static final String TYPE_CREATE_PSYCH_CONSULTATION = "CREATE_PSYCH_CONSULTATION";
    public static final String TYPE_CREATE_TREEHOLE_POST = "CREATE_TREEHOLE_POST";
    public static final String TYPE_SUBMIT_PSYCH_ASSESSMENT = "SUBMIT_PSYCH_ASSESSMENT";
    public static final String TYPE_CREATE_SELF_GROWTH_RECORD = "CREATE_SELF_GROWTH_RECORD";
    public static final String TYPE_DELETE_RESOURCE = "DELETE_RESOURCE";
    public static final String TYPE_START_GRADING_JOB = "START_GRADING_JOB";
    public static final String TYPE_SAVE_HOMEWORK_GRADE = "SAVE_HOMEWORK_GRADE";
    public static final int STATUS_PENDING = 0;
    public static final int STATUS_EXECUTING = 1;
    public static final int STATUS_EXECUTED = 2;
    public static final int STATUS_CANCELLED = 3;

    @TableId
    private Long id;
    private Long conversationId;
    private Long messageId;
    private Long userId;
    private String actionType;
    private Integer actionStatus;
    private String approvalId;
    private String approvalReason;
    private String proposalFingerprint;
    private LocalDateTime expiresAt;
    private LocalDateTime confirmTime;
    private Long resultId;
    private String scopeSnapshot;
    /** 受控业务请求 JSON；确认时反序列化后再次校验。 */
    private String payload;
    /** 页面展示用脱敏预览 JSON。 */
    private String preview;

    private Long assignmentId;
    private Integer weekDay;
    private Integer lessonNo;
    private LocalTime startTime;
    private LocalTime endTime;
    private Integer startWeek;
    private Integer endWeek;
    private Integer weekType;
    private String classroom;
    private String remark;
    private Integer scheduleStatus;

    /** 预览时从任课关系补全，仅用于展示和确认前核对。 */
    private Long campusId;
    private Long gradeId;
    private Long classId;
    private Long subjectId;
    private Long teacherId;

}
