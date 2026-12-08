package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSeatPlanItemDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduSeatPlanItemMapper extends BaseMapperX<EduSeatPlanItemDO> {

    default List<EduSeatPlanItemDO> selectListByPlanId(Long seatPlanId) {
        return selectList(new LambdaQueryWrapperX<EduSeatPlanItemDO>()
                .eq(EduSeatPlanItemDO::getSeatPlanId, seatPlanId)
                .orderByAsc(EduSeatPlanItemDO::getRowNo)
                .orderByAsc(EduSeatPlanItemDO::getColNo));
    }

    default void deleteByPlanId(Long seatPlanId) {
        delete(new LambdaQueryWrapperX<EduSeatPlanItemDO>()
                .eq(EduSeatPlanItemDO::getSeatPlanId, seatPlanId));
    }
}
