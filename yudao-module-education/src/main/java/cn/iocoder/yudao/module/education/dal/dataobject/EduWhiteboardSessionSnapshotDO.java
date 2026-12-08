package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** 开始授课时冻结的完整白板页面，保证后续编辑不会篡改历史回放。 */
@TableName("edu_whiteboard_session_snapshot")
@KeySequence("edu_whiteboard_session_snapshot_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardSessionSnapshotDO extends TenantBaseDO {
    @TableId private Long id;
    private Long sessionId;
    private Long whiteboardId;
    private Integer pageCount;
    private Integer initialPageNo;
    private String pagesJson;
    private LocalDateTime capturedTime;
}
