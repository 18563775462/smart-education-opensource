package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduGradeDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduGradeMapper extends BaseMapperX<EduGradeDO> {
    default PageResult<EduGradeDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduGradeDO>()
                .eqIfPresent(EduGradeDO::getSchoolId, reqVO.getSchoolId())
                .likeIfPresent(EduGradeDO::getName, reqVO.getKeyword())
                .eqIfPresent(EduGradeDO::getCampusId, reqVO.getCampusId())
                .eqIfPresent(EduGradeDO::getStatus, reqVO.getStatus())
                .orderByAsc(EduGradeDO::getEntryYear).orderByDesc(EduGradeDO::getId));
    }
}
