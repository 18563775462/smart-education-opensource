package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamRankSnapshotDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;

@Mapper
public interface EduExamRankSnapshotMapper extends BaseMapperX<EduExamRankSnapshotDO> {
    default PageResult<EduExamRankSnapshotDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduExamRankSnapshotDO>()
                .eqIfPresent(EduExamRankSnapshotDO::getSchoolId, reqVO.getSchoolId())
                .eqIfPresent(EduExamRankSnapshotDO::getExamId, reqVO.getExamId())
                .eqIfPresent(EduExamRankSnapshotDO::getStudentId, reqVO.getStudentId())
                .eqIfPresent(EduExamRankSnapshotDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduExamRankSnapshotDO::getClassId, reqVO.getClassId())
                .eqIfPresent(EduExamRankSnapshotDO::getSubjectId, reqVO.getSubjectId())
                .eqIfPresent(EduExamRankSnapshotDO::getRankScope, reqVO.getRankScope())
                .eqIfPresent(EduExamRankSnapshotDO::getRankType, reqVO.getRankType())
                .orderByAsc(EduExamRankSnapshotDO::getRankNo)
                .orderByDesc(EduExamRankSnapshotDO::getSnapshotTime));
    }
    default void deleteSubjectRanks(Collection<Long> examIds, Long subjectId, Integer rankScope) {
        delete(new LambdaQueryWrapperX<EduExamRankSnapshotDO>()
                .in(EduExamRankSnapshotDO::getExamId, examIds)
                .eq(EduExamRankSnapshotDO::getSubjectId, subjectId)
                .eq(EduExamRankSnapshotDO::getRankScope, rankScope)
                .eq(EduExamRankSnapshotDO::getRankType, 1));
    }

    default List<EduExamRankSnapshotDO> selectByScores(Collection<Long> examIds, Long subjectId) {
        return selectList(new LambdaQueryWrapperX<EduExamRankSnapshotDO>()
                .in(EduExamRankSnapshotDO::getExamId, examIds)
                .eq(EduExamRankSnapshotDO::getSubjectId, subjectId)
                .eq(EduExamRankSnapshotDO::getRankType, 1));
    }

    default EduExamRankSnapshotDO selectRank(Long examId, Long studentId, Long subjectId, Integer rankScope) {
        return selectOne(new LambdaQueryWrapperX<EduExamRankSnapshotDO>()
                .eq(EduExamRankSnapshotDO::getExamId, examId)
                .eq(EduExamRankSnapshotDO::getStudentId, studentId)
                .eq(EduExamRankSnapshotDO::getSubjectId, subjectId)
                .eq(EduExamRankSnapshotDO::getRankScope, rankScope)
                .eq(EduExamRankSnapshotDO::getRankType, 1)
                .orderByDesc(EduExamRankSnapshotDO::getSnapshotTime)
                .last("LIMIT 1"));
    }

    default List<EduExamRankSnapshotDO> selectRanks(Collection<Long> examIds, Collection<Long> subjectIds,
                                                    Collection<Long> studentIds, Integer rankScope) {
        return selectList(new LambdaQueryWrapperX<EduExamRankSnapshotDO>()
                .in(EduExamRankSnapshotDO::getExamId, examIds)
                .in(EduExamRankSnapshotDO::getSubjectId, subjectIds)
                .in(EduExamRankSnapshotDO::getStudentId, studentIds)
                .eq(EduExamRankSnapshotDO::getRankScope, rankScope)
                .eq(EduExamRankSnapshotDO::getRankType, 1)
                .orderByDesc(EduExamRankSnapshotDO::getSnapshotTime));
    }
}
