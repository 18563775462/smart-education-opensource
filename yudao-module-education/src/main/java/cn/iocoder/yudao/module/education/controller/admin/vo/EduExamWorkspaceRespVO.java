package cn.iocoder.yudao.module.education.controller.admin.vo;

import java.math.BigDecimal;
import java.util.List;

/** 仅包含当前登录人有权查看的学生，不代表全校考试完成度。 */
public record EduExamWorkspaceRespVO(
        Long examId, String paperName, int questionCount, BigDecimal fullScore,
        int studentCount, int recordedCount, int absentCount, int completeCount,
        int issueCount, List<Student> students, List<QuestionEvidence> questionEvidence,
        KnowledgeDiagnosis knowledgeDiagnosis) {
    public record Student(Long studentId, String studentNo, String studentName,
                          BigDecimal score, BigDecimal questionScore, int gradedCount,
                          boolean absent, String state, List<String> issues) {}
    /** 只计无复核冲突、非缺考学生的当前试卷逐题记录，未录分不按零分。 */
    public record QuestionEvidence(Long paperQuestionId, String questionNo, BigDecimal fullScore,
                                   int eligibleStudentCount, int gradedCount, int missingCount,
                                   int fullMarkCount, BigDecimal averageScore, BigDecimal averageRate,
                                   List<StudentEvidence> students) {}
    public record StudentEvidence(Long studentId, String studentNo, String studentName, BigDecimal score) {}
    public record KnowledgeDiagnosis(int capturedQuestionCount, int legacyQuestionCount, int corruptQuestionCount,
                                     int unlinkedQuestionCount, int reviewedSampleCount,
                                     List<KnowledgeEvidence> knowledgePoints, String coverageNote) {}
    public record KnowledgeEvidence(Long knowledgePointId, List<String> frozenNames, List<String> questionNos,
                                    List<Long> paperQuestionIds, int sampleCount, int studentCount, int lostStudentCount,
                                    BigDecimal scoreRate, List<KnowledgeStudent> students) {}
    public record KnowledgeStudent(Long studentId, String studentNo, String studentName, int sampleCount,
                                   BigDecimal earnedScore, BigDecimal possibleScore, BigDecimal scoreRate,
                                   String suggestedTier) {}
}
