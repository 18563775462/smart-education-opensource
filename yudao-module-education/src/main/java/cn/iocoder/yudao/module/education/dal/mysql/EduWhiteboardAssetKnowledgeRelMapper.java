package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardAssetKnowledgeRelDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

@Mapper
public interface EduWhiteboardAssetKnowledgeRelMapper extends BaseMapperX<EduWhiteboardAssetKnowledgeRelDO> {
    default List<EduWhiteboardAssetKnowledgeRelDO> selectListByAssetIds(Collection<Long> assetIds) {
        if (assetIds == null || assetIds.isEmpty()) return List.of();
        return selectList(new LambdaQueryWrapperX<EduWhiteboardAssetKnowledgeRelDO>()
                .in(EduWhiteboardAssetKnowledgeRelDO::getAssetId, assetIds));
    }

    /** 关系采用物理删除，避免同一知识点反复编辑时和 deleted 唯一键冲突。 */
    @Delete("DELETE FROM edu_whiteboard_asset_knowledge_rel WHERE asset_id = #{assetId} AND tenant_id = #{tenantId}")
    void deleteByAssetId(@Param("assetId") Long assetId, @Param("tenantId") Long tenantId);
}
