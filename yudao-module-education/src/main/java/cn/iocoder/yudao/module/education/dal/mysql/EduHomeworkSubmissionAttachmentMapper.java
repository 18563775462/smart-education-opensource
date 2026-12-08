package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduHomeworkSubmissionAttachmentDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduHomeworkSubmissionAttachmentMapper extends BaseMapperX<EduHomeworkSubmissionAttachmentDO> {
    default List<EduHomeworkSubmissionAttachmentDO> selectBySubmissionId(Long submissionId) {
        return selectList(EduHomeworkSubmissionAttachmentDO::getSubmissionId, submissionId);
    }
    default void deleteBySubmissionId(Long submissionId) {
        delete(EduHomeworkSubmissionAttachmentDO::getSubmissionId, submissionId);
    }
    default EduHomeworkSubmissionAttachmentDO selectByFileId(Long fileId) {
        return selectOne(EduHomeworkSubmissionAttachmentDO::getFileId, fileId);
    }
}
