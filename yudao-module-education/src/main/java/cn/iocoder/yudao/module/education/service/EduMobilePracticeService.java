package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobilePracticeOptionRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobilePracticeQuestionRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobilePracticeSubmitReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobilePracticeSubmitRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduKnowledgePointDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionBankDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionKnowledgeRelDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentPracticeAttemptDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduKnowledgePointMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionBankMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionKnowledgeRelMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentPracticeAttemptMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduSubjectMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWrongQuestionMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.DATA_SCOPE_DENIED;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.QUESTION_CONTENT_INVALID;

/**
 * 学生自主练习：只读取本校本年级已审核发布的公共题库题目。
 *
 * <p>不依赖教师任教范围，也不返回未发布题目；提交后仅记录个人练习，不改写考试成绩。</p>
 */
@Service
public class EduMobilePracticeService {

    @Resource private EduQuestionBankMapper questionBankMapper;
    @Resource private EduQuestionMapper questionMapper;
    @Resource private EduKnowledgePointMapper knowledgePointMapper;
    @Resource private EduQuestionKnowledgeRelMapper knowledgeRelMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduStudentPracticeAttemptMapper attemptMapper;
    @Resource private EduWrongQuestionMapper wrongQuestionMapper;

    public EduMobilePracticeOptionRespVO getOptions(EduStudentDO student) {
        EduMobilePracticeOptionRespVO result = new EduMobilePracticeOptionRespVO();
        if (student.getSchoolId() == null || student.getGradeId() == null) return result;
        List<EduQuestionBankDO> banks = allowedBanks(student, null);
        List<EduKnowledgePointDO> points = DataPermissionUtils.executeIgnore(() ->
                knowledgePointMapper.selectList(new LambdaQueryWrapperX<EduKnowledgePointDO>()
                        .eq(EduKnowledgePointDO::getSchoolId, student.getSchoolId())
                        .eq(EduKnowledgePointDO::getGradeId, student.getGradeId())
                        .eq(EduKnowledgePointDO::getStatus, 0)
                        .orderByAsc(EduKnowledgePointDO::getSort)
                        .orderByAsc(EduKnowledgePointDO::getId)));
        Set<Long> subjectIds = new HashSet<>();
        banks.forEach(item -> Optional.ofNullable(item.getSubjectId()).ifPresent(subjectIds::add));
        points.forEach(item -> Optional.ofNullable(item.getSubjectId()).ifPresent(subjectIds::add));
        Map<Long, EduSubjectDO> subjects = subjectIds.isEmpty() ? Map.of()
                : DataPermissionUtils.executeIgnore(() -> subjectMapper.selectBatchIds(subjectIds)).stream()
                .filter(item -> Objects.equals(item.getStatus(), 0)
                        && Objects.equals(item.getSchoolId(), student.getSchoolId()))
                .collect(Collectors.toMap(EduSubjectDO::getId, item -> item));

        Map<Long, EduMobilePracticeOptionRespVO.SubjectOption> grouped = new LinkedHashMap<>();
        for (EduQuestionBankDO bank : banks) {
            EduSubjectDO subject = subjects.get(bank.getSubjectId());
            if (subject == null) continue;
            grouped.computeIfAbsent(subject.getId(), id -> subjectOption(subject))
                    .getBanks().add(new EduMobilePracticeOptionRespVO.BankOption(bank.getId(), bank.getName()));
        }
        for (EduKnowledgePointDO point : points) {
            EduSubjectDO subject = subjects.get(point.getSubjectId());
            if (subject == null) continue;
            grouped.computeIfAbsent(subject.getId(), id -> subjectOption(subject))
                    .getKnowledgePoints()
                    .add(new EduMobilePracticeOptionRespVO.KnowledgePointOption(point.getId(), point.getName()));
        }
        result.setSubjects(grouped.values().stream()
                .sorted(Comparator.comparing(EduMobilePracticeOptionRespVO.SubjectOption::getName,
                        Comparator.nullsLast(String::compareTo)))
                .toList());
        return result;
    }

