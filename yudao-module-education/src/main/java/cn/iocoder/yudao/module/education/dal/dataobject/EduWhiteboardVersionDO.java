package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 教学白板完整版本快照。 */
@TableName("edu_whiteboard_version")
@KeySequence("edu_whiteboard_version_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardVersionDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long whiteboardId;
    private Integer versionNo;
    private Integer pageCount;
    private String snapshotJson;
    /** 0=自动保存，1=手动保存，2=版本恢复。 */
    private Integer saveType;
    private String remark;
}
