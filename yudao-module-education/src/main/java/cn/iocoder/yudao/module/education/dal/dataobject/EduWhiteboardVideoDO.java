package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName("edu_whiteboard_video")
@KeySequence("edu_whiteboard_video_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardVideoDO extends TenantBaseDO {

    public enum Status { LIVE, PROCESSING, READY, FAILED }

    @TableId private Long id;
    private Long sessionId;
    private Long whiteboardId;
    private Long ownerUserId;
    private String startNonce;
    private Status status;
    private String mimeType;
    private Integer chunkCount;
    private Long byteCount;
    private String qualities;
    private String liveIndexState;
    private Integer liveStartIndex;
    private Integer liveStartOffset;
    private LocalDateTime startedAt;
    private LocalDateTime lastUploadAt;
    private LocalDateTime finishedAt;
}
