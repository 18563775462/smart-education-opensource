package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionBankPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionBankDO;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.apache.ibatis.annotations.Mapper;

import java.util.HashSet;
import java.util.List;

@Mapper
public interface EduQuestionBankMapper extends BaseMapperX<EduQuestionBankDO> {

    default PageResult<EduQuestionBankDO> selectPage(EduQuestionBankPageReqVO reqVO,
            EduDataScope scope, Long currentUserId) {
        var query = new LambdaQueryWrapperX<EduQuestionBankDO>();
        query.eqIfPresent(EduQuestionBankDO::getSubjectId, reqVO.getSubjectId())
                .eqIfPresent(EduQuestionBankDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduQuestionBankDO::getBankType, reqVO.getBankType())
                .eqIfPresent(EduQuestionBankDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduQuestionBankDO::getId);
        if (!scope.isAllSchool()) {
            query.and(access -> access.nested(content -> appendContentScope(content, scope))
                    .ne(EduQuestionBankDO::getBankType, 2)
                    .or(personal -> personal.eq(EduQuestionBankDO::getBankType, 2)
                            .eq(EduQuestionBankDO::getOwnerUserId, currentUserId)));
        }
        if (StrUtil.isNotBlank(reqVO.getKeyword())) query.like(EduQuestionBankDO::getName, reqVO.getKeyword());
        return selectPage(reqVO, query);
    }

    private void appendContentScope(LambdaQueryWrapper<EduQuestionBankDO> access, EduDataScope scope) {
        var grades = new HashSet<>(scope.getGradeIds()); grades.addAll(scope.getReferenceGradeIds());
        boolean has = false;
        if (!scope.getManagedSubjectIds().isEmpty()) {
            access.in(EduQuestionBankDO::getSubjectId, scope.getManagedSubjectIds()); has = true;
        }
        if (scope.isBroadTeachingContent() && !grades.isEmpty()) {
            if (has) access.or(); access.in(EduQuestionBankDO::getGradeId, grades); has = true;
        }
        for (EduDataScope.SubjectGradePair pair : scope.getTeachingSubjectGradePairs()) {
            if (has) access.or();
            access.nested(item -> item.eq(EduQuestionBankDO::getSubjectId, pair.subjectId())
                    .eq(EduQuestionBankDO::getGradeId, pair.gradeId()));
            has = true;
        }
        if (!has) access.eq(EduQuestionBankDO::getId, -1L);
    }

    default List<EduQuestionBankDO> selectOtherPersonalBanks(Long currentUserId) {
        return selectList(new LambdaQueryWrapperX<EduQuestionBankDO>()
                .eq(EduQuestionBankDO::getBankType, 2)
                .ne(EduQuestionBankDO::getOwnerUserId, currentUserId));
    }
}
