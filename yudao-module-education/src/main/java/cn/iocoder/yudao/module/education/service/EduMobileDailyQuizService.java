package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

/**
 * 移动端每日刷题：每个学生每天固定一组题目，开始时随机选题并冻结快照。
 *
 * <p>组题优先从本人错题知识点召回同类题，再按学科轮转从已审核发布的公共题库随机补齐；
 * 选择“智能出题”时会尝试联网生成一道题，模型不可用或结果不合法时自动回退到题库。</p>
 */
@Service
@Slf4j
public class EduMobileDailyQuizService {

    private static final int QUESTION_COUNT = 5;
    private static final int MAX_WRONG_FOCUS_QUESTIONS = 2;
    private static final int STREAK_LOOKBACK_LIMIT = 60;
    private static final int POOL_LIMIT = 600;
    private static final int RECENT_QUESTION_DAYS = 7;

    @Resource private EduDailyQuizMapper quizMapper;
    @Resource private EduDailyQuizItemMapper itemMapper;
    @Resource private EduQuestionBankMapper questionBankMapper;
    @Resource private EduQuestionMapper questionMapper;
    @Resource private EduQuestionKnowledgeRelMapper knowledgeRelMapper;
    @Resource private EduKnowledgePointMapper knowledgePointMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduGradeMapper gradeMapper;
    @Resource private EduWrongQuestionMapper wrongQuestionMapper;
    @Resource private EduStudentPracticeAttemptMapper practiceAttemptMapper;
    @Resource private TransactionTemplate transactionTemplate;
    @Resource private ObjectProvider<EduDailyQuizOnlineQuestionGenerator> onlineQuestionGeneratorProvider;

    /** 今日状态：未开始、进行中或已完成；未开始时不下发任何题目。 */
    public EduMobileDailyQuizRespVO getToday(EduStudentDO student) {
        LocalDate today = LocalDate.now();
        EduDailyQuizDO quiz = quizMapper.selectByStudentAndDate(student.getId(), today);
        return buildResponse(student, quiz, today);
    }

    /**
     * 开始今日挑战。已经存在今日任务时直接返回，重复点击或并发请求不会重新随机组题。
     */
    public EduMobileDailyQuizRespVO start(EduStudentDO student, Boolean online) {
        LocalDate today = LocalDate.now();
        EduDailyQuizDO existing = quizMapper.selectByStudentAndDate(student.getId(), today);
        if (existing != null) return buildResponse(student, existing, today);

        List<SelectedQuestion> selected = generateQuestions(student, Boolean.TRUE.equals(online));
        if (selected.isEmpty()) throw exception(DAILY_QUIZ_NO_QUESTIONS);

        List<EduDailyQuizItemDO> items = buildItemSnapshots(student, selected);
        try {
            EduDailyQuizDO quiz = transactionTemplate.execute(status ->
                    persistQuiz(student, today, items));
            return buildResponse(student, quiz, today);
        } catch (DuplicateKeyException ignored) {
            // 同一学生并发开始：以先落库的一组为准，不重复生成。
            EduDailyQuizDO raced = quizMapper.selectByStudentAndDate(student.getId(), today);
            if (raced == null) throw ignored;
            return buildResponse(student, raced, today);
        }
    }

    /**
     * 提交单题作答。每日刷题只使用客观题，提交即判分；重复提交同一题保持幂等。
     */
    public EduMobileDailyQuizAnswerRespVO answer(EduStudentDO student, EduMobileDailyQuizAnswerReqVO req) {
        LocalDate today = LocalDate.now();
        EduDailyQuizDO quiz = quizMapper.selectByStudentAndDate(student.getId(), today);
        if (quiz == null || !Objects.equals(quiz.getId(), req.getQuizId())
                || !Objects.equals(quiz.getSchoolId(), student.getSchoolId())) {
            throw exception(DAILY_QUIZ_NOT_EXISTS);
        }
        EduDailyQuizItemDO item = itemMapper.selectByQuizIdAndId(quiz.getId(), req.getItemId());
        if (item == null || !Objects.equals(item.getStudentId(), student.getId())
                || !Objects.equals(item.getSchoolId(), student.getSchoolId())) {
            throw exception(DAILY_QUIZ_NOT_EXISTS);
        }
        if (item.getAnsweredTime() != null) {
            return buildAnswerResponse(student, quiz, item, item.getId());
        }

        String answer = StrUtil.trim(req.getAnswer());
        if (StrUtil.isBlank(answer)) throw exception(DAILY_QUIZ_ANSWER_INVALID, "答案不能为空");
        Boolean correct = EduHomeworkService.isAnswerCorrect(
                item.getQuestionType(), item.getCorrectAnswer(), answer);
        boolean judgedCorrect = Boolean.TRUE.equals(correct);
        LocalDateTime answeredAt = LocalDateTime.now();
        int durationSeconds = Math.max(0, Optional.ofNullable(req.getDurationSeconds()).orElse(0));

        transactionTemplate.executeWithoutResult(status -> {
            // 只有抢到“未作答”状态的请求才累计任务计数，重复或并发提交不重复计分。
            boolean claimed = itemMapper.markAnsweredIfPending(item.getId(), answer, judgedCorrect,
                    answeredAt, durationSeconds) == 1;
            if (!claimed) return;
            quizMapper.incrementAnswered(quiz.getId(), judgedCorrect ? 1 : 0, answeredAt);
            recordPracticeAttempt(student, item, answer, judgedCorrect, answeredAt, durationSeconds);
            if (!judgedCorrect) syncWrongQuestion(student, quiz, item);
        });

        EduDailyQuizDO updated = quizMapper.selectById(quiz.getId());
        if (updated == null) updated = quiz;
        return buildAnswerResponse(student, updated, item, item.getId());
    }

