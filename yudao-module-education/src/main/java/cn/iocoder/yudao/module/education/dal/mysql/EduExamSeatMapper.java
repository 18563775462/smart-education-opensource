package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamSeatDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduExamSeatMapper extends BaseMapperX<EduExamSeatDO> {
    default List<EduExamSeatDO> selectListByExamId(Long examId) {
        return selectList(new LambdaQueryWrapperX<EduExamSeatDO>()
                .eq(EduExamSeatDO::getExamId, examId)
                .orderByAsc(EduExamSeatDO::getRoomId).orderByAsc(EduExamSeatDO::getSeatNo));
    }

    default void deleteByExamId(Long examId) {
        delete(new LambdaQueryWrapperX<EduExamSeatDO>().eq(EduExamSeatDO::getExamId, examId));
    }
}
