package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionAttachmentDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

@Mapper
public interface EduQuestionAttachmentMapper extends BaseMapperX<EduQuestionAttachmentDO> {
    default List<EduQuestionAttachmentDO> selectListByQuestionIds(Collection<Long> questionIds) {
        return selectList(EduQuestionAttachmentDO::getQuestionId, questionIds);
    }

    default void deleteByQuestionId(Long questionId) {
        delete(EduQuestionAttachmentDO::getQuestionId, questionId);
    }
}
