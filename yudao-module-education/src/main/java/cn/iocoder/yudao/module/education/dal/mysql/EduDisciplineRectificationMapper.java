package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduDisciplineRectificationPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduDisciplineRectificationDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Set;

@Mapper
public interface EduDisciplineRectificationMapper extends BaseMapperX<EduDisciplineRectificationDO> {

    default PageResult<EduDisciplineRectificationDO> selectPage(EduDisciplineRectificationPageReqVO reqVO,
                                                                 Long schoolId, Set<Long> recordIds,
                                                                 boolean portalView) {
        var query = new LambdaQueryWrapperX<EduDisciplineRectificationDO>()
                .eq(EduDisciplineRectificationDO::getSchoolId, schoolId)
                .eqIfPresent(EduDisciplineRectificationDO::getRecordId, reqVO.getRecordId())
                .eqIfPresent(EduDisciplineRectificationDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduDisciplineRectificationDO::getId);
        if (recordIds == null || recordIds.isEmpty()) query.eq(EduDisciplineRectificationDO::getRecordId, -1L);
        else query.in(EduDisciplineRectificationDO::getRecordId, recordIds);
        if (portalView) query.eq(EduDisciplineRectificationDO::getStatus, 2);
        if (StrUtil.isNotBlank(reqVO.getKeyword())) {
            String keyword = reqVO.getKeyword().trim();
            query.and(item -> item.like(EduDisciplineRectificationDO::getRectificationContent, keyword)
                    .or().like(EduDisciplineRectificationDO::getRectificationResult, keyword));
        }
        return selectPage(reqVO, query);
    }

    default long selectCountByRecordId(Long recordId) {
        return selectCount(EduDisciplineRectificationDO::getRecordId, recordId);
    }
}
