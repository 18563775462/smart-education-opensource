package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** 教学白板课堂的 Agent V2 复盘记录。 */
@TableName("edu_whiteboard_session_review")
@KeySequence("edu_whiteboard_session_review_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardSessionReviewDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long sessionId;
    private Long whiteboardId;
    private Long operatorUserId;
    private String summary;
    private String strengthsJson;
    private String risksJson;
    private String suggestionsJson;
    private String statisticsJson;
    private String citationIdsJson;
    private String runtimeVersion;
    private LocalDateTime generatedTime;
}
