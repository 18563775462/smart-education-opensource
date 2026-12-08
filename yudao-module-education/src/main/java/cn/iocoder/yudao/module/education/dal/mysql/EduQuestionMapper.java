package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;

@Mapper
public interface EduQuestionMapper extends BaseMapperX<EduQuestionDO> {

    default PageResult<EduQuestionDO> selectPage(EduQuestionPageReqVO reqVO,
            Collection<Long> questionIds, boolean onlyPublished) {
        var query = new LambdaQueryWrapperX<EduQuestionDO>()
                .eqIfPresent(EduQuestionDO::getBankId, reqVO.getBankId())
                .eqIfPresent(EduQuestionDO::getSubjectId, reqVO.getSubjectId())
                .eqIfPresent(EduQuestionDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduQuestionDO::getQuestionType, reqVO.getQuestionType())
                .eqIfPresent(EduQuestionDO::getDifficultyLevel, reqVO.getDifficultyLevel())
                .eqIfPresent(EduQuestionDO::getAuditStatus, reqVO.getAuditStatus())
                .eqIfPresent(EduQuestionDO::getStatus, reqVO.getStatus())
                .eqIfPresent(EduQuestionDO::getCreator, reqVO.getCreator())
                .betweenIfPresent(EduQuestionDO::getCreateTime, reqVO.getCreateTime())
                .inIfPresent(EduQuestionDO::getId, questionIds)
                .orderByDesc(EduQuestionDO::getId);
        if (onlyPublished) query.eq(EduQuestionDO::getAuditStatus, 2).eq(EduQuestionDO::getStatus, 0);
        if (StrUtil.isNotBlank(reqVO.getKeyword())) query.like(EduQuestionDO::getStem, reqVO.getKeyword());
        return selectPage(reqVO, query);
    }

    default Long selectCountByBankId(Long bankId) {
        return selectCount(EduQuestionDO::getBankId, bankId);
    }

    default EduQuestionDO selectByBankIdAndContentHash(Long bankId, String contentHash) {
        return selectOne(new LambdaQueryWrapperX<EduQuestionDO>()
                .eq(EduQuestionDO::getBankId, bankId)
                .eq(EduQuestionDO::getContentHash, contentHash)
                .last("LIMIT 1"));
    }

    @Select("SELECT COUNT(*) FROM edu_exam_question_record WHERE question_id = #{questionId} AND deleted = 0")
    Long selectExamReferenceCount(Long questionId);

    @Select("SELECT COUNT(*) FROM edu_wrong_question WHERE question_id = #{questionId} AND deleted = 0")
    Long selectWrongQuestionReferenceCount(Long questionId);
}
