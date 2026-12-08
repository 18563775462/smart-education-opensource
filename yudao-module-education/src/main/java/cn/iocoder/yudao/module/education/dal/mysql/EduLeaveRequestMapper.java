package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduLeaveRequestDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;

@Mapper
public interface EduLeaveRequestMapper extends BaseMapperX<EduLeaveRequestDO> {
    default PageResult<EduLeaveRequestDO> selectPageByStudentIds(PageParam page, Collection<Long> studentIds,
                                                                   Integer status) {
        return selectPage(page, new LambdaQueryWrapperX<EduLeaveRequestDO>()
                .in(EduLeaveRequestDO::getStudentId, studentIds)
                .eqIfPresent(EduLeaveRequestDO::getStatus, status)
                .orderByDesc(EduLeaveRequestDO::getId));
    }

    default PageResult<EduLeaveRequestDO> selectPageByClassIds(PageParam page, Collection<Long> classIds,
                                                                 Integer status) {
        return selectPage(page, new LambdaQueryWrapperX<EduLeaveRequestDO>()
                .in(EduLeaveRequestDO::getClassId, classIds)
                .eqIfPresent(EduLeaveRequestDO::getStatus, status)
                .orderByDesc(EduLeaveRequestDO::getId));
    }
}
