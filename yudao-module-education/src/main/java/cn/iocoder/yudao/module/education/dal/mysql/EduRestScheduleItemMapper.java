package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduRestScheduleItemDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduRestScheduleItemMapper extends BaseMapperX<EduRestScheduleItemDO> {

    default List<EduRestScheduleItemDO> selectListByScheduleId(Long scheduleId) {
        return selectList(new LambdaQueryWrapperX<EduRestScheduleItemDO>()
                .eq(EduRestScheduleItemDO::getRestScheduleId, scheduleId)
                .orderByAsc(EduRestScheduleItemDO::getSort)
                .orderByAsc(EduRestScheduleItemDO::getId));
    }

    default void deleteByScheduleId(Long scheduleId) {
        delete(new LambdaQueryWrapperX<EduRestScheduleItemDO>()
                .eq(EduRestScheduleItemDO::getRestScheduleId, scheduleId));
    }
}
