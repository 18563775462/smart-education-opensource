package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychScaleQuestionDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduPsychScaleQuestionMapper extends BaseMapperX<EduPsychScaleQuestionDO> {
    default List<EduPsychScaleQuestionDO> selectByScaleId(Long scaleId) {
        return selectList(new LambdaQueryWrapperX<EduPsychScaleQuestionDO>()
                .eq(EduPsychScaleQuestionDO::getScaleId, scaleId)
                .orderByAsc(EduPsychScaleQuestionDO::getSort)
                .orderByAsc(EduPsychScaleQuestionDO::getQuestionNo));
    }

    default void deleteByScaleId(Long scaleId) {
        delete(new LambdaQueryWrapperX<EduPsychScaleQuestionDO>()
                .eq(EduPsychScaleQuestionDO::getScaleId, scaleId));
    }
}
