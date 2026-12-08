package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamScoreDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;
import java.util.Collection;

@Mapper
public interface EduExamScoreMapper extends BaseMapperX<EduExamScoreDO> {
    default PageResult<EduExamScoreDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, buildQuery(reqVO));
    }

    default PageResult<EduExamScoreDO> selectPublishedStudentPage(EduPageReqVO reqVO, Collection<Long> examIds) {
        return selectPage(reqVO, buildQuery(reqVO).in(EduExamScoreDO::getExamId, examIds));
    }

    default List<EduExamScoreDO> selectList(Long examId, Long subjectId) {
        return selectList(new LambdaQueryWrapperX<EduExamScoreDO>()
                .eq(EduExamScoreDO::getExamId, examId)
                .eq(EduExamScoreDO::getSubjectId, subjectId)
                .orderByAsc(EduExamScoreDO::getAbsentFlag).orderByDesc(EduExamScoreDO::getScore));
    }

    default List<EduExamScoreDO> selectList(Collection<Long> examIds, Long subjectId) {
        return selectList(new LambdaQueryWrapperX<EduExamScoreDO>()
                .in(EduExamScoreDO::getExamId, examIds)
                .eq(EduExamScoreDO::getSubjectId, subjectId));
    }

    default EduExamScoreDO selectByUnique(Long examId, Long subjectId, Long studentId) {
        return selectOne(new LambdaQueryWrapperX<EduExamScoreDO>()
                .eq(EduExamScoreDO::getExamId, examId)
                .eq(EduExamScoreDO::getSubjectId, subjectId)
                .eq(EduExamScoreDO::getStudentId, studentId).last("FOR UPDATE"));
    }

    default List<EduExamScoreDO> selectListForUpdate(Collection<Long> examIds, Long subjectId) {
        if (examIds.isEmpty()) return List.of();
        return selectList(new LambdaQueryWrapperX<EduExamScoreDO>()
                .in(EduExamScoreDO::getExamId, examIds)
                .eq(EduExamScoreDO::getSubjectId, subjectId)
                .orderByAsc(EduExamScoreDO::getId).last("FOR UPDATE"));
    }

    default List<EduExamScoreDO> selectListByStudentId(Long studentId) {
        return selectList(new LambdaQueryWrapperX<EduExamScoreDO>()
                .eq(EduExamScoreDO::getStudentId, studentId)
                .orderByDesc(EduExamScoreDO::getId));
    }

    default List<EduExamScoreDO> selectListByClassId(Long classId) {
        return selectList(new LambdaQueryWrapperX<EduExamScoreDO>()
                .eq(EduExamScoreDO::getClassId, classId)
                .orderByDesc(EduExamScoreDO::getId));
    }

    default LambdaQueryWrapperX<EduExamScoreDO> buildQuery(EduPageReqVO reqVO) {
        LambdaQueryWrapperX<EduExamScoreDO> query = new LambdaQueryWrapperX<EduExamScoreDO>()
                .eqIfPresent(EduExamScoreDO::getSchoolId, reqVO.getSchoolId())
                .eqIfPresent(EduExamScoreDO::getExamId, reqVO.getExamId())
                .eqIfPresent(EduExamScoreDO::getSubjectId, reqVO.getSubjectId())
                .eqIfPresent(EduExamScoreDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduExamScoreDO::getClassId, reqVO.getClassId())
                .eqIfPresent(EduExamScoreDO::getStudentId, reqVO.getStudentId())
                .eqIfPresent(EduExamScoreDO::getAbsentFlag,
                        reqVO.getScoreStatus() == null ? null : reqVO.getScoreStatus() != 0);
        query.orderByAsc(EduExamScoreDO::getAbsentFlag).orderByDesc(EduExamScoreDO::getScore)
                .orderByDesc(EduExamScoreDO::getId);
        return query;
    }
}
