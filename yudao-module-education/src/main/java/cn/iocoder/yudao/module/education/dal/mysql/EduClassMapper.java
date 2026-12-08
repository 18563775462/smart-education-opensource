package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduClassDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduClassMapper extends BaseMapperX<EduClassDO> {
    default PageResult<EduClassDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduClassDO>()
                .eqIfPresent(EduClassDO::getSchoolId, reqVO.getSchoolId())
                .likeIfPresent(EduClassDO::getName, reqVO.getKeyword())
                .eqIfPresent(EduClassDO::getCampusId, reqVO.getCampusId())
                .eqIfPresent(EduClassDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduClassDO::getStatus, reqVO.getStatus())
                .orderByAsc(EduClassDO::getClassNo).orderByDesc(EduClassDO::getId));
    }

    default List<EduClassDO> selectListByHeadTeacherId(Long teacherId) {
        return selectList(EduClassDO::getHeadTeacherId, teacherId);
    }
}
