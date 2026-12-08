package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileClassDiagnosisRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduClassDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduKnowledgePointDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionKnowledgeRelDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduClassMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduKnowledgePointMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionKnowledgeRelMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduSubjectMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWrongQuestionMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.DATA_SCOPE_DENIED;

/**
 * 教师移动端班级诊断：只聚合当前班级在册学生的历史错题。
 *
 * <p>教师任教范围由控制器先校验；这里再按学校、班级、在册学生显式收窄，
 * 不依赖 PC 端错题查询权限，也不返回学生联系方式。</p>
 */
@Service
public class EduMobileDiagnosisService {

    @Resource private EduClassMapper classMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduWrongQuestionMapper wrongQuestionMapper;
    @Resource private EduQuestionKnowledgeRelMapper knowledgeRelMapper;
    @Resource private EduKnowledgePointMapper knowledgePointMapper;

    public EduMobileClassDiagnosisRespVO getClassDiagnosis(Long classId, Long subjectId) {
        EduClassDO clazz = DataPermissionUtils.executeIgnore(() -> classMapper.selectById(classId));
        if (clazz == null || Boolean.TRUE.equals(clazz.getDeleted())) throw exception(DATA_SCOPE_DENIED);
        Long schoolId = clazz.getSchoolId();
        EduMobileClassDiagnosisRespVO result = new EduMobileClassDiagnosisRespVO();
        result.setClassId(classId);
        result.setClassName(clazz.getName());
        result.setSubjectId(subjectId);
        EduSubjectDO subject = subjectId == null ? null
                : DataPermissionUtils.executeIgnore(() -> subjectMapper.selectById(subjectId));
        result.setSubjectName(subject == null ? "全部学科" : subject.getName());

        List<EduStudentDO> students = DataPermissionUtils.executeIgnore(() ->
                studentMapper.selectListByClassIds(List.of(classId))).stream()
                .filter(item -> Objects.equals(item.getSchoolId(), schoolId)
                        && Objects.equals(item.getStatus(), 0))
                .toList();
        if (students.isEmpty()) {
            result.setTotalWrongCount(0L);
            result.setStudentCount(0);
            result.setQuestionCount(0);
            result.setNote("当前班级暂无在册学生");
            return result;
        }
        Map<Long, EduStudentDO> studentMap = students.stream()
                .collect(Collectors.toMap(EduStudentDO::getId, Function.identity()));
        List<Long> studentIds = students.stream().map(EduStudentDO::getId).toList();
        List<EduWrongQuestionDO> wrongQuestions = DataPermissionUtils.executeIgnore(() ->
                wrongQuestionMapper.selectList(new LambdaQueryWrapperX<EduWrongQuestionDO>()
                        .eq(EduWrongQuestionDO::getSchoolId, schoolId)
                        .in(EduWrongQuestionDO::getStudentId, studentIds)
                        .eqIfPresent(EduWrongQuestionDO::getSubjectId, subjectId)
                        .orderByDesc(EduWrongQuestionDO::getWrongCount)
                        .last("LIMIT 5000")));
        if (wrongQuestions.isEmpty()) {
            result.setTotalWrongCount(0L);
            result.setStudentCount(0);
            result.setQuestionCount(0);
            result.setNote("当前班级暂无历史错题记录");
            return result;
        }

        long totalWrongCount = 0L;
        Set<Long> allQuestionIds = new HashSet<>();
        Map<Long, Long> studentWrongCounts = new HashMap<>();
        Map<Long, Set<Long>> studentQuestions = new HashMap<>();
        Map<Long, LocalDateTime> studentLatest = new HashMap<>();
        for (EduWrongQuestionDO wrong : wrongQuestions) {
            if (wrong.getStudentId() == null || !studentMap.containsKey(wrong.getStudentId())) continue;
            long count = wrong.getWrongCount() == null ? 0L : wrong.getWrongCount();
            totalWrongCount += count;
            if (wrong.getQuestionId() != null) allQuestionIds.add(wrong.getQuestionId());
            studentWrongCounts.merge(wrong.getStudentId(), count, Long::sum);
            if (wrong.getQuestionId() != null) {
                studentQuestions.computeIfAbsent(wrong.getStudentId(), id -> new HashSet<>())
                        .add(wrong.getQuestionId());
            }
            LocalDateTime latest = wrong.getLastWrongTime();
            if (latest != null) {
                studentLatest.merge(wrong.getStudentId(), latest,
                        (left, right) -> left.isAfter(right) ? left : right);
            }
        }

        result.setTotalWrongCount(totalWrongCount);
        result.setStudentCount(studentWrongCounts.size());
        result.setQuestionCount(allQuestionIds.size());
        result.setStudents(studentStats(studentMap, studentWrongCounts, studentQuestions, studentLatest));
        result.setKnowledgePoints(knowledgePointStats(schoolId, clazz.getGradeId(), subjectId, wrongQuestions));
        result.setNote("基于当前班级在册学生的历史错题累计，不代表单场考试；复练标记不等于已掌握。");
        return result;
    }

