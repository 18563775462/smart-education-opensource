package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychScaleOptionDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

@Mapper
public interface EduPsychScaleOptionMapper extends BaseMapperX<EduPsychScaleOptionDO> {
    default List<EduPsychScaleOptionDO> selectByQuestionIds(Collection<Long> questionIds) {
        if (questionIds == null || questionIds.isEmpty()) return Collections.emptyList();
        return selectList(new LambdaQueryWrapperX<EduPsychScaleOptionDO>()
                .in(EduPsychScaleOptionDO::getQuestionId, questionIds)
                .orderByAsc(EduPsychScaleOptionDO::getSort));
    }

    default void deleteByQuestionIds(Collection<Long> questionIds) {
        if (questionIds == null || questionIds.isEmpty()) return;
        delete(new LambdaQueryWrapperX<EduPsychScaleOptionDO>()
                .in(EduPsychScaleOptionDO::getQuestionId, questionIds));
    }
}
