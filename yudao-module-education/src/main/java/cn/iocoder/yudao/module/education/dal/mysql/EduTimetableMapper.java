package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTimetableDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduTimetableMapper extends BaseMapperX<EduTimetableDO> {
    default EduTimetableDO selectCurrent(Long semesterId, Long classId) {
        return selectOne(new LambdaQueryWrapperX<EduTimetableDO>()
                .eq(EduTimetableDO::getSemesterId, semesterId)
                .eq(EduTimetableDO::getClassId, classId)
                .orderByDesc(EduTimetableDO::getVersionNo)
                .last("LIMIT 1"));
    }

    default List<EduTimetableDO> selectList(Long semesterId, Long classId) {
        return selectList(new LambdaQueryWrapperX<EduTimetableDO>()
                .eq(EduTimetableDO::getSemesterId, semesterId)
                .eqIfPresent(EduTimetableDO::getClassId, classId));
    }
}
