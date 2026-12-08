package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychConsultationLogDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduPsychConsultationLogMapper extends BaseMapperX<EduPsychConsultationLogDO> {
    default List<EduPsychConsultationLogDO> selectByConsultationId(Long consultationId) {
        return selectList(new LambdaQueryWrapperX<EduPsychConsultationLogDO>()
                .eq(EduPsychConsultationLogDO::getConsultationId, consultationId)
                .orderByDesc(EduPsychConsultationLogDO::getOperationTime));
    }
}
