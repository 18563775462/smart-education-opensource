package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychGuidancePageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychGuidanceDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduPsychGuidanceMapper extends BaseMapperX<EduPsychGuidanceDO> {

    default PageResult<EduPsychGuidanceDO> selectPage(EduPsychGuidancePageReqVO reqVO, Long schoolId) {
        var query = new LambdaQueryWrapperX<EduPsychGuidanceDO>()
                .eq(EduPsychGuidanceDO::getSchoolId, schoolId)
                .eqIfPresent(EduPsychGuidanceDO::getTopicCategory, reqVO.getTopicCategory())
                .eqIfPresent(EduPsychGuidanceDO::getTargetStage, reqVO.getTargetStage())
                .eqIfPresent(EduPsychGuidanceDO::getAuditStatus, reqVO.getAuditStatus())
                .eqIfPresent(EduPsychGuidanceDO::getPublishStatus, reqVO.getPublishStatus())
                .orderByDesc(EduPsychGuidanceDO::getId);
        if (StrUtil.isNotBlank(reqVO.getKeyword())) {
            String keyword = reqVO.getKeyword().trim();
            query.and(item -> item.like(EduPsychGuidanceDO::getTitle, keyword)
                    .or().like(EduPsychGuidanceDO::getKeywords, keyword)
                    .or().like(EduPsychGuidanceDO::getSummary, keyword));
        }
        return selectPage(reqVO, query);
    }

    default List<EduPsychGuidanceDO> selectPublished(Long schoolId, Integer targetStage,
                                                      String topicCategory, String keyword, Integer limit) {
        var query = new LambdaQueryWrapperX<EduPsychGuidanceDO>()
                .eq(EduPsychGuidanceDO::getSchoolId, schoolId)
                .eq(EduPsychGuidanceDO::getAuditStatus, 2)
                .eq(EduPsychGuidanceDO::getPublishStatus, 1)
                .eqIfPresent(EduPsychGuidanceDO::getTargetStage, targetStage)
                .eqIfPresent(EduPsychGuidanceDO::getTopicCategory, topicCategory)
                .orderByDesc(EduPsychGuidanceDO::getPublishedTime)
                .last("LIMIT " + Math.min(Math.max(limit == null ? 20 : limit, 1), 100));
        if (StrUtil.isNotBlank(keyword)) {
            String value = keyword.trim();
            query.and(item -> item.like(EduPsychGuidanceDO::getTitle, value)
                    .or().like(EduPsychGuidanceDO::getKeywords, value)
                    .or().like(EduPsychGuidanceDO::getContent, value));
        }
        return selectList(query);
    }
}
