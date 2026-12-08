package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionKnowledgeRelDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduKnowledgePointStats;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.SelectProvider;

import java.math.BigDecimal;

import java.util.Collection;
import java.util.List;

@Mapper
public interface EduQuestionKnowledgeRelMapper extends BaseMapperX<EduQuestionKnowledgeRelDO> {
    default List<EduQuestionKnowledgeRelDO> selectListByQuestionId(Long questionId) {
        return selectList(EduQuestionKnowledgeRelDO::getQuestionId, questionId);
    }

    default List<EduQuestionKnowledgeRelDO> selectListByQuestionIds(Collection<Long> questionIds) {
        return selectList(EduQuestionKnowledgeRelDO::getQuestionId, questionIds);
    }

    default List<EduQuestionKnowledgeRelDO> selectListByKnowledgePointId(Long knowledgePointId) {
        return selectList(EduQuestionKnowledgeRelDO::getKnowledgePointId, knowledgePointId);
    }

    default List<EduQuestionKnowledgeRelDO> selectListByKnowledgePointIds(Collection<Long> knowledgePointIds) {
        if (knowledgePointIds == null || knowledgePointIds.isEmpty()) return List.of();
        return selectList(EduQuestionKnowledgeRelDO::getKnowledgePointId, knowledgePointIds);
    }

    default void deleteByQuestionId(Long questionId) {
        delete(new LambdaQueryWrapperX<EduQuestionKnowledgeRelDO>()
                .eq(EduQuestionKnowledgeRelDO::getQuestionId, questionId));
    }

    /** Current catalog relation counts, for the already-authorized point IDs only. */
    @Select("<script>SELECT knowledge_point_id AS knowledgePointId, COUNT(*) AS questionCount "
            + "FROM edu_question_knowledge_rel WHERE "
            + "<choose><when test='knowledgePointIds != null and !knowledgePointIds.isEmpty()'>knowledge_point_id IN "
            + "<foreach collection='knowledgePointIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
            + "</when><otherwise>1=0</otherwise></choose> GROUP BY knowledge_point_id</script>")
    List<EduKnowledgePointStats> selectQuestionCountsByKnowledgePointIds(@Param("knowledgePointIds") List<Long> ids);

    @SelectProvider(type = EduKnowledgeStatsSqlProvider.class, method = "snapshotStats")
    List<EduKnowledgePointStats> selectSnapshotStatsByKnowledgePointIds(@Param("knowledgePointIds") List<Long> ids);

    /** JSON函数永远接收合法对象；不能依赖优化器先执行WHERE中的JSON_VALID。 */
    String SAFE_SNAPSHOT_JSON = "(CASE WHEN JSON_VALID(pq.question_snapshot_json) = 1 "
            + "THEN pq.question_snapshot_json ELSE '{}' END)";

