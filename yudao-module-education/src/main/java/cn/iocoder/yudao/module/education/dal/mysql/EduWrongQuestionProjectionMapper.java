package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionGroupSummaryReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionViewPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionGroupRow;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionProjectionRow;
import com.baomidou.mybatisplus.core.metadata.IPage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** Database-paged evidence projection; normal SCORE, tenant and pagination interceptors are mandatory. */
@Mapper
public interface EduWrongQuestionProjectionMapper {

    /** Both the counter and latest source are computed over precisely the same authorized evidence. */
    @Select("""
            <script>
            SELECT p.tenant_id, p.school_id, p.student_id, p.subject_id, p.question_id,
                   p.grade_id, p.class_id, p.source_record_id, p.source_record_revision,
                   p.source_exam_id, p.source_exam_subject_id, p.source_paper_question_id,
                   p.source_score, p.source_full_score, p.latest_reviewed_time, p.wrong_count
            FROM (
                SELECT r.tenant_id, r.school_id, r.student_id, r.subject_id, r.question_id,
                       r.grade_id, r.class_id, r.id AS source_record_id,
                       r.record_revision AS source_record_revision, r.exam_id AS source_exam_id,
                       r.exam_subject_id AS source_exam_subject_id,
                       r.paper_question_id AS source_paper_question_id,
                       r.student_score AS source_score, r.full_score AS source_full_score,
                       r.graded_time AS latest_reviewed_time,
                       COUNT(*) OVER (
                           PARTITION BY r.tenant_id, r.school_id, r.student_id, r.subject_id, r.question_id
                       ) AS wrong_count,
                       ROW_NUMBER() OVER (
                           PARTITION BY r.tenant_id, r.school_id, r.student_id, r.subject_id, r.question_id
                           ORDER BY r.graded_time DESC, r.id DESC
                       ) AS rn
                FROM edu_exam_question_record r
                WHERE r.tenant_id = #{tenantId} AND r.school_id = #{schoolId} AND r.deleted = 0
                  AND r.review_status = 1 AND r.record_revision &gt;= 0 AND r.graded_time IS NOT NULL
                  AND r.question_id &gt; 0 AND r.paper_question_id &gt; 0
                  AND r.full_score &gt; 0 AND r.student_score &gt;= 0 AND r.student_score &lt; r.full_score
                  <if test="req.studentId != null">AND r.student_id = #{req.studentId}</if>
                  <if test="req.subjectId != null">AND r.subject_id = #{req.subjectId}</if>
                  <if test="req.gradeId != null">AND r.grade_id = #{req.gradeId}</if>
                  <if test="req.classId != null">AND r.class_id = #{req.classId}</if>
                  <if test="req.examId != null">AND r.exam_id = #{req.examId}</if>
                  AND EXISTS (
                      SELECT 1 FROM edu_exam e
                      WHERE e.id = r.exam_id AND e.tenant_id = r.tenant_id AND e.school_id = r.school_id
                        AND e.deleted = 0
                        <if test="req.semesterId != null">AND e.semester_id = #{req.semesterId}</if>
                  )
                  AND EXISTS (
                      SELECT 1 FROM edu_exam_score s
                      WHERE s.tenant_id = r.tenant_id AND s.school_id = r.school_id
                        AND s.exam_id = r.exam_id AND s.exam_subject_id = r.exam_subject_id
                        AND s.student_id = r.student_id AND s.subject_id = r.subject_id
                        AND s.grade_id = r.grade_id AND s.class_id = r.class_id
                        AND s.deleted = 0 AND s.absent_flag = 0 AND s.final_score &gt;= 0
                        AND EXISTS (
                            SELECT 1 FROM edu_exam_subject es
                            WHERE es.id = r.exam_subject_id AND es.tenant_id = r.tenant_id
                              AND es.school_id = r.school_id AND es.exam_id = r.exam_id
                              AND es.subject_id = r.subject_id AND es.deleted = 0
                              AND es.full_score &gt; 0 AND s.final_score &lt;= es.full_score
                              AND r.full_score &lt;= es.full_score
                        )
                  )
            ) p
            WHERE p.rn = 1
            ORDER BY p.latest_reviewed_time DESC, p.student_id, p.subject_id, p.question_id
            </script>
            """)
    IPage<EduWrongQuestionProjectionRow> selectPage(IPage<?> page, @Param("tenantId") Long tenantId,
            @Param("schoolId") Long schoolId, @Param("req") EduWrongQuestionViewPageReqVO req);

