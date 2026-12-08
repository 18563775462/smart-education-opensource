package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardChatSettingDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduWhiteboardChatSettingMapper extends BaseMapperX<EduWhiteboardChatSettingDO> {

    default EduWhiteboardChatSettingDO selectBySessionId(Long sessionId) {
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardChatSettingDO>()
                .eq(EduWhiteboardChatSettingDO::getSessionId, sessionId)
                .last("LIMIT 1"));
    }
}
