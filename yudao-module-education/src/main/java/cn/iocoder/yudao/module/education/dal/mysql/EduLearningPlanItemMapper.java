package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduLearningPlanItemDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduLearningPlanItemMapper extends BaseMapperX<EduLearningPlanItemDO> {
    default List<EduLearningPlanItemDO> selectByPlanId(Long planId) {
        return selectList(new LambdaQueryWrapperX<EduLearningPlanItemDO>()
                .eq(EduLearningPlanItemDO::getPlanId, planId).orderByAsc(EduLearningPlanItemDO::getSort));
    }
    default void deleteByPlanId(Long planId) {
        delete(new LambdaQueryWrapperX<EduLearningPlanItemDO>().eq(EduLearningPlanItemDO::getPlanId, planId));
    }
}
