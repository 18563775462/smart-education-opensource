package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamRoomDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduExamRoomMapper extends BaseMapperX<EduExamRoomDO> {
    default List<EduExamRoomDO> selectListByExamId(Long examId, Integer status) {
        return selectList(new LambdaQueryWrapperX<EduExamRoomDO>()
                .eq(EduExamRoomDO::getExamId, examId)
                .eqIfPresent(EduExamRoomDO::getStatus, status)
                .orderByAsc(EduExamRoomDO::getSort).orderByAsc(EduExamRoomDO::getId));
    }
}