    private List<SelectedQuestion> generateQuestions(EduStudentDO student, boolean online) {
        if (student.getSchoolId() == null || student.getGradeId() == null) return List.of();
        List<EduQuestionBankDO> banks = allowedBanks(student, null);
        if (banks.isEmpty()) return List.of();

        List<EduQuestionDO> pool = loadPublishedQuestionPool(student, banks);
        if (pool.isEmpty()) return List.of();

        Map<Long, EduSubjectDO> subjects = loadSubjects(student, pool);
        List<EduQuestionDO> usable = pool.stream()
                .filter(question -> subjects.containsKey(question.getSubjectId()))
                .toList();
        if (usable.isEmpty()) return List.of();

        // 最近 7 天练过的题尽量不再出现；题库不足 5 题时允许重复以保证今日有题可做。
        Set<Long> recentQuestionIds = loadRecentQuestionIds(student);
        List<EduQuestionDO> fresh = usable.stream()
                .filter(question -> !recentQuestionIds.contains(question.getId()))
                .toList();
        List<EduQuestionDO> sourcePool = fresh.size() >= QUESTION_COUNT ? fresh : usable;

        Set<Long> focusQuestionIds = loadFocusQuestionIds(student, sourcePool);
        List<EduQuestionDO> focusCandidates = sourcePool.stream()
                .filter(question -> focusQuestionIds.contains(question.getId()))
                .toList();

        List<SelectedQuestion> selected = new ArrayList<>();
        Set<Long> pickedIds = new HashSet<>();
        pickDiverse(focusCandidates, MAX_WRONG_FOCUS_QUESTIONS, pickedIds, selected,
                EduDailyQuizItemDO.SOURCE_WRONG_BOOK);

        int knowledgeTarget = online ? 2 : QUESTION_COUNT - selected.size();
        pickDiverse(sourcePool, knowledgeTarget, pickedIds, selected,
                EduDailyQuizItemDO.SOURCE_KNOWLEDGE);

        if (online && selected.size() < QUESTION_COUNT) {
            buildOnlineQuestion(student, subjects, selected).ifPresent(selected::add);
        }
        if (selected.size() < QUESTION_COUNT) {
            pickDiverse(sourcePool, QUESTION_COUNT - selected.size(), pickedIds, selected,
                    EduDailyQuizItemDO.SOURCE_KNOWLEDGE);
        }

        Collections.shuffle(selected, ThreadLocalRandom.current());
        return selected;
    }

