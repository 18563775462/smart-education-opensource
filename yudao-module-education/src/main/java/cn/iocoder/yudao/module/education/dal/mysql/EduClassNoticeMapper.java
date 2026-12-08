package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduClassNoticeDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduClassNoticeMapper extends BaseMapperX<EduClassNoticeDO> {
    default List<EduClassNoticeDO> selectByOwner(Long userId) {
        return selectList(new LambdaQueryWrapperX<EduClassNoticeDO>()
                .eq(EduClassNoticeDO::getOwnerUserId, userId).orderByDesc(EduClassNoticeDO::getId));
    }
}
