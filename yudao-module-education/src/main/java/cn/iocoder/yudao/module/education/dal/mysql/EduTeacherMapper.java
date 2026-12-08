package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTeacherDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduTeacherMapper extends BaseMapperX<EduTeacherDO> {
    default PageResult<EduTeacherDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduTeacherDO>()
                .eqIfPresent(EduTeacherDO::getSchoolId, reqVO.getSchoolId())
                .likeIfPresent(EduTeacherDO::getTeacherNo, reqVO.getKeyword())
                .eqIfPresent(EduTeacherDO::getCampusId, reqVO.getCampusId())
                .eqIfPresent(EduTeacherDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduTeacherDO::getId));
    }

    default EduTeacherDO selectByUserId(Long userId) {
        return selectOne(EduTeacherDO::getUserId, userId);
    }

    default EduTeacherDO selectByEmployeeId(Long employeeId) {
        return selectOne(EduTeacherDO::getEmployeeId, employeeId);
    }

}