    private List<EduMobileClassDiagnosisRespVO.StudentStat> studentStats(
            Map<Long, EduStudentDO> studentMap,
            Map<Long, Long> wrongCounts,
            Map<Long, Set<Long>> questions,
            Map<Long, LocalDateTime> latest) {
        List<EduMobileClassDiagnosisRespVO.StudentStat> values = new ArrayList<>();
        wrongCounts.forEach((studentId, count) -> {
            EduStudentDO student = studentMap.get(studentId);
            if (student == null) return;
            values.add(new EduMobileClassDiagnosisRespVO.StudentStat(
                    studentId, student.getName(), student.getStudentNo(), count,
                    questions.getOrDefault(studentId, Set.of()).size(), latest.get(studentId)));
        });
        values.sort(Comparator.comparing(EduMobileClassDiagnosisRespVO.StudentStat::getWrongCount,
                Comparator.nullsLast(Long::compareTo)).reversed());
        return values.stream().limit(20).toList();
    }

    private List<EduMobileClassDiagnosisRespVO.KnowledgePointStat> knowledgePointStats(
            Long schoolId, Long gradeId, Long subjectId, List<EduWrongQuestionDO> wrongQuestions) {
        Set<Long> questionIds = wrongQuestions.stream().map(EduWrongQuestionDO::getQuestionId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (questionIds.isEmpty()) return List.of();
        List<EduQuestionKnowledgeRelDO> relations = knowledgeRelMapper.selectListByQuestionIds(questionIds);
        if (relations.isEmpty()) return List.of();
        Map<Long, Long> questionWrongCounts = new HashMap<>();
        for (EduWrongQuestionDO wrong : wrongQuestions) {
            if (wrong.getQuestionId() == null) continue;
            questionWrongCounts.merge(wrong.getQuestionId(),
                    wrong.getWrongCount() == null ? 0L : wrong.getWrongCount(), Long::sum);
        }
        Map<Long, Long> pointWrongCounts = new HashMap<>();
        Map<Long, Set<Long>> pointStudents = new HashMap<>();
        Map<Long, Set<Long>> pointQuestions = new HashMap<>();
        Map<Long, Set<Long>> questionStudents = new HashMap<>();
        for (EduWrongQuestionDO wrong : wrongQuestions) {
            if (wrong.getQuestionId() == null || wrong.getStudentId() == null) continue;
            questionStudents.computeIfAbsent(wrong.getQuestionId(), id -> new HashSet<>())
                    .add(wrong.getStudentId());
        }
        for (EduQuestionKnowledgeRelDO relation : relations) {
            Long pointId = relation.getKnowledgePointId();
            if (pointId == null) continue;
            pointWrongCounts.merge(pointId,
                    questionWrongCounts.getOrDefault(relation.getQuestionId(), 0L), Long::sum);
            pointQuestions.computeIfAbsent(pointId, id -> new HashSet<>())
                    .add(relation.getQuestionId());
            pointStudents.computeIfAbsent(pointId, id -> new HashSet<>())
                    .addAll(questionStudents.getOrDefault(relation.getQuestionId(), Set.of()));
        }
        if (pointWrongCounts.isEmpty()) return List.of();
        Map<Long, EduKnowledgePointDO> points = DataPermissionUtils.executeIgnore(() ->
                        knowledgePointMapper.selectBatchIds(pointWrongCounts.keySet())).stream()
                .filter(item -> Objects.equals(item.getSchoolId(), schoolId)
                        && Objects.equals(item.getStatus(), 0)
                        && (gradeId == null || Objects.equals(item.getGradeId(), gradeId))
                        && (subjectId == null || Objects.equals(item.getSubjectId(), subjectId)))
                .collect(Collectors.toMap(EduKnowledgePointDO::getId, Function.identity()));
        List<EduMobileClassDiagnosisRespVO.KnowledgePointStat> values = new ArrayList<>();
        points.forEach((pointId, point) -> values.add(
                new EduMobileClassDiagnosisRespVO.KnowledgePointStat(
                        pointId, point.getName(), pointWrongCounts.get(pointId),
                        pointStudents.getOrDefault(pointId, Set.of()).size(),
                        pointQuestions.getOrDefault(pointId, Set.of()).size())));
        values.sort(Comparator.comparing(EduMobileClassDiagnosisRespVO.KnowledgePointStat::getWrongCount,
                Comparator.nullsLast(Long::compareTo)).reversed());
        return values.stream().limit(10).toList();
    }
}
