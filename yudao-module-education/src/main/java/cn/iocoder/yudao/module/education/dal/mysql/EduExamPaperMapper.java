package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamPaperDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduExamPaperMapper extends BaseMapperX<EduExamPaperDO> {
    default EduExamPaperDO selectByExamId(Long examId) {
        return selectOne(new LambdaQueryWrapperX<EduExamPaperDO>()
                .eq(EduExamPaperDO::getExamId, examId).last("LIMIT 1"));
    }
}
