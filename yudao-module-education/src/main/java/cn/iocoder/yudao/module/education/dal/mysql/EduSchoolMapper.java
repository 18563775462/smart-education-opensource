package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSchoolDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduSchoolMapper extends BaseMapperX<EduSchoolDO> {
    default EduSchoolDO selectCurrentSchool() {
        return selectOne(new LambdaQueryWrapperX<EduSchoolDO>()
                .orderByDesc(EduSchoolDO::getStatus)
                .orderByAsc(EduSchoolDO::getId)
                .last("LIMIT 1"));
    }

    default PageResult<EduSchoolDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduSchoolDO>()
                .likeIfPresent(EduSchoolDO::getSchoolName, reqVO.getKeyword())
                .eqIfPresent(EduSchoolDO::getStatus, reqVO.getStatus())
                .orderByAsc(EduSchoolDO::getId));
    }
}
