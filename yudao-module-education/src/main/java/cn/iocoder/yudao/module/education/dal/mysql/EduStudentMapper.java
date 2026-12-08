package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

@Mapper
public interface EduStudentMapper extends BaseMapperX<EduStudentDO> {
    default EduStudentDO selectByStudentNo(String studentNo) {
        return selectOne(EduStudentDO::getStudentNo, studentNo);
    }

    default EduStudentDO selectByUserId(Long userId) {
        return selectOne(EduStudentDO::getUserId, userId);
    }

    default PageResult<EduStudentDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, buildQuery(reqVO));
    }

    default List<EduStudentDO> selectList(EduPageReqVO reqVO) {
        return selectList(buildQuery(reqVO));
    }

    default List<EduStudentDO> selectListByClassIds(Collection<Long> classIds) {
        return selectList(EduStudentDO::getClassId, classIds);
    }

    default LambdaQueryWrapperX<EduStudentDO> buildQuery(EduPageReqVO reqVO) {
        LambdaQueryWrapperX<EduStudentDO> query = new LambdaQueryWrapperX<>();
        query.and(reqVO.getKeyword() != null && !reqVO.getKeyword().isEmpty(), wrapper -> wrapper
                .like(EduStudentDO::getName, reqVO.getKeyword())
                .or().like(EduStudentDO::getStudentNo, reqVO.getKeyword()));
        return query.eqIfPresent(EduStudentDO::getCampusId, reqVO.getCampusId())
                .eqIfPresent(EduStudentDO::getSchoolId, reqVO.getSchoolId())
                .eqIfPresent(EduStudentDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduStudentDO::getClassId, reqVO.getClassId())
                .eqIfPresent(EduStudentDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduStudentDO::getId);
    }
}
