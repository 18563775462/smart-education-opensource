package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamQuestionRecordDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduExamQuestionRecordMapper extends BaseMapperX<EduExamQuestionRecordDO> {
    default EduExamQuestionRecordDO selectLatestWrongByStudentAndQuestion(Long studentId, Long questionId) {
        return selectOne(new LambdaQueryWrapperX<EduExamQuestionRecordDO>()
                .eq(EduExamQuestionRecordDO::getStudentId, studentId).eq(EduExamQuestionRecordDO::getQuestionId, questionId)
                .eq(EduExamQuestionRecordDO::getReviewStatus, 1)
                .apply("student_score >= 0 AND full_score > 0 AND student_score < full_score")
                .orderByDesc(EduExamQuestionRecordDO::getAnswerTime).orderByDesc(EduExamQuestionRecordDO::getId).last("LIMIT 1"));
    }
    /** Atomic compare-and-set; tenant/data permission interceptors still apply. */
    default int updateReviewedVersion(EduExamQuestionRecordDO record, long expectedRevision) {
        return update(record, new LambdaQueryWrapperX<EduExamQuestionRecordDO>()
                .eq(EduExamQuestionRecordDO::getId, record.getId())
                .eq(EduExamQuestionRecordDO::getRecordRevision, expectedRevision));
    }
    default EduExamQuestionRecordDO selectUnique(Long examId, Long studentId, Long paperQuestionId) {
        return selectOne(new LambdaQueryWrapperX<EduExamQuestionRecordDO>()
                .eq(EduExamQuestionRecordDO::getExamId, examId)
                .eq(EduExamQuestionRecordDO::getStudentId, studentId)
                .eq(EduExamQuestionRecordDO::getPaperQuestionId, paperQuestionId).last("LIMIT 1 FOR UPDATE"));
    }
    /** Current read after the write lock; outer scanner/Agent transactions may have an old RR snapshot. */
    default List<EduExamQuestionRecordDO> selectListForUpdate(Long examId, Long studentId) {
        return selectList(new LambdaQueryWrapperX<EduExamQuestionRecordDO>()
                .eq(EduExamQuestionRecordDO::getExamId, examId)
                .eq(EduExamQuestionRecordDO::getStudentId, studentId)
                .orderByAsc(EduExamQuestionRecordDO::getPaperQuestionId).last("FOR UPDATE"));
    }
    default List<EduExamQuestionRecordDO> selectList(Long examId, Long studentId) {
        return selectList(new LambdaQueryWrapperX<EduExamQuestionRecordDO>()
                .eq(EduExamQuestionRecordDO::getExamId, examId)
                .eqIfPresent(EduExamQuestionRecordDO::getStudentId, studentId)
                .orderByAsc(EduExamQuestionRecordDO::getStudentId)
                .orderByAsc(EduExamQuestionRecordDO::getPaperQuestionId));
    }
    default Long selectCountByPaperId(Long paperId) {
        return selectCount(new LambdaQueryWrapperX<EduExamQuestionRecordDO>()
                .inSql(EduExamQuestionRecordDO::getPaperQuestionId,
                        "SELECT id FROM edu_exam_paper_question WHERE paper_id = " + paperId + " AND deleted = 0"));
    }
}
