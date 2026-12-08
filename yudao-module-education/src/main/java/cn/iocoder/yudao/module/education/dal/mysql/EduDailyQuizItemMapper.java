package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduDailyQuizItemDO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface EduDailyQuizItemMapper extends BaseMapperX<EduDailyQuizItemDO> {

    default List<EduDailyQuizItemDO> selectByQuizId(Long quizId) {
        return selectList(new LambdaQueryWrapperX<EduDailyQuizItemDO>()
                .eq(EduDailyQuizItemDO::getQuizId, quizId)
                .orderByAsc(EduDailyQuizItemDO::getSeqNo)
                .orderByAsc(EduDailyQuizItemDO::getId));
    }

    /**
     * 取该学生在某题上最近一次答错的每日一练题目，用于错题本回显作答当时的题干。
     * 每日一练在入库时已保存当时的题干/答案/解析，属于作答时快照，不涉及用当前题库回填。
     */
    default EduDailyQuizItemDO selectLatestWrongByStudentAndQuestion(Long schoolId, Long studentId, Long questionId) {
        return selectOne(new LambdaQueryWrapperX<EduDailyQuizItemDO>()
                .eq(EduDailyQuizItemDO::getSchoolId, schoolId)
                .eq(EduDailyQuizItemDO::getStudentId, studentId)
                .eq(EduDailyQuizItemDO::getQuestionId, questionId)
                .eq(EduDailyQuizItemDO::getCorrectFlag, false)
                .orderByDesc(EduDailyQuizItemDO::getAnsweredTime)
                .orderByDesc(EduDailyQuizItemDO::getId)
                .last("LIMIT 1"));
    }

    default EduDailyQuizItemDO selectByQuizIdAndId(Long quizId, Long id) {
        return selectOne(new LambdaQueryWrapperX<EduDailyQuizItemDO>()
                .eq(EduDailyQuizItemDO::getQuizId, quizId)
                .eq(EduDailyQuizItemDO::getId, id)
                .last("LIMIT 1"));
    }

    /**
     * 仅当题目尚未作答时写入答案，返回受影响行数用于保证重复/并发提交的幂等。
     */
    default int markAnsweredIfPending(Long id, String studentAnswer, Boolean correctFlag,
                                      LocalDateTime answeredAt, Integer durationSeconds) {
        return update(null, new LambdaUpdateWrapper<EduDailyQuizItemDO>()
                .eq(EduDailyQuizItemDO::getId, id)
                .isNull(EduDailyQuizItemDO::getAnsweredTime)
                .set(EduDailyQuizItemDO::getStudentAnswer, studentAnswer)
                .set(EduDailyQuizItemDO::getCorrectFlag, correctFlag)
                .set(EduDailyQuizItemDO::getAnsweredTime, answeredAt)
                .set(EduDailyQuizItemDO::getDurationSeconds, durationSeconds));
    }
}
