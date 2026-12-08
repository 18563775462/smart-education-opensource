package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduClassNoticeTargetDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduClassNoticeTargetMapper extends BaseMapperX<EduClassNoticeTargetDO> {
    default List<EduClassNoticeTargetDO> selectByNoticeId(Long noticeId) {
        return selectList(EduClassNoticeTargetDO::getNoticeId, noticeId);
    }
    default void deleteByNoticeId(Long noticeId) {
        delete(EduClassNoticeTargetDO::getNoticeId, noticeId);
    }
}
