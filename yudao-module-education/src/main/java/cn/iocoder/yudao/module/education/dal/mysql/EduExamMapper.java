package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTeachingAssignmentDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface EduExamMapper extends BaseMapperX<EduExamDO> {
    /** 同一考试的成绩通知串行处理，避免重复点击或并发请求产生重复消息。 */
    @Select("SELECT id FROM edu_exam WHERE id = #{id} AND school_id = #{schoolId} " +
            "AND tenant_id = #{tenantId} AND deleted = b'0' FOR UPDATE")
    Long lockForScoreNotice(@Param("id") Long id, @Param("schoolId") Long schoolId,
                            @Param("tenantId") Long tenantId);

    default EduExamDO selectByNameAndClassId(String name, Long classId) {
        return selectOne(new LambdaQueryWrapperX<EduExamDO>()
                .eq(EduExamDO::getName, name)
                .eq(EduExamDO::getClassId, classId));
    }

    default List<EduExamDO> selectGradeExamGroup(EduExamDO exam) {
        return selectList(new LambdaQueryWrapperX<EduExamDO>()
                .eq(EduExamDO::getName, exam.getName())
                .eq(EduExamDO::getSemesterId, exam.getSemesterId())
                .eq(EduExamDO::getGradeId, exam.getGradeId())
                .eq(EduExamDO::getSubjectId, exam.getSubjectId()));
    }

    default PageResult<EduExamDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, buildQuery(reqVO));
    }

    default PageResult<EduExamDO> selectPage(EduPageReqVO reqVO, List<EduTeachingAssignmentDO> assignments) {
        LambdaQueryWrapperX<EduExamDO> query = buildQuery(reqVO);
        List<EduTeachingAssignmentDO> bound = assignments == null ? List.of() : assignments.stream()
                .filter(a -> a.getSemesterId() != null && a.getSchoolId() != null && a.getGradeId() != null
                        && a.getClassId() != null && a.getSubjectId() != null).toList();
        if (bound.isEmpty()) return selectPage(reqVO, query.apply("1=0"));
        query.and(wrapper -> {
            boolean first = true;
            for (EduTeachingAssignmentDO assignment : bound) {
                if (!first) wrapper.or();
                wrapper.nested(item -> item
                        .eq(EduExamDO::getSchoolId, assignment.getSchoolId())
                        .eq(EduExamDO::getSemesterId, assignment.getSemesterId())
                        .eq(EduExamDO::getGradeId, assignment.getGradeId())
                        .eq(EduExamDO::getSubjectId, assignment.getSubjectId())
                        .and(location -> location
                                .eq(EduExamDO::getClassId, assignment.getClassId())
                                .or()
                                .isNull(EduExamDO::getClassId)
                                .eq(EduExamDO::getGradeId, assignment.getGradeId())));
                first = false;
            }
        });
        return selectPage(reqVO, query);
    }

    default LambdaQueryWrapperX<EduExamDO> buildQuery(EduPageReqVO reqVO) {
        LambdaQueryWrapperX<EduExamDO> query = new LambdaQueryWrapperX<EduExamDO>()
                .eqIfPresent(EduExamDO::getSchoolId, reqVO.getSchoolId())
                .eqIfPresent(EduExamDO::getSemesterId, reqVO.getSemesterId())
                .eqIfPresent(EduExamDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduExamDO::getClassId, reqVO.getClassId())
                .eqIfPresent(EduExamDO::getSubjectId, reqVO.getSubjectId())
                .eqIfPresent(EduExamDO::getType, reqVO.getExamType())
                .eqIfPresent(EduExamDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduExamDO::getStartDate).orderByDesc(EduExamDO::getId);
        String term = "EXISTS (SELECT 1 FROM edu_semester exam_filter_term WHERE "
                + "exam_filter_term.id=edu_exam.semester_id AND exam_filter_term.tenant_id=edu_exam.tenant_id "
                + "AND exam_filter_term.school_id=edu_exam.school_id AND exam_filter_term.deleted=0 ";
        if (reqVO.getAcademicYearId() != null) query.apply(term + "AND exam_filter_term.school_year_id={0})", reqVO.getAcademicYearId());
        if (reqVO.getSemester() != null) query.apply(term + "AND exam_filter_term.semester_no={0})", reqVO.getSemester());
        if (reqVO.getCampusId() != null) query.apply("EXISTS (SELECT 1 FROM edu_grade exam_filter_grade WHERE "
                + "exam_filter_grade.id=edu_exam.grade_id AND exam_filter_grade.tenant_id=edu_exam.tenant_id "
                + "AND exam_filter_grade.school_id=edu_exam.school_id AND exam_filter_grade.deleted=0 AND exam_filter_grade.campus_id={0})", reqVO.getCampusId());
        if (StrUtil.isNotBlank(reqVO.getKeyword())) {
            query.like(EduExamDO::getName, reqVO.getKeyword());
        }
        return query;
    }
}
