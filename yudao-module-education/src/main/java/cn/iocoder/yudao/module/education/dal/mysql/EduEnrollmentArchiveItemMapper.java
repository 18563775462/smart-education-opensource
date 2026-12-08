package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduEnrollmentArchiveItemDO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduEnrollmentArchiveItemMapper extends BaseMapperX<EduEnrollmentArchiveItemDO> {

    default List<EduEnrollmentArchiveItemDO> selectListByArchiveId(Long archiveId) {
        return selectList(new LambdaQueryWrapperX<EduEnrollmentArchiveItemDO>()
                .eq(EduEnrollmentArchiveItemDO::getArchiveId, archiveId)
                .orderByDesc(EduEnrollmentArchiveItemDO::getExamId));
    }

    default void deleteByArchiveId(Long archiveId) {
        delete(new LambdaQueryWrapperX<EduEnrollmentArchiveItemDO>()
                .eq(EduEnrollmentArchiveItemDO::getArchiveId, archiveId));
    }

    @Delete("DELETE FROM edu_enrollment_archive_item WHERE archive_id = #{archiveId}")
    void physicalDeleteByArchiveId(Long archiveId);
}
