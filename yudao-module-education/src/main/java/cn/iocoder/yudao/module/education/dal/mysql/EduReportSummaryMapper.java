package cn.iocoder.yudao.module.education.dal.mysql;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.util.List;

/** Fixed aggregate queries: real education tables remain visible to tenant and row-permission plugins. */
@Mapper
public interface EduReportSummaryMapper {

    @Select("SELECT COUNT(*) FROM edu_student_profile sp WHERE sp.tenant_id=#{tenantId} "
            + "AND sp.school_id=#{schoolId} AND sp.deleted=0")
    Long countStudents(@Param("tenantId") Long tenantId, @Param("schoolId") Long schoolId);

    @Select("SELECT COUNT(*) FROM edu_teacher_profile tp WHERE tp.tenant_id=#{tenantId} "
            + "AND tp.school_id=#{schoolId} AND tp.deleted=0")
    Long countTeachers(@Param("tenantId") Long tenantId, @Param("schoolId") Long schoolId);

    @Select("SELECT COUNT(*) FROM edu_class c WHERE c.tenant_id=#{tenantId} "
            + "AND c.school_id=#{schoolId} AND c.deleted=0")
    Long countClasses(@Param("tenantId") Long tenantId, @Param("schoolId") Long schoolId);

    @Select("SELECT COUNT(*) FROM edu_exam e WHERE e.tenant_id=#{tenantId} "
            + "AND e.school_id=#{schoolId} AND e.deleted=0")
    Long countExams(@Param("tenantId") Long tenantId, @Param("schoolId") Long schoolId);

    // No ignore annotation or executeIgnore: SCORE and EXAM predicates must BOTH apply.
    // Scores do not have publish_status. Publication is not inferred from exam metadata.
    String VALID_SCORE_ROWS = " FROM edu_exam_score es "
            + "JOIN edu_exam e ON e.id=es.exam_id AND e.tenant_id=es.tenant_id "
            + "AND e.school_id=es.school_id AND e.subject_id=es.subject_id AND e.grade_id=es.grade_id "
            + "AND (e.class_id IS NULL OR e.class_id=es.class_id) AND e.deleted=0 "
            + "JOIN edu_exam_subject xs ON xs.id=es.exam_subject_id AND xs.exam_id=es.exam_id "
            + "AND xs.subject_id=es.subject_id AND xs.tenant_id=es.tenant_id "
            + "AND xs.school_id=es.school_id AND xs.deleted=0 "
            + "JOIN edu_subject s ON s.id=es.subject_id AND s.tenant_id=es.tenant_id "
            + "AND s.school_id=es.school_id AND s.deleted=0 "
            + "WHERE es.tenant_id=#{tenantId} AND es.school_id=#{schoolId} AND es.deleted=0 "
            + "AND (es.absent_flag=0 OR es.absent_flag IS NULL) AND es.final_score IS NOT NULL "
            + "AND xs.full_score>0 AND es.final_score>=0 AND es.final_score<=xs.full_score";

    @Select("SELECT COUNT(*) AS sampleCount, ROUND(AVG(es.final_score),2) AS averageScore" + VALID_SCORE_ROWS)
    ScoreAggregate selectScoreAggregate(@Param("tenantId") Long tenantId, @Param("schoolId") Long schoolId);

    @Select("SELECT es.subject_id AS subjectId, s.subject_name AS name, "
            + "ROUND(AVG(es.final_score),2) AS mean_score, COUNT(*) AS sampleCount" + VALID_SCORE_ROWS
            + " GROUP BY es.subject_id,s.subject_name ORDER BY AVG(es.final_score) DESC,es.subject_id ASC")
    @Results(@Result(column = "mean_score", property = "value"))
    List<SubjectAggregate> selectSubjectAggregates(@Param("tenantId") Long tenantId, @Param("schoolId") Long schoolId);

    @Data
    class ScoreAggregate {
        private Long sampleCount;
        private BigDecimal averageScore;
    }

    @Data
    class SubjectAggregate {
        private Long subjectId;
        private String name;
        private BigDecimal value;
        private Long sampleCount;
    }
}
