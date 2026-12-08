package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduCampusDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduCampusMapper extends BaseMapperX<EduCampusDO> {
    default PageResult<EduCampusDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduCampusDO>()
                .eqIfPresent(EduCampusDO::getSchoolId, reqVO.getSchoolId())
                .likeIfPresent(EduCampusDO::getName, reqVO.getKeyword())
                .eqIfPresent(EduCampusDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduCampusDO::getId));
    }
}
