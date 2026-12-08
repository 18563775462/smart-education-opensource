package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScalePageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychScaleDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduPsychScaleMapper extends BaseMapperX<EduPsychScaleDO> {
    default PageResult<EduPsychScaleDO> selectPage(EduPsychScalePageReqVO reqVO, Long schoolId) {
        var query = new LambdaQueryWrapperX<EduPsychScaleDO>()
                .eq(EduPsychScaleDO::getSchoolId, schoolId)
                .eqIfPresent(EduPsychScaleDO::getScaleType, reqVO.getScaleType())
                .eqIfPresent(EduPsychScaleDO::getApplicableStage, reqVO.getApplicableStage())
                .eqIfPresent(EduPsychScaleDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduPsychScaleDO::getId);
        if (StrUtil.isNotBlank(reqVO.getKeyword())) {
            query.and(item -> item.like(EduPsychScaleDO::getName, reqVO.getKeyword().trim())
                    .or().like(EduPsychScaleDO::getCode, reqVO.getKeyword().trim()));
        }
        return selectPage(reqVO, query);
    }

    default EduPsychScaleDO selectByCode(Long schoolId, String code) {
        return selectOne(new LambdaQueryWrapperX<EduPsychScaleDO>()
                .eq(EduPsychScaleDO::getSchoolId, schoolId)
                .eq(EduPsychScaleDO::getCode, code));
    }

    default List<EduPsychScaleDO> selectEnabled(Long schoolId) {
        return selectList(new LambdaQueryWrapperX<EduPsychScaleDO>()
                .eq(EduPsychScaleDO::getSchoolId, schoolId)
                .eq(EduPsychScaleDO::getStatus, 0)
                .orderByAsc(EduPsychScaleDO::getName));
    }
}
