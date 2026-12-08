package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduGuardianDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduGuardianMapper extends BaseMapperX<EduGuardianDO> {
    default EduGuardianDO selectByUserId(Long userId) {
        return selectOne(EduGuardianDO::getUserId, userId);
    }

    default PageResult<EduGuardianDO> selectPage(EduPageReqVO reqVO) {
        LambdaQueryWrapperX<EduGuardianDO> query = new LambdaQueryWrapperX<>();
        query.and(reqVO.getKeyword() != null && !reqVO.getKeyword().isEmpty(), wrapper -> wrapper
                .like(EduGuardianDO::getName, reqVO.getKeyword())
                .or().like(EduGuardianDO::getMobile, reqVO.getKeyword()));
        return selectPage(reqVO, query.eqIfPresent(EduGuardianDO::getSchoolId, reqVO.getSchoolId())
                .eqIfPresent(EduGuardianDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduGuardianDO::getId));
    }
}
