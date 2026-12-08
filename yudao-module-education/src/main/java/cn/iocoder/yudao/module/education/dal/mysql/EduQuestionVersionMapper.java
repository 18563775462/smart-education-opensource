package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionVersionDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface EduQuestionVersionMapper extends BaseMapperX<EduQuestionVersionDO> {
    default List<EduQuestionVersionDO> selectListByQuestionId(Long questionId) {
        return selectList(new LambdaQueryWrapperX<EduQuestionVersionDO>()
                .eq(EduQuestionVersionDO::getQuestionId, questionId)
                .orderByDesc(EduQuestionVersionDO::getVersionNo));
    }

    @Select("SELECT COALESCE(MAX(version_no), 0) FROM edu_question_version WHERE question_id = #{questionId} AND deleted = 0")
    Integer selectMaxVersionNo(Long questionId);
}