    public PageResult<EduMobilePracticeQuestionRespVO> getQuestionPage(EduStudentDO student,
                                                                        Long subjectId,
                                                                        Long bankId,
                                                                        Long knowledgePointId,
                                                                        PageParam page) {
        if (subjectId == null || student.getSchoolId() == null || student.getGradeId() == null) {
            return PageResult.empty();
        }
        List<EduQuestionBankDO> banks = allowedBanks(student, subjectId);
        if (bankId != null) {
            banks = banks.stream().filter(item -> Objects.equals(item.getId(), bankId)).toList();
        }
        if (banks.isEmpty()) return PageResult.empty();
        if (knowledgePointId != null && !isAllowedKnowledgePoint(student, subjectId, knowledgePointId)) {
            return PageResult.empty();
        }
        List<Long> questionIds = null;
        if (knowledgePointId != null) {
            questionIds = knowledgeRelMapper.selectListByKnowledgePointId(knowledgePointId).stream()
                    .map(EduQuestionKnowledgeRelDO::getQuestionId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
            if (questionIds.isEmpty()) return PageResult.empty();
        }
        List<Long> bankIds = banks.stream().map(EduQuestionBankDO::getId).toList();
        PageResult<EduQuestionDO> questions = questionMapper.selectPage(page,
                new LambdaQueryWrapperX<EduQuestionDO>()
                        .in(EduQuestionDO::getBankId, bankIds)
                        .eq(EduQuestionDO::getSchoolId, student.getSchoolId())
                        .eq(EduQuestionDO::getGradeId, student.getGradeId())
                        .eq(EduQuestionDO::getSubjectId, subjectId)
                        .eq(EduQuestionDO::getStatus, 0)
                        .eq(EduQuestionDO::getAuditStatus, 2)
                        .inIfPresent(EduQuestionDO::getId, questionIds)
                        .orderByAsc(EduQuestionDO::getId));
        return new PageResult<>(toQuestionResp(questions.getList(), banks), questions.getTotal());
    }

    /**
     * 薄弱点推荐：从学生最近错题反查知识点，再在同年级公共题库中找同类题。
     * 只做规则召回，不调用模型；同一道错题不会再次出现在推荐里。
     */
    public List<EduMobilePracticeQuestionRespVO> getRecommendations(EduStudentDO student, Long subjectId) {
        if (student.getSchoolId() == null || student.getGradeId() == null) return List.of();
        List<EduWrongQuestionDO> wrongQuestions = DataPermissionUtils.executeIgnore(() ->
                wrongQuestionMapper.selectList(new LambdaQueryWrapperX<EduWrongQuestionDO>()
                        .eq(EduWrongQuestionDO::getSchoolId, student.getSchoolId())
                        .eq(EduWrongQuestionDO::getStudentId, student.getId())
                        .eqIfPresent(EduWrongQuestionDO::getSubjectId, subjectId)
                        .orderByDesc(EduWrongQuestionDO::getWrongCount)
                        .orderByDesc(EduWrongQuestionDO::getLastWrongTime)
                        .last("LIMIT 50")));
        if (wrongQuestions.isEmpty()) return List.of();
        Set<Long> wrongQuestionIds = wrongQuestions.stream().map(EduWrongQuestionDO::getQuestionId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (wrongQuestionIds.isEmpty()) return List.of();
        Set<Long> pointIds = knowledgeRelMapper.selectListByQuestionIds(wrongQuestionIds).stream()
                .map(EduQuestionKnowledgeRelDO::getKnowledgePointId)
                .filter(Objects::nonNull)
                .limit(200)
                .collect(Collectors.toSet());
        if (pointIds.isEmpty()) return List.of();
        Set<Long> allowedPointIds = DataPermissionUtils.executeIgnore(() ->
                        knowledgePointMapper.selectBatchIds(pointIds)).stream()
                .filter(item -> Objects.equals(item.getSchoolId(), student.getSchoolId())
                        && Objects.equals(item.getGradeId(), student.getGradeId())
                        && Objects.equals(item.getStatus(), 0)
                        && (subjectId == null || Objects.equals(item.getSubjectId(), subjectId)))
                .map(EduKnowledgePointDO::getId)
                .collect(Collectors.toSet());
        if (allowedPointIds.isEmpty()) return List.of();
        Set<Long> candidateQuestionIds = knowledgeRelMapper.selectListByKnowledgePointIds(allowedPointIds)
                .stream()
                .map(EduQuestionKnowledgeRelDO::getQuestionId)
                .filter(Objects::nonNull)
                .filter(id -> !wrongQuestionIds.contains(id))
                .limit(2000)
                .collect(Collectors.toSet());
        if (candidateQuestionIds.isEmpty()) return List.of();
        List<EduQuestionBankDO> banks = allowedBanks(student, subjectId);
        if (banks.isEmpty()) return List.of();
        List<Long> bankIds = banks.stream().map(EduQuestionBankDO::getId).toList();
        List<EduQuestionDO> questions = questionMapper.selectList(
                new LambdaQueryWrapperX<EduQuestionDO>()
                        .in(EduQuestionDO::getBankId, bankIds)
                        .eq(EduQuestionDO::getSchoolId, student.getSchoolId())
                        .eq(EduQuestionDO::getGradeId, student.getGradeId())
                        .eqIfPresent(EduQuestionDO::getSubjectId, subjectId)
                        .eq(EduQuestionDO::getStatus, 0)
                        .eq(EduQuestionDO::getAuditStatus, 2)
                        .in(EduQuestionDO::getId, candidateQuestionIds)
                        .orderByAsc(EduQuestionDO::getId)
                        .last("LIMIT 20"));
        return toQuestionResp(questions, banks);
    }

    @Transactional(rollbackFor = Exception.class)
    public EduMobilePracticeSubmitRespVO submit(EduStudentDO student, EduMobilePracticeSubmitReqVO req) {
        EduQuestionDO question = questionMapper.selectById(req.getQuestionId());
        if (question == null
                || !Objects.equals(question.getSchoolId(), student.getSchoolId())
                || !Objects.equals(question.getGradeId(), student.getGradeId())
                || !Objects.equals(question.getStatus(), 0)
                || !Objects.equals(question.getAuditStatus(), 2)) {
            throw exception(DATA_SCOPE_DENIED);
        }
        EduQuestionBankDO bank = questionBankMapper.selectById(question.getBankId());
        if (bank == null
                || !Objects.equals(bank.getSchoolId(), student.getSchoolId())
                || !Objects.equals(bank.getGradeId(), student.getGradeId())
                || !Objects.equals(bank.getStatus(), 0)
                || Objects.equals(bank.getBankType(), 2)) {
            throw exception(DATA_SCOPE_DENIED);
        }
        if (question.getStem() == null || question.getStem().isBlank()) {
            throw exception(QUESTION_CONTENT_INVALID, "题目内容为空");
        }

        boolean objective = EduHomeworkService.isObjective(question.getQuestionType());
        Boolean correct = objective
                ? EduHomeworkService.isAnswerCorrect(question.getQuestionType(),
                        question.getAnswer(), req.getAnswerResult())
                : null;
        EduStudentPracticeAttemptDO attempt = new EduStudentPracticeAttemptDO()
                .setSchoolId(student.getSchoolId())
                .setStudentId(student.getId())
                .setQuestionId(question.getId())
                .setSubjectId(question.getSubjectId())
                .setGradeId(question.getGradeId())
                .setAnswerResult(req.getAnswerResult().trim())
                .setCorrectFlag(correct)
                .setAutoJudged(objective)
                .setDurationSeconds(Optional.ofNullable(req.getDurationSeconds()).orElse(0))
                .setAttemptTime(LocalDateTime.now());
        attemptMapper.insert(attempt);

        EduMobilePracticeSubmitRespVO result = new EduMobilePracticeSubmitRespVO();
        result.setAttemptId(attempt.getId());
        result.setQuestionId(question.getId());
        result.setCorrectFlag(correct);
        result.setAutoJudged(objective);
        result.setCorrectAnswer(question.getAnswer());
        result.setAnalysis(question.getAnalysis());
        return result;
    }

    private List<EduQuestionBankDO> allowedBanks(EduStudentDO student, Long subjectId) {
        if (student.getSchoolId() == null || student.getGradeId() == null) return List.of();
        return questionBankMapper.selectList(new LambdaQueryWrapperX<EduQuestionBankDO>()
                .eq(EduQuestionBankDO::getSchoolId, student.getSchoolId())
                .eq(EduQuestionBankDO::getGradeId, student.getGradeId())
                .eqIfPresent(EduQuestionBankDO::getSubjectId, subjectId)
                .eq(EduQuestionBankDO::getStatus, 0)
                .ne(EduQuestionBankDO::getBankType, 2)
                .orderByAsc(EduQuestionBankDO::getId));
    }

    private boolean isAllowedKnowledgePoint(EduStudentDO student, Long subjectId, Long knowledgePointId) {
        EduKnowledgePointDO point = DataPermissionUtils.executeIgnore(() ->
                knowledgePointMapper.selectById(knowledgePointId));
        return point != null
                && Objects.equals(point.getSchoolId(), student.getSchoolId())
                && Objects.equals(point.getGradeId(), student.getGradeId())
                && Objects.equals(point.getSubjectId(), subjectId)
                && Objects.equals(point.getStatus(), 0);
    }

    private EduMobilePracticeOptionRespVO.SubjectOption subjectOption(EduSubjectDO subject) {
        EduMobilePracticeOptionRespVO.SubjectOption option =
                new EduMobilePracticeOptionRespVO.SubjectOption();
        option.setId(subject.getId());
        option.setName(subject.getName());
        return option;
    }

    private List<EduMobilePracticeQuestionRespVO> toQuestionResp(List<EduQuestionDO> questions,
                                                                  List<EduQuestionBankDO> banks) {
        if (questions.isEmpty()) return List.of();
        Map<Long, String> bankNames = banks.stream().collect(Collectors.toMap(
                EduQuestionBankDO::getId, item -> Objects.toString(item.getName(), ""),
                (left, right) -> left));
        Set<Long> subjectIds = questions.stream().map(EduQuestionDO::getSubjectId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> subjectNames = subjectIds.isEmpty() ? Map.of()
                : DataPermissionUtils.executeIgnore(() -> subjectMapper.selectBatchIds(subjectIds)).stream()
                .collect(Collectors.toMap(EduSubjectDO::getId,
                        item -> Objects.toString(item.getName(), ""), (left, right) -> left));
        Map<Long, List<Long>> questionPoints = new HashMap<>();
        List<Long> questionIds = questions.stream().map(EduQuestionDO::getId).toList();
        knowledgeRelMapper.selectListByQuestionIds(questionIds).forEach(rel ->
                questionPoints.computeIfAbsent(rel.getQuestionId(), id -> new ArrayList<>())
                        .add(rel.getKnowledgePointId()));
        Set<Long> pointIds = questionPoints.values().stream().flatMap(List::stream)
                .collect(Collectors.toSet());
        Map<Long, String> pointNames = pointIds.isEmpty() ? Map.of()
                : DataPermissionUtils.executeIgnore(() -> knowledgePointMapper.selectBatchIds(pointIds)).stream()
                .collect(Collectors.toMap(EduKnowledgePointDO::getId,
                        item -> Objects.toString(item.getName(), ""), (left, right) -> left));
        return questions.stream().map(question -> {
            EduMobilePracticeQuestionRespVO item = new EduMobilePracticeQuestionRespVO();
            item.setId(question.getId());
            item.setBankId(question.getBankId());
            item.setBankName(bankNames.get(question.getBankId()));
            item.setSubjectId(question.getSubjectId());
            item.setSubjectName(subjectNames.get(question.getSubjectId()));
            item.setGradeId(question.getGradeId());
            item.setQuestionType(question.getQuestionType());
            item.setDifficultyLevel(question.getDifficultyLevel());
            item.setStem(question.getStem());
            item.setOptionsJson(question.getOptionsJson());
            item.setDefaultScore(question.getDefaultScore());
            item.setSourceName(question.getSourceName());
            item.setTags(question.getTags());
            item.setKnowledgePointNames(questionPoints.getOrDefault(question.getId(), List.of()).stream()
                    .map(pointNames::get).filter(Objects::nonNull).distinct().toList());
            return item;
        }).toList();
    }
}
