package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardAssetPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardAssetDO;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.util.HashSet;

@Mapper
public interface EduWhiteboardAssetMapper extends BaseMapperX<EduWhiteboardAssetDO> {

    @Update("UPDATE edu_whiteboard_asset SET use_count = use_count + 1, update_time = NOW() "
            + "WHERE id = #{id} AND tenant_id = #{tenantId} AND deleted = 0")
    int incrementUseCount(@Param("id") Long id, @Param("tenantId") Long tenantId);

    default PageResult<EduWhiteboardAssetDO> selectPage(EduWhiteboardAssetPageReqVO reqVO,
            Long schoolId, Long currentUserId, EduDataScope scope) {
        var query = new LambdaQueryWrapperX<EduWhiteboardAssetDO>()
                .eq(EduWhiteboardAssetDO::getSchoolId, schoolId)
                .eqIfPresent(EduWhiteboardAssetDO::getAssetType, reqVO.getAssetType())
                .eqIfPresent(EduWhiteboardAssetDO::getComponentType, reqVO.getComponentType())
                .eqIfPresent(EduWhiteboardAssetDO::getSubjectId, reqVO.getSubjectId())
                .eqIfPresent(EduWhiteboardAssetDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduWhiteboardAssetDO::getSemester, reqVO.getSemester())
                .eqIfPresent(EduWhiteboardAssetDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduWhiteboardAssetDO::getUseCount)
                .orderByDesc(EduWhiteboardAssetDO::getId);
        if (StrUtil.isNotBlank(reqVO.getKeyword())) {
            query.and(item -> item.like(EduWhiteboardAssetDO::getName, reqVO.getKeyword())
                    .or().like(EduWhiteboardAssetDO::getUnitName, reqVO.getKeyword())
                    .or().like(EduWhiteboardAssetDO::getLessonName, reqVO.getKeyword()));
        }
        if (!scope.isAllSchool()) {
            query.and(access -> access.eq(EduWhiteboardAssetDO::getOwnerUserId, currentUserId)
                    .or(publicAsset -> publicAsset.eq(EduWhiteboardAssetDO::getAssetType, 1)
                            .and(content -> appendContentScope(content, scope))));
        }
        if (reqVO.getKnowledgePointId() != null) {
            query.inSql(EduWhiteboardAssetDO::getId,
                    "SELECT asset_id FROM edu_whiteboard_asset_knowledge_rel WHERE deleted = 0 AND knowledge_point_id = "
                            + reqVO.getKnowledgePointId());
        }
        return selectPage(reqVO, query);
    }

    private void appendContentScope(LambdaQueryWrapper<EduWhiteboardAssetDO> query, EduDataScope scope) {
        var grades = new HashSet<>(scope.getGradeIds());
        grades.addAll(scope.getReferenceGradeIds());
        boolean has = false;
        if (!scope.getManagedSubjectIds().isEmpty()) {
            query.in(EduWhiteboardAssetDO::getSubjectId, scope.getManagedSubjectIds());
            has = true;
        }
        if (scope.isBroadTeachingContent() && !grades.isEmpty()) {
            if (has) query.or();
            query.in(EduWhiteboardAssetDO::getGradeId, grades);
            has = true;
        }
        for (EduDataScope.SubjectGradePair pair : scope.getTeachingSubjectGradePairs()) {
            if (has) query.or();
            query.nested(item -> item.eq(EduWhiteboardAssetDO::getSubjectId, pair.subjectId())
                    .eq(EduWhiteboardAssetDO::getGradeId, pair.gradeId()));
            has = true;
        }
        if (!has) query.eq(EduWhiteboardAssetDO::getId, -1L);
    }
}