    private Optional<SelectedQuestion> buildOnlineQuestion(EduStudentDO student,
                                                            Map<Long, EduSubjectDO> subjects,
                                                            List<SelectedQuestion> selected) {
        EduDailyQuizOnlineQuestionGenerator generator =
                onlineQuestionGeneratorProvider == null
                        ? null : onlineQuestionGeneratorProvider.getIfAvailable();
        if (generator == null) return Optional.empty();

        EduDailyQuizOnlineQuestionGenerator.OnlineContext context =
                new EduDailyQuizOnlineQuestionGenerator.OnlineContext();
        context.setGradeName(loadGradeName(student));
        context.setSubjects(subjects.values().stream().map(subject -> {
            EduDailyQuizOnlineQuestionGenerator.SubjectBrief brief =
                    new EduDailyQuizOnlineQuestionGenerator.SubjectBrief();
            brief.setId(subject.getId());
            brief.setName(subject.getName());
            return brief;
        }).toList());
        context.setAvoidStems(selected.stream().map(SelectedQuestion::getStem)
                .filter(StrUtil::isNotBlank).distinct().limit(10).toList());
        context.setFocusKnowledgePoints(loadFocusKnowledgePointNames(student));

        try {
            Optional<EduDailyQuizOnlineQuestionGenerator.OnlineQuestion> result =
                    generator.generate(context);
            if (result.isEmpty()) return Optional.empty();
            EduDailyQuizOnlineQuestionGenerator.OnlineQuestion question = result.get();
            if (!validOnlineQuestion(question, context.getAvoidStems())) return Optional.empty();
            EduSubjectDO subject = resolveSubject(question, subjects);
            if (subject == null) return Optional.empty();
            SelectedQuestion item = new SelectedQuestion();
            item.setSourceType(EduDailyQuizItemDO.SOURCE_ONLINE_AI);
            item.setQuestionId(null);
            item.setSubjectId(subject.getId());
            item.setSubjectName(subject.getName());
            item.setQuestionType(question.getQuestionType());
            item.setDifficultyLevel(question.getDifficultyLevel());
            item.setStem(StrUtil.trim(question.getStem()));
            item.setOptionsJson(question.getOptionsJson());
            item.setCorrectAnswer(StrUtil.trim(question.getAnswer()));
            item.setAnalysis(question.getAnalysis());
            item.setKnowledgePointNames(question.getKnowledgePointNames() == null
                    ? List.of() : question.getKnowledgePointNames());
            return Optional.of(item);
        } catch (RuntimeException ex) {
            // 联网出题是增强能力，失败不能阻塞今日任务，使用题库补位。
            log.warn("每日刷题智能出题失败，已降级为知识库题目：{}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private void pickDiverse(List<EduQuestionDO> candidates, int count, Set<Long> pickedIds,
                             List<SelectedQuestion> selected, int sourceType) {
        if (count <= 0 || candidates.isEmpty()) return;
        List<EduQuestionDO> shuffled = new ArrayList<>(candidates.stream()
                .filter(question -> !pickedIds.contains(question.getId()))
                .toList());
        Collections.shuffle(shuffled, ThreadLocalRandom.current());

        Map<Long, ArrayDeque<EduQuestionDO>> bySubject = new LinkedHashMap<>();
        for (EduQuestionDO question : shuffled) {
            Long key = question.getSubjectId() == null ? -1L : question.getSubjectId();
            bySubject.computeIfAbsent(key, ignored -> new ArrayDeque<>()).addLast(question);
        }
        List<Long> subjectOrder = new ArrayList<>(bySubject.keySet());
        Collections.shuffle(subjectOrder, ThreadLocalRandom.current());

        boolean progressed = true;
        int added = 0;
        while (added < count && progressed) {
            progressed = false;
            for (Long subjectId : subjectOrder) {
                if (added >= count) break;
                ArrayDeque<EduQuestionDO> queue = bySubject.get(subjectId);
                if (queue == null || queue.isEmpty()) continue;
                EduQuestionDO question = queue.pollFirst();
                if (question == null || !pickedIds.add(question.getId())) continue;
                selected.add(fromBankQuestion(question, sourceType));
                added++;
                progressed = true;
            }
        }
    }

    private SelectedQuestion fromBankQuestion(EduQuestionDO question, int sourceType) {
        SelectedQuestion item = new SelectedQuestion();
        item.setSourceType(sourceType);
        item.setQuestionId(question.getId());
        item.setSubjectId(question.getSubjectId());
        item.setQuestionType(question.getQuestionType());
        item.setDifficultyLevel(question.getDifficultyLevel());
        item.setStem(question.getStem());
        item.setOptionsJson(question.getOptionsJson());
        item.setCorrectAnswer(question.getAnswer());
        item.setAnalysis(question.getAnalysis());
        item.setKnowledgePointNames(List.of());
        return item;
    }

    private List<EduDailyQuizItemDO> buildItemSnapshots(EduStudentDO student,
                                                          List<SelectedQuestion> selected) {
        Map<Long, List<String>> questionPointNames = loadQuestionPointNames(
                selected.stream().map(SelectedQuestion::getQuestionId)
                        .filter(Objects::nonNull).toList());
        Map<Long, String> subjectNames = loadSubjectNames(selected);
        int seqNo = 1;
        List<EduDailyQuizItemDO> items = new ArrayList<>(selected.size());
        for (SelectedQuestion item : selected) {
            List<String> points = item.getKnowledgePointNames() == null ? List.of()
                    : item.getKnowledgePointNames();
            if (item.getQuestionId() != null) {
                points = questionPointNames.getOrDefault(item.getQuestionId(), List.of());
            }
            EduDailyQuizItemDO row = new EduDailyQuizItemDO()
                    .setSchoolId(student.getSchoolId())
                    .setStudentId(student.getId())
                    .setSeqNo(seqNo++)
                    .setSourceType(item.getSourceType())
                    .setQuestionId(item.getQuestionId())
                    .setSubjectId(item.getSubjectId())
                    .setSubjectName(subjectNames.getOrDefault(item.getSubjectId(),
                            item.getSubjectName()))
                    .setQuestionType(item.getQuestionType())
                    .setDifficultyLevel(item.getDifficultyLevel())
                    .setStem(item.getStem())
                    .setOptionsJson(item.getOptionsJson())
                    .setCorrectAnswer(item.getCorrectAnswer())
                    .setAnalysis(item.getAnalysis())
                    .setKnowledgePointNames(points.isEmpty() ? null
                            : JsonUtils.toJsonString(points))
                    .setDurationSeconds(0);
            items.add(row);
        }
        return items;
    }

    private EduDailyQuizDO persistQuiz(EduStudentDO student, LocalDate today,
                                        List<EduDailyQuizItemDO> items) {
        int aiCount = (int) items.stream()
                .filter(item -> Objects.equals(item.getSourceType(),
                        EduDailyQuizItemDO.SOURCE_ONLINE_AI)).count();
        EduDailyQuizDO quiz = new EduDailyQuizDO()
                .setSchoolId(student.getSchoolId())
                .setStudentId(student.getId())
                .setGradeId(student.getGradeId())
                .setQuizDate(today)
                .setQuestionCount(items.size())
                .setAnsweredCount(0)
                .setCorrectCount(0)
                .setAiQuestionCount(aiCount)
                .setStatus(0);
        quizMapper.insert(quiz);
        for (EduDailyQuizItemDO item : items) {
            item.setQuizId(quiz.getId());
            itemMapper.insert(item);
        }
        return quiz;
    }

    private void recordPracticeAttempt(EduStudentDO student, EduDailyQuizItemDO item, String answer,
                                       boolean correct, LocalDateTime answeredAt,
                                       Integer durationSeconds) {
        if (item.getQuestionId() == null) return;
        practiceAttemptMapper.insert(new EduStudentPracticeAttemptDO()
                .setSchoolId(student.getSchoolId())
                .setStudentId(student.getId())
                .setQuestionId(item.getQuestionId())
                .setSubjectId(item.getSubjectId())
                .setGradeId(student.getGradeId())
                .setAnswerResult(answer)
                .setCorrectFlag(correct)
                .setAutoJudged(true)
                .setDurationSeconds(Math.max(0, Optional.ofNullable(durationSeconds).orElse(0)))
                .setAttemptTime(answeredAt));
    }

    /** 答错时同步错题库，供后续每日组题继续针对薄弱知识点。 */
    private void syncWrongQuestion(EduStudentDO student, EduDailyQuizDO quiz,
                                   EduDailyQuizItemDO item) {
        if (item.getQuestionId() == null || item.getSubjectId() == null) return;
        Long tenantId = TenantContextHolder.getTenantId();
        if (tenantId == null) return;
        EduWrongQuestionDO wrong = DataPermissionUtils.executeIgnore(() ->
                wrongQuestionMapper.selectAggregateForUpdate(tenantId, student.getSchoolId(),
                        student.getId(), item.getQuestionId(), item.getSubjectId()));
        if (wrong != null) {
            if (!Objects.equals(wrong.getTenantId(), tenantId)
                    || !Objects.equals(wrong.getSchoolId(), student.getSchoolId())
                    || !Objects.equals(wrong.getStudentId(), student.getId())
                    || !Objects.equals(wrong.getQuestionId(), item.getQuestionId())
                    || !Objects.equals(wrong.getSubjectId(), item.getSubjectId())) {
                throw exception(DATA_SCOPE_DENIED);
            }
            int count = Optional.ofNullable(wrong.getWrongCount()).orElse(0) + 1;
            EduWrongQuestionDO update = new EduWrongQuestionDO()
                    .setId(wrong.getId())
                    .setSchoolId(student.getSchoolId())
                    .setStudentId(student.getId())
                    .setQuestionId(item.getQuestionId())
                    .setSubjectId(item.getSubjectId())
                    .setGradeId(student.getGradeId())
                    .setClassId(student.getClassId())
                    .setWrongCount(count)
                    .setLastWrongTime(LocalDateTime.now())
                    .setMasterStatus(0);
            if (DataPermissionUtils.executeIgnore(() -> wrongQuestionMapper.updateAggregate(
                    tenantId, update)) != 1) {
                throw exception(DATA_SCOPE_DENIED);
            }
            return;
        }
        wrongQuestionMapper.insert(new EduWrongQuestionDO()
                .setSchoolId(student.getSchoolId())
                .setStudentId(student.getId())
                .setQuestionId(item.getQuestionId())
                .setSubjectId(item.getSubjectId())
                .setGradeId(student.getGradeId())
                .setClassId(student.getClassId())
                .setSourceType(3)
                .setSourceId(quiz.getId())
                .setWrongCount(1)
                .setLastWrongTime(LocalDateTime.now())
                .setMasterStatus(0));
    }

    private EduMobileDailyQuizRespVO buildResponse(EduStudentDO student, EduDailyQuizDO quiz,
                                                      LocalDate today) {
        EduMobileDailyQuizRespVO response = new EduMobileDailyQuizRespVO();
        response.setQuizDate(today);
        response.setStreakDays(calculateStreakDays(student.getId(), today));
        response.setTotalCompletedDays(Math.toIntExact(Optional.ofNullable(
                quizMapper.selectCompletedCount(student.getId())).orElse(0L)));
        if (quiz == null) {
            response.setStatus(EduMobileDailyQuizRespVO.STATUS_NOT_STARTED);
            response.setQuestionCount(QUESTION_COUNT);
            response.setAnsweredCount(0);
            response.setCorrectCount(0);
            response.setAiQuestionCount(0);
            response.setItems(List.of());
            return response;
        }
        response.setQuizId(quiz.getId());
        response.setQuestionCount(quiz.getQuestionCount());
        response.setAnsweredCount(quiz.getAnsweredCount());
        response.setCorrectCount(quiz.getCorrectCount());
        response.setAiQuestionCount(quiz.getAiQuestionCount());
        response.setCompletedTime(quiz.getCompletedTime());
        response.setStatus(Objects.equals(quiz.getStatus(), 1)
                ? EduMobileDailyQuizRespVO.STATUS_COMPLETED
                : EduMobileDailyQuizRespVO.STATUS_IN_PROGRESS);
        response.setItems(itemMapper.selectByQuizId(quiz.getId()).stream()
                .map(this::toItemResponse).toList());
        return response;
    }

    private EduMobileDailyQuizAnswerRespVO buildAnswerResponse(EduStudentDO student,
                                                                 EduDailyQuizDO quiz,
                                                                 EduDailyQuizItemDO answeredItem,
                                                                 Long currentItemId) {
        List<EduDailyQuizItemDO> items = itemMapper.selectByQuizId(quiz.getId());
        EduDailyQuizItemDO current = items.stream()
                .filter(item -> Objects.equals(item.getId(), currentItemId))
                .findFirst().orElse(answeredItem);
        EduMobileDailyQuizAnswerRespVO response = new EduMobileDailyQuizAnswerRespVO();
        response.setItemId(current.getId());
        response.setCorrectFlag(current.getCorrectFlag());
        response.setAutoJudged(true);
        response.setCorrectAnswer(current.getCorrectAnswer());
        response.setAnalysis(current.getAnalysis());
        response.setAnsweredCount(quiz.getAnsweredCount());
        response.setCorrectCount(quiz.getCorrectCount());
        response.setQuestionCount(quiz.getQuestionCount());
        boolean completed = Objects.equals(quiz.getStatus(), 1);
        response.setCompleted(completed);
        LocalDate today = LocalDate.now();
        response.setStreakDays(calculateStreakDays(student.getId(), today));
        response.setTotalCompletedDays(Math.toIntExact(Optional.ofNullable(
                quizMapper.selectCompletedCount(student.getId())).orElse(0L)));
        response.setNextItemId(items.stream()
                .filter(item -> item.getAnsweredTime() == null)
                .filter(item -> item.getSeqNo() != null
                        && current.getSeqNo() != null
                        && item.getSeqNo() > current.getSeqNo())
                .map(EduDailyQuizItemDO::getId)
                .findFirst()
                .orElseGet(() -> items.stream()
                        .filter(item -> item.getAnsweredTime() == null)
                        .map(EduDailyQuizItemDO::getId)
                        .findFirst().orElse(null)));
        return response;
    }

    private EduMobileDailyQuizRespVO.Item toItemResponse(EduDailyQuizItemDO item) {
        EduMobileDailyQuizRespVO.Item result = new EduMobileDailyQuizRespVO.Item();
        result.setItemId(item.getId());
        result.setSeqNo(item.getSeqNo());
        result.setSourceType(item.getSourceType());
        result.setSourceLabel(sourceLabel(item.getSourceType()));
        result.setQuestionId(item.getQuestionId());
        result.setSubjectId(item.getSubjectId());
        result.setSubjectName(item.getSubjectName());
        result.setQuestionType(item.getQuestionType());
        result.setQuestionTypeLabel(questionTypeLabel(item.getQuestionType()));
        result.setDifficultyLevel(item.getDifficultyLevel());
        result.setStem(item.getStem());
        result.setOptionsJson(item.getOptionsJson());
        result.setKnowledgePointNames(parseStringList(item.getKnowledgePointNames()));
        boolean answered = item.getAnsweredTime() != null;
        result.setAnswered(answered);
        result.setStudentAnswer(answered ? item.getStudentAnswer() : null);
        result.setCorrectFlag(answered ? item.getCorrectFlag() : null);
        result.setCorrectAnswer(answered ? item.getCorrectAnswer() : null);
        result.setAnalysis(answered ? item.getAnalysis() : null);
        return result;
    }

    private int calculateStreakDays(Long studentId, LocalDate today) {
        List<EduDailyQuizDO> completed = quizMapper.selectCompletedBeforeOrOn(
                studentId, today, STREAK_LOOKBACK_LIMIT);
        boolean todayCompleted = completed.stream()
                .anyMatch(quiz -> quiz.getQuizDate() != null && quiz.getQuizDate().equals(today));
        // 今天尚未完成时，连续天数按昨天为止计算，避免打开页面就显示中断。
        LocalDate cursor = todayCompleted ? today : today.minusDays(1);
        int streak = 0;
        for (EduDailyQuizDO quiz : completed) {
            LocalDate date = quiz.getQuizDate();
            if (date == null) continue;
            if (date.equals(cursor)) {
                streak++;
                cursor = cursor.minusDays(1);
            } else if (date.isBefore(cursor)) {
                break;
            }
        }
        return streak;
    }

    private List<EduQuestionBankDO> allowedBanks(EduStudentDO student, Long subjectId) {
        return questionBankMapper.selectList(new LambdaQueryWrapperX<EduQuestionBankDO>()
                .eq(EduQuestionBankDO::getSchoolId, student.getSchoolId())
                .eq(EduQuestionBankDO::getGradeId, student.getGradeId())
                .eqIfPresent(EduQuestionBankDO::getSubjectId, subjectId)
                .eq(EduQuestionBankDO::getStatus, 0)
                .ne(EduQuestionBankDO::getBankType, 2)
                .orderByAsc(EduQuestionBankDO::getId));
    }

    private List<EduQuestionDO> loadPublishedQuestionPool(EduStudentDO student,
                                                           List<EduQuestionBankDO> banks) {
        List<Long> bankIds = banks.stream().map(EduQuestionBankDO::getId).toList();
        return questionMapper.selectList(new LambdaQueryWrapperX<EduQuestionDO>()
                        .in(EduQuestionDO::getBankId, bankIds)
                        .eq(EduQuestionDO::getSchoolId, student.getSchoolId())
                        .eq(EduQuestionDO::getGradeId, student.getGradeId())
                        .eq(EduQuestionDO::getStatus, 0)
                        .eq(EduQuestionDO::getAuditStatus, 2)
                        .in(EduQuestionDO::getQuestionType, List.of(1, 2, 3))
                        .orderByAsc(EduQuestionDO::getId)
                        .last("LIMIT " + POOL_LIMIT)).stream()
                .filter(this::validBankQuestion)
                .toList();
    }

    private boolean validBankQuestion(EduQuestionDO question) {
        if (question.getQuestionType() == null || question.getQuestionType() < 1
                || question.getQuestionType() > 3) return false;
        if (StrUtil.isBlank(question.getStem()) || StrUtil.isBlank(question.getAnswer())) return false;
        if (question.getQuestionType() <= 2 && StrUtil.isBlank(question.getOptionsJson())) return false;
        return question.getStem().length() <= 2000 && question.getAnswer().length() <= 500;
    }

    private Map<Long, EduSubjectDO> loadSubjects(EduStudentDO student,
                                                  List<EduQuestionDO> questions) {
        Set<Long> subjectIds = questions.stream().map(EduQuestionDO::getSubjectId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (subjectIds.isEmpty()) return Map.of();
        return DataPermissionUtils.executeIgnore(() -> subjectMapper.selectBatchIds(subjectIds)).stream()
                .filter(subject -> Objects.equals(subject.getSchoolId(), student.getSchoolId())
                        && Objects.equals(subject.getStatus(), 0))
                .collect(Collectors.toMap(EduSubjectDO::getId, subject -> subject,
                        (left, right) -> left));
    }

    private Set<Long> loadRecentQuestionIds(EduStudentDO student) {
        LocalDateTime since = LocalDateTime.now().minusDays(RECENT_QUESTION_DAYS);
        return practiceAttemptMapper.selectList(new LambdaQueryWrapperX<EduStudentPracticeAttemptDO>()
                        .eq(EduStudentPracticeAttemptDO::getStudentId, student.getId())
                        .ge(EduStudentPracticeAttemptDO::getAttemptTime, since)
                        .orderByDesc(EduStudentPracticeAttemptDO::getAttemptTime)
                        .last("LIMIT 300")).stream()
                .map(EduStudentPracticeAttemptDO::getQuestionId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private Set<Long> loadFocusQuestionIds(EduStudentDO student, List<EduQuestionDO> pool) {
        List<EduWrongQuestionDO> wrongs = DataPermissionUtils.executeIgnore(() ->
                wrongQuestionMapper.selectList(new LambdaQueryWrapperX<EduWrongQuestionDO>()
                        .eq(EduWrongQuestionDO::getSchoolId, student.getSchoolId())
                        .eq(EduWrongQuestionDO::getStudentId, student.getId())
                        .orderByDesc(EduWrongQuestionDO::getWrongCount)
                        .orderByDesc(EduWrongQuestionDO::getLastWrongTime)
                        .last("LIMIT 20")));
        Set<Long> wrongQuestionIds = wrongs.stream().map(EduWrongQuestionDO::getQuestionId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (wrongQuestionIds.isEmpty()) return Set.of();
        Set<Long> knowledgePointIds = knowledgeRelMapper
                .selectListByQuestionIds(wrongQuestionIds).stream()
                .map(EduQuestionKnowledgeRelDO::getKnowledgePointId)
                .filter(Objects::nonNull).limit(200).collect(Collectors.toSet());
        if (knowledgePointIds.isEmpty()) return Set.of();
        Set<Long> poolIds = pool.stream().map(EduQuestionDO::getId)
                .collect(Collectors.toSet());
        return knowledgeRelMapper.selectListByKnowledgePointIds(knowledgePointIds).stream()
                .map(EduQuestionKnowledgeRelDO::getQuestionId)
                .filter(Objects::nonNull)
                .filter(poolIds::contains)
                .filter(id -> !wrongQuestionIds.contains(id))
                .limit(2000).collect(Collectors.toSet());
    }

    private List<String> loadFocusKnowledgePointNames(EduStudentDO student) {
        Set<Long> wrongQuestionIds = DataPermissionUtils.executeIgnore(() ->
                        wrongQuestionMapper.selectList(new LambdaQueryWrapperX<EduWrongQuestionDO>()
                                .eq(EduWrongQuestionDO::getSchoolId, student.getSchoolId())
                                .eq(EduWrongQuestionDO::getStudentId, student.getId())
                                .orderByDesc(EduWrongQuestionDO::getWrongCount)
                                .last("LIMIT 10"))).stream()
                .map(EduWrongQuestionDO::getQuestionId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (wrongQuestionIds.isEmpty()) return List.of();
        Set<Long> pointIds = knowledgeRelMapper.selectListByQuestionIds(wrongQuestionIds).stream()
                .map(EduQuestionKnowledgeRelDO::getKnowledgePointId)
                .filter(Objects::nonNull).limit(50).collect(Collectors.toSet());
        if (pointIds.isEmpty()) return List.of();
        return DataPermissionUtils.executeIgnore(() -> knowledgePointMapper.selectBatchIds(pointIds))
                .stream()
                .filter(point -> Objects.equals(point.getSchoolId(), student.getSchoolId())
                        && Objects.equals(point.getGradeId(), student.getGradeId())
                        && Objects.equals(point.getStatus(), 0))
                .map(EduKnowledgePointDO::getName)
                .filter(StrUtil::isNotBlank).distinct().limit(8).toList();
    }

    private Map<Long, List<String>> loadQuestionPointNames(List<Long> questionIds) {
        if (questionIds.isEmpty()) return Map.of();
        Map<Long, List<Long>> relations = new HashMap<>();
        knowledgeRelMapper.selectListByQuestionIds(questionIds).forEach(rel ->
                relations.computeIfAbsent(rel.getQuestionId(), ignored -> new ArrayList<>())
                        .add(rel.getKnowledgePointId()));
        Set<Long> pointIds = relations.values().stream().flatMap(List::stream)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> names = pointIds.isEmpty() ? Map.of()
                : DataPermissionUtils.executeIgnore(() -> knowledgePointMapper.selectBatchIds(pointIds))
                .stream().collect(Collectors.toMap(EduKnowledgePointDO::getId,
                        point -> Objects.toString(point.getName(), ""), (left, right) -> left));
        Map<Long, List<String>> result = new HashMap<>();
        relations.forEach((questionId, ids) -> result.put(questionId, ids.stream()
                .map(names::get).filter(StrUtil::isNotBlank).distinct().toList()));
        return result;
    }

    private Map<Long, String> loadSubjectNames(List<SelectedQuestion> selected) {
        Set<Long> subjectIds = selected.stream().map(SelectedQuestion::getSubjectId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (subjectIds.isEmpty()) return Map.of();
        return DataPermissionUtils.executeIgnore(() -> subjectMapper.selectBatchIds(subjectIds))
                .stream().collect(Collectors.toMap(EduSubjectDO::getId,
                        subject -> Objects.toString(subject.getName(), ""), (left, right) -> left));
    }

    private String loadGradeName(EduStudentDO student) {
        if (student.getGradeId() == null) return "当前年级";
        EduGradeDO grade = DataPermissionUtils.executeIgnore(() ->
                gradeMapper.selectById(student.getGradeId()));
        return grade == null || StrUtil.isBlank(grade.getName()) ? "当前年级" : grade.getName();
    }

    private EduSubjectDO resolveSubject(EduDailyQuizOnlineQuestionGenerator.OnlineQuestion question,
                                        Map<Long, EduSubjectDO> subjects) {
        if (question.getSubjectId() != null && subjects.containsKey(question.getSubjectId())) {
            return subjects.get(question.getSubjectId());
        }
        if (StrUtil.isBlank(question.getSubjectName())) return null;
        return subjects.values().stream()
                .filter(subject -> StrUtil.equalsIgnoreCase(subject.getName(),
                        StrUtil.trim(question.getSubjectName())))
                .findFirst().orElse(null);
    }

    private boolean validOnlineQuestion(EduDailyQuizOnlineQuestionGenerator.OnlineQuestion question,
                                         List<String> avoidStems) {
        if (question == null || question.getQuestionType() == null
                || question.getQuestionType() < 1 || question.getQuestionType() > 3) return false;
        if (StrUtil.isBlank(question.getStem()) || StrUtil.isBlank(question.getAnswer())) return false;
        String stem = StrUtil.trim(question.getStem());
        if (stem.length() < 5 || stem.length() > 2000) return false;
        if (avoidStems != null && avoidStems.stream()
                .filter(StrUtil::isNotBlank)
                .anyMatch(existing -> StrUtil.equalsIgnoreCase(StrUtil.trim(existing), stem))) {
            return false;
        }
        if (question.getQuestionType() <= 2) {
            if (StrUtil.isBlank(question.getOptionsJson())) return false;
            try {
                List<Map> options = JsonUtils.parseArray(question.getOptionsJson(), Map.class);
                if (options.size() < 2) return false;
                boolean answerMatches = options.stream().anyMatch(option ->
                        option.get("key") != null && StrUtil.equalsIgnoreCase(
                                StrUtil.trim(question.getAnswer()), StrUtil.trim(option.get("key").toString())));
                if (question.getQuestionType() == 1 && !answerMatches) return false;
            } catch (RuntimeException ignored) {
                return false;
            }
        } else {
            String answer = StrUtil.trim(question.getAnswer()).toLowerCase(Locale.ROOT);
            if (!"true".equals(answer) && !"false".equals(answer)
                    && !"正确".equals(answer) && !"错误".equals(answer)) return false;
        }
        return question.getAnswer().length() <= 500;
    }

    private List<String> parseStringList(String value) {
        if (StrUtil.isBlank(value)) return List.of();
        try {
            return JsonUtils.parseArray(value, String.class);
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private String sourceLabel(Integer sourceType) {
        if (sourceType == null) return "知识库";
        return switch (sourceType) {
            case EduDailyQuizItemDO.SOURCE_WRONG_BOOK -> "错题巩固";
            case EduDailyQuizItemDO.SOURCE_ONLINE_AI -> "智能出题";
            default -> "知识库";
        };
    }

    private String questionTypeLabel(Integer questionType) {
        if (questionType == null) return "题目";
        return switch (questionType) {
            case 1 -> "单选题";
            case 2 -> "多选题";
            case 3 -> "判断题";
            default -> "题目";
        };
    }

    /** 组题过程中的临时对象，落库前才转换为题目快照。 */
    @lombok.Data
    private static class SelectedQuestion {
        private Integer sourceType;
        private Long questionId;
        private Long subjectId;
        private String subjectName;
        private Integer questionType;
        private Integer difficultyLevel;
        private String stem;
        private String optionsJson;
        private String correctAnswer;
        private String analysis;
        private List<String> knowledgePointNames;
    }
}
