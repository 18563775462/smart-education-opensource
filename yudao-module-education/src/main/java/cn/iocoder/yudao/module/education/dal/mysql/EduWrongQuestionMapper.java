package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionGroupSummaryReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionGroupRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface EduWrongQuestionMapper extends BaseMapperX<EduWrongQuestionDO> {
    /** Internal aggregate maintenance only, after exact exam/student authorization. */
    @Select("SELECT id,tenant_id,school_id,student_id,question_id,subject_id,wrong_count,latest_wrong_time,master_status "
            + "FROM edu_wrong_question WHERE tenant_id=#{tenantId} AND school_id=#{schoolId} "
            + "AND student_id=#{studentId} AND question_id=#{questionId} AND subject_id=#{subjectId} "
            + "AND deleted=0 LIMIT 1 FOR UPDATE")
    EduWrongQuestionDO selectAggregateForUpdate(@Param("tenantId") Long tenantId, @Param("schoolId") Long schoolId,
            @Param("studentId") Long studentId, @Param("questionId") Long questionId, @Param("subjectId") Long subjectId);

    /** Never uses a caller-supplied id alone; all identity/key predicates remain mandatory. */
    @Update("<script>UPDATE edu_wrong_question SET grade_id=#{row.gradeId},class_id=#{row.classId},update_time=CURRENT_TIMESTAMP "
            + "<if test='row.wrongCount != null'>,wrong_count=#{row.wrongCount},latest_wrong_time=#{row.lastWrongTime}</if> "
            + "<if test='row.masterStatus != null'>,master_status=#{row.masterStatus}</if> "
            + "WHERE id=#{row.id} AND tenant_id=#{tenantId} AND school_id=#{row.schoolId} "
            + "AND student_id=#{row.studentId} AND question_id=#{row.questionId} "
            + "AND subject_id=#{row.subjectId} AND deleted=0</script>")
    int updateAggregate(@Param("tenantId") Long tenantId, @Param("row") EduWrongQuestionDO row);

    default EduWrongQuestionDO selectByStudentAndQuestion(Long studentId, Long questionId) {
        return selectOne(new LambdaQueryWrapperX<EduWrongQuestionDO>()
                .eq(EduWrongQuestionDO::getStudentId, studentId)
                .eq(EduWrongQuestionDO::getQuestionId, questionId).last("LIMIT 1 FOR UPDATE"));
    }

    default PageResult<EduWrongQuestionDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduWrongQuestionDO>()
                .eqIfPresent(EduWrongQuestionDO::getSchoolId, reqVO.getSchoolId())
                .eqIfPresent(EduWrongQuestionDO::getStudentId, reqVO.getStudentId())
                .eqIfPresent(EduWrongQuestionDO::getSubjectId, reqVO.getSubjectId())
                .eqIfPresent(EduWrongQuestionDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduWrongQuestionDO::getClassId, reqVO.getClassId())
                .eqIfPresent(EduWrongQuestionDO::getMasterStatus, reqVO.getMasterStatus())
                .orderByAsc(EduWrongQuestionDO::getMasterStatus)
                .orderByDesc(EduWrongQuestionDO::getLastWrongTime));
    }

    /**
     * 全校历史累计视图的只读聚合。租户、学校、软删除与行级数据权限仍由既有拦截器和服务端作用域共同约束；
     * 聚合结果不返回可编辑记录 ID，避免把概览误当成单条错题。
     */
    @Select("""
            <script>
            SELECT
              <choose>
                <when test="dimension == 'STUDENT'">w.student_id</when>
                <when test="dimension == 'CLASS'">w.class_id</when>
                <otherwise>w.subject_id</otherwise>
              </choose> AS group_id,
              COALESCE(SUM(w.wrong_count), 0) AS wrong_count,
              COUNT(DISTINCT w.student_id) AS student_count,
              COUNT(DISTINCT w.question_id) AS question_count,
              SUM(CASE WHEN w.master_status = 0 THEN 1 ELSE 0 END) AS pending_count,
              MAX(w.latest_wrong_time) AS latest_time
            FROM edu_wrong_question w
            WHERE w.tenant_id = #{tenantId} AND w.school_id = #{schoolId} AND w.deleted = 0
              AND <choose>
                    <when test="dimension == 'STUDENT'">w.student_id &gt; 0</when>
                    <when test="dimension == 'CLASS'">w.class_id &gt; 0</when>
                    <otherwise>w.subject_id &gt; 0</otherwise>
                  </choose>
              <if test="req.studentId != null">AND w.student_id = #{req.studentId}</if>
              <if test="req.subjectId != null">AND w.subject_id = #{req.subjectId}</if>
              <if test="req.gradeId != null">AND w.grade_id = #{req.gradeId}</if>
              <if test="req.classId != null">AND w.class_id = #{req.classId}</if>
              <if test="req.masterStatus != null">AND w.master_status = #{req.masterStatus}</if>
            GROUP BY
              <choose>
                <when test="dimension == 'STUDENT'">w.student_id</when>
                <when test="dimension == 'CLASS'">w.class_id</when>
                <otherwise>w.subject_id</otherwise>
              </choose>
            ORDER BY wrong_count DESC, group_id ASC
            </script>
            """)
    List<EduWrongQuestionGroupRow> selectGroupSummary(@Param("tenantId") Long tenantId,
            @Param("schoolId") Long schoolId, @Param("dimension") String dimension,
            @Param("req") EduWrongQuestionGroupSummaryReqVO req);
}
