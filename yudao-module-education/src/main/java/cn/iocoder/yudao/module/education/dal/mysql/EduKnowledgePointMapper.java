package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduKnowledgePointListReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduKnowledgePointDO;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;
import java.util.HashSet;

@Mapper
public interface EduKnowledgePointMapper extends BaseMapperX<EduKnowledgePointDO> {

    default List<EduKnowledgePointDO> selectList(EduKnowledgePointListReqVO reqVO, EduDataScope scope) {
        var query = new LambdaQueryWrapperX<EduKnowledgePointDO>();
        query.eqIfPresent(EduKnowledgePointDO::getSubjectId, reqVO.getSubjectId())
                .eqIfPresent(EduKnowledgePointDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduKnowledgePointDO::getSemester, reqVO.getSemester())
                .eqIfPresent(EduKnowledgePointDO::getStatus, reqVO.getStatus())
                .orderByAsc(EduKnowledgePointDO::getSort).orderByAsc(EduKnowledgePointDO::getId);
        appendContentScope(query, scope);
        if (StrUtil.isNotBlank(reqVO.getKeyword())) {
            query.and(item -> item.like(EduKnowledgePointDO::getName, reqVO.getKeyword())
                    .or().like(EduKnowledgePointDO::getCode, reqVO.getKeyword()));
        }
        return selectList(query);
    }

    private void appendContentScope(LambdaQueryWrapperX<EduKnowledgePointDO> query, EduDataScope scope) {
        if (scope.isAllSchool()) return;
        var grades = new HashSet<>(scope.getGradeIds()); grades.addAll(scope.getReferenceGradeIds());
        query.and(access -> {
            boolean has = false;
            if (!scope.getManagedSubjectIds().isEmpty()) {
                access.in(EduKnowledgePointDO::getSubjectId, scope.getManagedSubjectIds()); has = true;
            }
            if (scope.isBroadTeachingContent() && !grades.isEmpty()) {
                if (has) access.or(); access.in(EduKnowledgePointDO::getGradeId, grades); has = true;
            }
            for (EduDataScope.SubjectGradePair pair : scope.getTeachingSubjectGradePairs()) {
                if (has) access.or();
                access.nested(item -> item.eq(EduKnowledgePointDO::getSubjectId, pair.subjectId())
                        .eq(EduKnowledgePointDO::getGradeId, pair.gradeId()));
                has = true;
            }
            if (!has) access.eq(EduKnowledgePointDO::getId, -1L);
        });
    }

    default EduKnowledgePointDO selectByScopeAndCode(Long subjectId, Long gradeId, Integer semester, String code) {
        return selectOne(new LambdaQueryWrapperX<EduKnowledgePointDO>()
                .eq(EduKnowledgePointDO::getSubjectId, subjectId)
                .eq(EduKnowledgePointDO::getGradeId, gradeId)
                .eq(EduKnowledgePointDO::getSemester, semester)
                .eq(EduKnowledgePointDO::getCode, code));
    }

    default List<EduKnowledgePointDO> selectListByParentId(Long parentId) {
        return selectList(EduKnowledgePointDO::getParentId, parentId);
    }
}
