package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduHomeworkAttachmentDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduHomeworkAttachmentMapper extends BaseMapperX<EduHomeworkAttachmentDO> {
    default List<EduHomeworkAttachmentDO> selectByHomeworkId(Long homeworkId) {
        return selectList(EduHomeworkAttachmentDO::getHomeworkId, homeworkId);
    }
    default void deleteByHomeworkId(Long homeworkId) {
        delete(EduHomeworkAttachmentDO::getHomeworkId, homeworkId);
    }
    default EduHomeworkAttachmentDO selectByFileId(Long fileId) {
        return selectOne(EduHomeworkAttachmentDO::getFileId, fileId);
    }
}
