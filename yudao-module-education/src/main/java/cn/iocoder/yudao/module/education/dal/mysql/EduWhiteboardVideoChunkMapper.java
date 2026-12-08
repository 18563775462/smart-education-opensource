package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardVideoChunkDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduWhiteboardVideoChunkMapper extends BaseMapperX<EduWhiteboardVideoChunkDO> {

    default EduWhiteboardVideoChunkDO selectByIndex(Long recordingId, int index) {
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardVideoChunkDO>()
                .eq(EduWhiteboardVideoChunkDO::getRecordingId, recordingId)
                .eq(EduWhiteboardVideoChunkDO::getChunkIndex, index));
    }

    default EduWhiteboardVideoChunkDO selectByOffset(Long recordingId, long byteOffset) {
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardVideoChunkDO>()
                .eq(EduWhiteboardVideoChunkDO::getRecordingId, recordingId)
                .le(EduWhiteboardVideoChunkDO::getByteOffset, byteOffset)
                .orderByDesc(EduWhiteboardVideoChunkDO::getByteOffset).last("LIMIT 1"));
    }
}
