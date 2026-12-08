package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduClassNoticeAttachmentDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduClassNoticeAttachmentMapper extends BaseMapperX<EduClassNoticeAttachmentDO> {
    default List<EduClassNoticeAttachmentDO> selectByNoticeId(Long noticeId) {
        return selectList(EduClassNoticeAttachmentDO::getNoticeId, noticeId);
    }
    default void deleteByNoticeId(Long noticeId) {
        delete(EduClassNoticeAttachmentDO::getNoticeId, noticeId);
    }
    default EduClassNoticeAttachmentDO selectByFileId(Long fileId) {
        return selectOne(EduClassNoticeAttachmentDO::getFileId, fileId);
    }
}
