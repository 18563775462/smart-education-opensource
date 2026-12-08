package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardPageDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface EduWhiteboardPageMapper extends BaseMapperX<EduWhiteboardPageDO> {

    default List<EduWhiteboardPageDO> selectListByWhiteboardId(Long whiteboardId) {
        return selectList(new LambdaQueryWrapperX<EduWhiteboardPageDO>()
                .eq(EduWhiteboardPageDO::getWhiteboardId, whiteboardId)
                .orderByAsc(EduWhiteboardPageDO::getPageNo));
    }

    /**
     * 内容保存采用整组替换。这里必须物理删除，否则唯一键
     * (whiteboard_id, page_no, deleted) 会在第二次保存时与旧逻辑删除行冲突。
     * 调用前由 Service 完成白板访问/编辑权限校验，并再次限定 tenant_id。
     */
    @Delete("DELETE FROM edu_whiteboard_page WHERE whiteboard_id = #{whiteboardId} AND tenant_id = #{tenantId}")
    void deleteByWhiteboardId(@Param("whiteboardId") Long whiteboardId,
                              @Param("tenantId") Long tenantId);
}
