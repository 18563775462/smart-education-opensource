package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduHomeworkTargetDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

@Mapper
public interface EduHomeworkTargetMapper extends BaseMapperX<EduHomeworkTargetDO> {
    default List<EduHomeworkTargetDO> selectByHomeworkId(Long homeworkId) {
        return selectList(EduHomeworkTargetDO::getHomeworkId, homeworkId);
    }
    default List<EduHomeworkTargetDO> selectByClassIds(Collection<Long> classIds) {
        if (classIds == null || classIds.isEmpty()) return List.of();
        return selectList(new LambdaQueryWrapperX<EduHomeworkTargetDO>()
                .in(EduHomeworkTargetDO::getClassId, classIds));
    }
    default List<EduHomeworkTargetDO> selectByClassId(Long classId) {
        return selectList(EduHomeworkTargetDO::getClassId, classId);
    }
    default void deleteByHomeworkId(Long homeworkId) {
        delete(EduHomeworkTargetDO::getHomeworkId, homeworkId);
    }
}
