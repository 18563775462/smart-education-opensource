package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.homework.EduHomeworkPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduHomeworkDO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Mapper
public interface EduHomeworkMapper extends BaseMapperX<EduHomeworkDO> {
    default List<EduHomeworkDO> selectListByOwner(Long userId) {
        return selectList(new LambdaQueryWrapperX<EduHomeworkDO>()
                .eq(EduHomeworkDO::getOwnerUserId, userId).orderByDesc(EduHomeworkDO::getId));
    }

    default List<EduHomeworkDO> selectPublishedByIds(List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return selectList(new LambdaQueryWrapperX<EduHomeworkDO>()
                .in(EduHomeworkDO::getId, ids).eq(EduHomeworkDO::getStatus, 1)
                .orderByDesc(EduHomeworkDO::getPublishTime));
    }

    default PageResult<EduHomeworkDO> selectPage(EduHomeworkPageReqVO reqVO, Long schoolId,
            Long ownerUserId, Collection<Long> homeworkIds) {
        var query = new LambdaQueryWrapperX<EduHomeworkDO>()
                .eq(EduHomeworkDO::getSchoolId, schoolId)
                .eqIfPresent(EduHomeworkDO::getOwnerUserId, ownerUserId)
                .eqIfPresent(EduHomeworkDO::getStatus, reqVO.getStatus())
                .eqIfPresent(EduHomeworkDO::getSubjectId, reqVO.getSubjectId())
                .inIfPresent(EduHomeworkDO::getId, homeworkIds)
                .betweenIfPresent(EduHomeworkDO::getDeadline, reqVO.getDeadline())
                .orderByDesc(EduHomeworkDO::getId);
        if (StrUtil.isNotBlank(reqVO.getKeyword())) query.like(EduHomeworkDO::getTitle, reqVO.getKeyword());
        return selectPage(reqVO, query);
    }

    default List<EduHomeworkDO> selectDueScheduled(LocalDateTime now, int limit) {
        return selectList(new LambdaQueryWrapperX<EduHomeworkDO>()
                .eq(EduHomeworkDO::getStatus, 0)
                .isNotNull(EduHomeworkDO::getScheduledPublishTime)
                .le(EduHomeworkDO::getScheduledPublishTime, now)
                .orderByAsc(EduHomeworkDO::getScheduledPublishTime)
                .last("LIMIT " + Math.max(1, limit)));
    }

    /** 只有仍处于草稿状态才切换到已发布，避免多节点重复发布和重复通知。 */
    default int updateToPublished(Long id, LocalDateTime publishTime) {
        return update(new EduHomeworkDO().setStatus(1).setPublishTime(publishTime),
                new LambdaUpdateWrapper<EduHomeworkDO>()
                        .eq(EduHomeworkDO::getId, id)
                        .eq(EduHomeworkDO::getStatus, 0));
    }
}
