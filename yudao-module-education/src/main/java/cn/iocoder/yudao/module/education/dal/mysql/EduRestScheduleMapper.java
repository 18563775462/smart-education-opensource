package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduRestScheduleDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduRestScheduleMapper extends BaseMapperX<EduRestScheduleDO> {

    default PageResult<EduRestScheduleDO> selectPage(EduPageReqVO reqVO, Long schoolId) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduRestScheduleDO>()
                .eq(EduRestScheduleDO::getSchoolId, schoolId)
                .eqIfPresent(EduRestScheduleDO::getSemesterId, reqVO.getSemesterId())
                .eqIfPresent(EduRestScheduleDO::getStatus, reqVO.getStatus())
                .likeIfPresent(EduRestScheduleDO::getScheduleName, reqVO.getKeyword())
                .orderByDesc(EduRestScheduleDO::getId));
    }
}