    /**
     * 与明细分页使用同一份授权投影证据，只按学生、班级或学科做服务端聚合；
     * 不返回可编辑累计记录 ID，也不跨出当前授权考试范围。
     */
    @Select("""
            <script>
            SELECT
              <choose>
                <when test="dimension == 'STUDENT'">p.student_id</when>
                <when test="dimension == 'CLASS'">p.class_id</when>
                <otherwise>p.subject_id</otherwise>
              </choose> AS group_id,
              COALESCE(SUM(p.wrong_count), 0) AS wrong_count,
              COUNT(DISTINCT p.student_id) AS student_count,
              COUNT(DISTINCT p.question_id) AS question_count,
              MAX(p.latest_reviewed_time) AS latest_time
            FROM (
                SELECT r.tenant_id, r.school_id, r.student_id, r.subject_id, r.question_id,
                       r.grade_id, r.class_id,
                       r.graded_time AS latest_reviewed_time,
                       COUNT(*) OVER (
                           PARTITION BY r.tenant_id, r.school_id, r.student_id, r.subject_id, r.question_id
                       ) AS wrong_count,
                       ROW_NUMBER() OVER (
                           PARTITION BY r.tenant_id, r.school_id, r.student_id, r.subject_id, r.question_id
                           ORDER BY r.graded_time DESC, r.id DESC
                       ) AS rn
                FROM edu_exam_question_record r
                WHERE r.tenant_id = #{tenantId} AND r.school_id = #{schoolId} AND r.deleted = 0
                  AND r.review_status = 1 AND r.record_revision &gt;= 0 AND r.graded_time IS NOT NULL
                  AND r.question_id &gt; 0 AND r.paper_question_id &gt; 0
                  AND r.full_score &gt; 0 AND r.student_score &gt;= 0 AND r.student_score &lt; r.full_score
                  <if test="req.studentId != null">AND r.student_id = #{req.studentId}</if>
                  <if test="req.subjectId != null">AND r.subject_id = #{req.subjectId}</if>
                  <if test="req.gradeId != null">AND r.grade_id = #{req.gradeId}</if>
                  <if test="req.classId != null">AND r.class_id = #{req.classId}</if>
                  <if test="req.examId != null">AND r.exam_id = #{req.examId}</if>
                  AND EXISTS (
                      SELECT 1 FROM edu_exam e
                      WHERE e.id = r.exam_id AND e.tenant_id = r.tenant_id AND e.school_id = r.school_id
                        AND e.deleted = 0
                        <if test="req.semesterId != null">AND e.semester_id = #{req.semesterId}</if>
                  )
                  AND EXISTS (
                      SELECT 1 FROM edu_exam_score s
                      WHERE s.tenant_id = r.tenant_id AND s.school_id = r.school_id
                        AND s.exam_id = r.exam_id AND s.exam_subject_id = r.exam_subject_id
                        AND s.student_id = r.student_id AND s.subject_id = r.subject_id
                        AND s.grade_id = r.grade_id AND s.class_id = r.class_id
                        AND s.deleted = 0 AND s.absent_flag = 0 AND s.final_score &gt;= 0
                        AND EXISTS (
                            SELECT 1 FROM edu_exam_subject es
                            WHERE es.id = r.exam_subject_id AND es.tenant_id = r.tenant_id
                              AND es.school_id = r.school_id AND es.exam_id = r.exam_id
                              AND es.subject_id = r.subject_id AND es.deleted = 0
                              AND es.full_score &gt; 0 AND s.final_score &lt;= es.full_score
                              AND r.full_score &lt;= es.full_score
                        )
                  )
            ) p
            WHERE p.rn = 1
            GROUP BY
              <choose>
                <when test="dimension == 'STUDENT'">p.student_id</when>
                <when test="dimension == 'CLASS'">p.class_id</when>
                <otherwise>p.subject_id</otherwise>
              </choose>
            ORDER BY wrong_count DESC, group_id ASC
            </script>
            """)
    List<EduWrongQuestionGroupRow> selectGroupSummary(@Param("tenantId") Long tenantId,
            @Param("schoolId") Long schoolId, @Param("dimension") String dimension,
            @Param("req") EduWrongQuestionGroupSummaryReqVO req);
}
