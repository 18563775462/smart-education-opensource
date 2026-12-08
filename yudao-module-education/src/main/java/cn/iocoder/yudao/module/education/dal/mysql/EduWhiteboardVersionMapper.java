package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardVersionDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduWhiteboardVersionMapper extends BaseMapperX<EduWhiteboardVersionDO> {

    default List<EduWhiteboardVersionDO> selectRecentList(Long whiteboardId) {
        return selectList(new LambdaQueryWrapperX<EduWhiteboardVersionDO>()
                .eq(EduWhiteboardVersionDO::getWhiteboardId, whiteboardId)
                .orderByDesc(EduWhiteboardVersionDO::getVersionNo)
                .last("LIMIT 30"));
    }
}
