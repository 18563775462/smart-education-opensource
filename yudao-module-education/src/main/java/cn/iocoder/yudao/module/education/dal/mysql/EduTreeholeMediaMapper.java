package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTreeholeMediaDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduTreeholeMediaMapper extends BaseMapperX<EduTreeholeMediaDO> {
    default List<EduTreeholeMediaDO> selectByPostId(Long postId) {
        return selectList(new LambdaQueryWrapperX<EduTreeholeMediaDO>()
                .eq(EduTreeholeMediaDO::getPostId, postId)
                .orderByAsc(EduTreeholeMediaDO::getSort));
    }
}
