package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionAttemptDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionEvidenceRespVO;

import java.util.List;

@Mapper
public interface EduWrongQuestionAttemptMapper extends BaseMapperX<EduWrongQuestionAttemptDO> {
    // 调用方只能传入已通过分页权限过滤的错题 ID；再以租户、学校、学生关联防止污染。
    // 在数据库聚合，避免一次分页把全部历史作答正文载入内存。
    @Select("""
            <script>
            SELECT w.id AS wrongQuestionId, COUNT(a.id) AS attemptCount,
                   COALESCE(SUM(CASE WHEN a.correct_flag = 1 THEN 1 ELSE 0 END), 0) AS correctCount,
                   MAX(a.attempt_time) AS latestAttemptTime
            FROM edu_wrong_question w
            LEFT JOIN edu_wrong_question_attempt a ON a.wrong_question_id = w.id
                AND a.tenant_id = w.tenant_id AND a.school_id = w.school_id
                AND a.student_id = w.student_id AND a.source_type = 2
                AND a.attempt_time &gt; w.latest_wrong_time
            WHERE w.deleted = 0 AND w.school_id = #{schoolId}
            <choose>
              <when test="ids != null and !ids.isEmpty()">
                AND w.id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
              </when>
              <otherwise>AND 1 = 0</otherwise>
            </choose>
            GROUP BY w.id
            </script>
            """)
    List<EduWrongQuestionEvidenceRespVO> selectReviewEvidence(@Param("schoolId") Long schoolId,
                                                             @Param("ids") List<Long> ids);

    default List<EduWrongQuestionAttemptDO> selectByWrongQuestionId(Long wrongQuestionId) {
        return selectList(new LambdaQueryWrapperX<EduWrongQuestionAttemptDO>()
                .eq(EduWrongQuestionAttemptDO::getWrongQuestionId, wrongQuestionId)
                .orderByDesc(EduWrongQuestionAttemptDO::getAttemptTime));
    }
}
