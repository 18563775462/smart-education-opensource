package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_whiteboard_asset_knowledge_rel")
@KeySequence("edu_whiteboard_asset_knowledge_rel_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardAssetKnowledgeRelDO extends TenantBaseDO {
    @TableId private Long id;
    private Long assetId;
    private Long knowledgePointId;
}
