package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_whiteboard_video_chunk")
@KeySequence("edu_whiteboard_video_chunk_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardVideoChunkDO extends TenantBaseDO {

    @TableId private Long id;
    private Long recordingId;
    private Integer chunkIndex;
    private Long byteOffset;
    private Integer byteLength;
    private String sha256;
}
