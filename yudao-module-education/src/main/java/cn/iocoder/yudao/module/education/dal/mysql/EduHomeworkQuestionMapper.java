package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduHomeworkQuestionDO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface EduHomeworkQuestionMapper extends BaseMapperX<EduHomeworkQuestionDO> {
    default List<EduHomeworkQuestionDO> selectListByHomeworkId(Long homeworkId) {
        return selectList(new LambdaQueryWrapperX<EduHomeworkQuestionDO>()
                .eq(EduHomeworkQuestionDO::getHomeworkId, homeworkId)
                .orderByAsc(EduHomeworkQuestionDO::getSort)
                .orderByAsc(EduHomeworkQuestionDO::getId));
    }

    /**
     * 草稿题目整体重建：物理删除避免逻辑删除位反复占用唯一键。
     * 作业发布后不允许再编辑题目，因此不会影响已产生的作答记录。
     */
    @Delete("DELETE FROM edu_homework_question WHERE tenant_id = #{tenantId} AND homework_id = #{homeworkId}")
    int physicalDeleteByHomeworkId(@Param("tenantId") Long tenantId, @Param("homeworkId") Long homeworkId);
}