    /**
     * 历史归因只用试卷快照，不JOIN当前题目—知识点关系。
     * r仍为真实表，让现有租户与SCORE行权限拦截器照常执行；关联表显式匹配租户/学校。
     * 一条已人工复核的有效逐题记录为一个样本，不把复练或错题本累计次数混入。
     */
    String VERIFIED_SNAPSHOT_RECORDS = " FROM edu_exam_question_record r "
            + "JOIN edu_exam_paper_question pq ON pq.id = r.paper_question_id AND pq.question_id = r.question_id "
            + "AND pq.tenant_id = r.tenant_id AND pq.school_id = r.school_id AND pq.deleted = 0 "
            + "JOIN edu_exam_paper p ON p.id = pq.paper_id AND p.exam_id = r.exam_id "
            + "AND p.tenant_id = r.tenant_id AND p.school_id = r.school_id AND p.deleted = 0 "
            + "AND p.subject_id = r.subject_id AND p.exam_subject_id = r.exam_subject_id "
            + "JOIN edu_exam e ON e.id = r.exam_id AND e.tenant_id = r.tenant_id "
            + "AND e.school_id = r.school_id AND e.subject_id = r.subject_id AND e.deleted = 0 "
            + "WHERE r.deleted = 0 AND r.review_status = 1 AND r.full_score > 0 "
            + "AND r.full_score = pq.score AND r.student_score >= 0 AND r.student_score <= r.full_score "
            + "AND pq.snapshot_version = 1 AND pq.snapshot_captured_at IS NOT NULL "
            + "AND CAST(pq.snapshot_hash AS BINARY) = CAST(SHA2(pq.question_snapshot_json, 256) AS BINARY) "
            + "AND JSON_UNQUOTE(JSON_EXTRACT(" + SAFE_SNAPSHOT_JSON + ", '$.version')) = '1' "
            + "AND JSON_UNQUOTE(JSON_EXTRACT(" + SAFE_SNAPSHOT_JSON + ", '$.paperId')) = CAST(pq.paper_id AS CHAR) "
            + "AND JSON_UNQUOTE(JSON_EXTRACT(" + SAFE_SNAPSHOT_JSON + ", '$.schoolId')) = CAST(r.school_id AS CHAR) "
            + "AND JSON_UNQUOTE(JSON_EXTRACT(" + SAFE_SNAPSHOT_JSON + ", '$.questionId')) = CAST(r.question_id AS CHAR) "
            + "AND JSON_UNQUOTE(JSON_EXTRACT(" + SAFE_SNAPSHOT_JSON + ", '$.subjectId')) = CAST(p.subject_id AS CHAR) "
            + "AND JSON_UNQUOTE(JSON_EXTRACT(" + SAFE_SNAPSHOT_JSON + ", '$.gradeId')) = CAST(p.grade_id AS CHAR) "
            + "AND JSON_UNQUOTE(JSON_EXTRACT(" + SAFE_SNAPSHOT_JSON + ", '$.questionType')) IN ('1','2','3','4','5','6','7') "
            + "AND JSON_TYPE(JSON_EXTRACT(" + SAFE_SNAPSHOT_JSON + ", '$.stem')) = 'STRING' "
            + "AND REGEXP_LIKE(JSON_UNQUOTE(JSON_EXTRACT(" + SAFE_SNAPSHOT_JSON + ", '$.stem')), '[^[:space:]]') "
            + "AND JSON_TYPE(JSON_EXTRACT(" + SAFE_SNAPSHOT_JSON + ", '$.knowledgePoints')) = 'ARRAY' "
            + "AND (JSON_CONTAINS(" + SAFE_SNAPSHOT_JSON + ", JSON_OBJECT('id', #{knowledgePointId}), '$.knowledgePoints') "
            + "OR JSON_CONTAINS(" + SAFE_SNAPSHOT_JSON + ", JSON_OBJECT('id', CAST(#{knowledgePointId} AS CHAR)), '$.knowledgePoints'))";

    @Select("SELECT COUNT(*)" + VERIFIED_SNAPSHOT_RECORDS)
    Long selectAnswerCountByKnowledgePointId(@Param("knowledgePointId") Long knowledgePointId);

    /** 已复核逐题得分未满分的记录数；不是edu_wrong_question.wrong_count的累计数。 */
    @Select("SELECT COALESCE(SUM(CASE WHEN r.student_score < r.full_score THEN 1 ELSE 0 END), 0)"
            + VERIFIED_SNAPSHOT_RECORDS)
    Long selectWrongCountByKnowledgePointId(@Param("knowledgePointId") Long knowledgePointId);

    /** 无核验样本返回NULL，不能把缺证据解释为0%正确率。 */
    @Select("SELECT ROUND(AVG(CASE WHEN r.student_score = r.full_score THEN 100 ELSE 0 END), 2)"
            + VERIFIED_SNAPSHOT_RECORDS)
    BigDecimal selectAccuracyRateByKnowledgePointId(@Param("knowledgePointId") Long knowledgePointId);
}
