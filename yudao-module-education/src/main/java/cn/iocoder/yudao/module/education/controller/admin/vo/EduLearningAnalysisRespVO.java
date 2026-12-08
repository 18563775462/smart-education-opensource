package cn.iocoder.yudao.module.education.controller.admin.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record EduLearningAnalysisRespVO(
        String scopeType,
        Long scopeId,
        String scopeName,
        Overview overview,
        List<SubjectMetric> subjects,
        List<TrendPoint> trends,
        List<DistributionItem> distribution,
        List<GroupComparison> comparisons,
        List<StudentRanking> students) {

    public record Overview(int scoreCount, int absentCount, int studentCount, int examCount,
                           BigDecimal averageRate, BigDecimal passRate, BigDecimal excellentRate,
                           BigDecimal maxRate, BigDecimal minRate) {}

    public record SubjectMetric(Long subjectId, String subjectName, int scoreCount, int studentCount,
                                BigDecimal averageScore, BigDecimal averageFullScore,
                                BigDecimal averageRate, BigDecimal passRate, BigDecimal excellentRate) {}

    public record TrendPoint(String label, LocalDate examDate, Long subjectId, String subjectName,
                             BigDecimal averageRate, BigDecimal passRate, int scoreCount) {}

    public record DistributionItem(String label, int count, BigDecimal rate) {}

    public record GroupComparison(Long id, String name, String type, int studentCount,
                                  BigDecimal averageRate, BigDecimal passRate) {}

    public record StudentRanking(Long studentId, String studentNo, String studentName,
                                 int scoreCount, int subjectCount, BigDecimal averageRate) {}
}
