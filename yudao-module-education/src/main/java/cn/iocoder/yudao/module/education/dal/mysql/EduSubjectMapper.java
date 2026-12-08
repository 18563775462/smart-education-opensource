package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduSubjectMapper extends BaseMapperX<EduSubjectDO> {
    default EduSubjectDO selectByCode(String code) {
        return selectOne(EduSubjectDO::getCode, code);
    }

    default PageResult<EduSubjectDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduSubjectDO>()
                .eqIfPresent(EduSubjectDO::getSchoolId, reqVO.getSchoolId())
                .likeIfPresent(EduSubjectDO::getName, reqVO.getKeyword())
                .eqIfPresent(EduSubjectDO::getStatus, reqVO.getStatus())
                .orderByAsc(EduSubjectDO::getSort).orderByDesc(EduSubjectDO::getId));
    }
}
