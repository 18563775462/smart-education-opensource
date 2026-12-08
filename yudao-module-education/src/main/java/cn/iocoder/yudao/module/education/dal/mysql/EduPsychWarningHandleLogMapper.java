package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychWarningHandleLogDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduPsychWarningHandleLogMapper extends BaseMapperX<EduPsychWarningHandleLogDO> {
    default List<EduPsychWarningHandleLogDO> selectByWarningId(Long warningId) {
        return selectList(new LambdaQueryWrapperX<EduPsychWarningHandleLogDO>()
                .eq(EduPsychWarningHandleLogDO::getWarningId, warningId)
                .orderByDesc(EduPsychWarningHandleLogDO::getHandleTime));
    }
}
