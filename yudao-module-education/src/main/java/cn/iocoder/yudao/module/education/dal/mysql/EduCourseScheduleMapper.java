package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduCourseScheduleDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;
import java.util.Collection;

@Mapper
public interface EduCourseScheduleMapper extends BaseMapperX<EduCourseScheduleDO> {

    default List<EduCourseScheduleDO> selectListByTimetableIds(Collection<Long> timetableIds, Long teacherId) {
        return selectList(new LambdaQueryWrapperX<EduCourseScheduleDO>()
                .in(EduCourseScheduleDO::getTimetableId, timetableIds)
                .eqIfPresent(EduCourseScheduleDO::getTeacherId, teacherId)
                .orderByAsc(EduCourseScheduleDO::getLessonNo)
                .orderByAsc(EduCourseScheduleDO::getWeekDay));
    }

    default List<EduCourseScheduleDO> selectCandidates(EduCourseScheduleDO item) {
        return selectList(new LambdaQueryWrapperX<EduCourseScheduleDO>()
                .eq(EduCourseScheduleDO::getWeekDay, item.getWeekDay())
                .eq(EduCourseScheduleDO::getLessonNo, item.getLessonNo())
                .neIfPresent(EduCourseScheduleDO::getId, item.getId())
                .and(wrapper -> wrapper.eq(EduCourseScheduleDO::getTeacherId, item.getTeacherId())
                        .or().eq(EduCourseScheduleDO::getTimetableId, item.getTimetableId())));
    }
}
