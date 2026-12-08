package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduDailyQuizDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface EduDailyQuizMapper extends BaseMapperX<EduDailyQuizDO> {

    default EduDailyQuizDO selectByStudentAndDate(Long studentId, LocalDate quizDate) {
        return selectOne(new LambdaQueryWrapperX<EduDailyQuizDO>()
                .eq(EduDailyQuizDO::getStudentId, studentId)
                .eq(EduDailyQuizDO::getQuizDate, quizDate)
                .last("LIMIT 1"));
    }

    default List<EduDailyQuizDO> selectCompletedBeforeOrOn(Long studentId, LocalDate quizDate, int limit) {
        return selectList(new LambdaQueryWrapperX<EduDailyQuizDO>()
                .eq(EduDailyQuizDO::getStudentId, studentId)
                .eq(EduDailyQuizDO::getStatus, 1)
                .le(EduDailyQuizDO::getQuizDate, quizDate)
                .orderByDesc(EduDailyQuizDO::getQuizDate)
                .last("LIMIT " + limit));
    }

    default Long selectCompletedCount(Long studentId) {
        return selectCount(new LambdaQueryWrapperX<EduDailyQuizDO>()
                .eq(EduDailyQuizDO::getStudentId, studentId)
                .eq(EduDailyQuizDO::getStatus, 1));
    }

    /**
     * 原子累计一题的作答结果，避免并发提交时基于旧快照覆盖已答/答对数量。
     *
     * <p>MySQL 的 SET 子句按从左到右执行，因此 status 判断使用的是自增后的 answered_count，
     * completed_time 判断使用的是刚写入的 status。</p>
     */
    @Update("""
            UPDATE edu_daily_quiz
               SET answered_count = answered_count + 1,
                   correct_count = correct_count + #{correctIncrement},
                   status = IF(answered_count >= question_count, 1, status),
                   completed_time = IF(status = 1 AND completed_time IS NULL, #{answeredAt}, completed_time)
             WHERE id = #{quizId} AND deleted = 0
            """)
    int incrementAnswered(@Param("quizId") Long quizId,
                          @Param("correctIncrement") int correctIncrement,
                          @Param("answeredAt") LocalDateTime answeredAt);
}
