package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.DigestUtil;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.homework.*;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.*;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.infra.dal.dataobject.file.FileDO;
import cn.iocoder.yudao.module.infra.service.file.FileService;
import cn.iocoder.yudao.module.system.dal.dataobject.tenant.TenantDO;
import cn.iocoder.yudao.module.system.service.tenant.TenantService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

@Service
@Slf4j
public class EduHomeworkService {
    @Resource private EduHomeworkMapper homeworkMapper;
    @Resource private EduHomeworkTargetMapper targetMapper;
    @Resource private EduHomeworkAttachmentMapper attachmentMapper;
    @Resource private EduHomeworkSubmissionMapper submissionMapper;
    @Resource private EduHomeworkSubmissionAttachmentMapper submissionAttachmentMapper;
    @Resource private EduHomeworkQuestionMapper homeworkQuestionMapper;
    @Resource private EduHomeworkQuestionRecordMapper questionRecordMapper;
    @Resource private EduQuestionBankService questionBankService;
    @Resource private EduWrongQuestionMapper wrongQuestionMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduStudentGuardianMapper studentGuardianMapper;
    @Resource private EduGuardianMapper guardianMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduTeacherMapper teacherMapper;
    @Resource private EduClassMapper classMapper;
    @Resource private EduGradeMapper gradeMapper;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduMobileIdentityService identityService;
    @Resource private EduMobileMessageService messageService;
    @Resource private EduManagementService managementService;
    @Resource private FileService fileService;
    @Resource private TenantService tenantService;

    public List<EduMobileHomeworkRespVO> getMyHomeworkList(Integer status) {
        EduStudentDO student = identityService.requireStudent();
        return listForStudent(student, status);
    }

    public List<EduMobileHomeworkRespVO> getChildHomeworkList(Long studentId, Integer status) {
        return listForStudent(identityService.requireGuardianChild(studentId), status);
    }

    public List<EduMobileHomeworkRespVO> getTeacherHomeworkList(Integer status) {
        EduTeacherDO teacher = identityService.requireTeacher();
        return homeworkMapper.selectListByOwner(identityService.currentUserId()).stream()
                .filter(this::hasCurrentTeachingScope)
                .filter(item -> status == null || Objects.equals(item.getStatus(), status))
                .map(item -> toResp(item, null, true)).toList();
    }

    private List<EduMobileHomeworkRespVO> listForStudent(EduStudentDO student, Integer status) {
        List<EduHomeworkTargetDO> targets = targetMapper.selectByClassIds(List.of(student.getClassId()));
        List<Long> ids = targets.stream().map(EduHomeworkTargetDO::getHomeworkId).distinct().toList();
        List<EduHomeworkDO> list = homeworkMapper.selectPublishedByIds(ids);
        Map<Long, EduHomeworkSubmissionDO> submissions = submissionMapper
                .selectByHomeworkIdsAndStudent(ids, student.getId()).stream()
                .collect(Collectors.toMap(EduHomeworkSubmissionDO::getHomeworkId, Function.identity()));
        return list.stream().filter(item -> matchesStudentStatus(item, submissions.get(item.getId()), status))
                .map(item -> toResp(item, submissions.get(item.getId()), false)).toList();
    }

    private boolean matchesStudentStatus(EduHomeworkDO homework, EduHomeworkSubmissionDO submission, Integer status) {
        if (status == null) return true;
        if (status == 0) return submission == null && homework.getDeadline().isAfter(LocalDateTime.now());
        if (status == 1) return submission != null && !Objects.equals(submission.getStatus(), 2);
        if (status == 2) return submission != null && Objects.equals(submission.getStatus(), 2);
        if (status == 3) return submission == null && homework.getDeadline().isBefore(LocalDateTime.now());
        return false;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long save(EduMobileHomeworkSaveReqVO req) {
        Long userId = identityService.currentUserId();
        EduTeacherDO teacher = teacherMapper.selectByUserId(userId);
        boolean allSchool = dataScopeService.resolveCurrent().isAllSchool();
        if (teacher == null && !allSchool) throw exception(MOBILE_IDENTITY_REQUIRED);
        List<Long> classIds = req.getClassIds().stream().filter(Objects::nonNull).distinct().toList();
        if (!allSchool) classIds.forEach(classId -> identityService.requireTeacherScope(classId, req.getSubjectId()));
        EduHomeworkDO value;
        if (req.getId() == null) {
            value = new EduHomeworkDO();
            value.setSchoolId(managementService.getCurrentSchoolId());
            value.setTeacherId(teacher == null ? 0L : teacher.getId());
            value.setOwnerUserId(userId);
            value.setStatus(0);
        } else {
            value = requireManageable(req.getId());
            if (!Objects.equals(value.getStatus(), 0)) throw exception(HOMEWORK_STATE_INVALID);
        }
        value.setSemesterId(req.getSemesterId());
        value.setSubjectId(req.getSubjectId());
        value.setTitle(req.getTitle().trim());
        value.setContent(req.getContent().trim());
        value.setDeadline(req.getDeadline());
        value.setAllowLate(req.getAllowLate());
        value.setFullScore(req.getFullScore() == null ? new BigDecimal("100") : req.getFullScore());
        value.setScheduledPublishTime(req.getScheduledPublishTime());
        if (value.getId() == null) homeworkMapper.insert(value); else homeworkMapper.updateById(value);
        replaceTargets(value.getId(), classIds);
        replaceAttachments(value.getId(), req.getAttachments());
        replaceQuestions(value, req.getQuestions());
        return value.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void publish(Long id) {
        publishHomework(requireManageable(id));
    }

    private void publishHomework(EduHomeworkDO value) {
        if (!Objects.equals(value.getStatus(), 0)) throw exception(HOMEWORK_STATE_INVALID);
        validateQuestionsForPublish(value);
        value.setStatus(1);
        value.setPublishTime(LocalDateTime.now());
        homeworkMapper.updateById(value);
        sendPublishedMessage(value);
    }

    private void sendPublishedMessage(EduHomeworkDO value) {
        List<Long> classIds = targetMapper.selectByHomeworkId(value.getId()).stream()
                .map(EduHomeworkTargetDO::getClassId).filter(Objects::nonNull).toList();
        messageService.send(resolveClassUsers(classIds), "HOMEWORK_PUBLISHED", "HOMEWORK", value.getId(),
                "新作业：" + value.getTitle(), "请在 " + value.getDeadline() + " 前完成");
    }

    /** 到点自动发布草稿；条件更新保证多节点只有一个节点成功并发送通知。 */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void publishDueScheduledHomeworks() {
        for (TenantDO tenant : tenantService.getTenantListByStatus(0)) {
            if (tenant.getId() == null) continue;
            try {
                TenantUtils.execute(tenant.getId(), this::publishDueScheduledForCurrentTenant);
            } catch (RuntimeException ex) {
                log.error("[publishDueScheduledHomeworks][租户 {} 自动发布失败]", tenant.getId(), ex);
            }
        }
    }

    private void publishDueScheduledForCurrentTenant() {
        LocalDateTime now = LocalDateTime.now();
        for (EduHomeworkDO value : homeworkMapper.selectDueScheduled(now, 20)) {
            if (homeworkMapper.updateToPublished(value.getId(), now) == 1) {
                sendPublishedMessage(value);
            }
        }
    }

    public void close(Long id) {
        EduHomeworkDO value = requireManageable(id);
        if (!Objects.equals(value.getStatus(), 1)) throw exception(HOMEWORK_STATE_INVALID);
        value.setStatus(2);
        homeworkMapper.updateById(value);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long submit(EduMobileHomeworkSubmitReqVO req) {
        EduStudentDO student = identityService.requireStudent();
        EduHomeworkDO homework = requireStudentReadable(req.getHomeworkId(), student);
        LocalDateTime now = LocalDateTime.now();
        boolean late = homework.getDeadline().isBefore(now);
        if (!Objects.equals(homework.getStatus(), 1) || (late && !Boolean.TRUE.equals(homework.getAllowLate()))) {
            throw exception(HOMEWORK_SUBMIT_DENIED);
        }
        EduHomeworkSubmissionDO value = submissionMapper.selectByHomeworkAndStudent(homework.getId(), student.getId());
        if (value == null) {
            value = new EduHomeworkSubmissionDO();
            value.setHomeworkId(homework.getId());
            value.setStudentId(student.getId());
        }
        value.setContent(req.getContent());
        value.setStatus(1);
        value.setSubmitTime(now);
        value.setLateFlag(late);
        value.setScore(null);
        value.setTeacherComment(null);
        value.setGradedByUserId(null);
        value.setGradedTime(null);
        if (value.getId() == null) submissionMapper.insert(value); else submissionMapper.updateById(value);
        replaceSubmissionAttachments(value.getId(), req.getAttachments());
        List<EduHomeworkQuestionDO> questions = homeworkQuestionMapper.selectListByHomeworkId(homework.getId());
        if (!questions.isEmpty()) {
            autoGradeQuestions(homework, student, value, questions, req.getAnswers());
        }
        return value.getId();
    }

    /** 客观题按冻结答案自动判分；全部为客观题时直接完成批改并通知学生与家长。 */
    private void autoGradeQuestions(EduHomeworkDO homework, EduStudentDO student,
                                    EduHomeworkSubmissionDO submission,
                                    List<EduHomeworkQuestionDO> questions,
                                    List<EduMobileHomeworkSubmitReqVO.Answer> answers) {
        Map<Long, String> answerMap = new HashMap<>();
        if (answers != null) {
            answers.stream().filter(Objects::nonNull)
                    .filter(item -> item.homeworkQuestionId() != null)
                    .forEach(item -> answerMap.put(item.homeworkQuestionId(), StrUtil.trimToNull(item.answer())));
        }
        Map<Long, EduHomeworkQuestionRecordDO> previous = questionRecordMapper
                .selectListBySubmissionId(submission.getId()).stream()
                .collect(Collectors.toMap(EduHomeworkQuestionRecordDO::getHomeworkQuestionId,
                        Function.identity(), (left, right) -> right));
        boolean allObjective = true;
        BigDecimal total = BigDecimal.ZERO;
        List<EduHomeworkQuestionRecordDO> wrongAnswers = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (EduHomeworkQuestionDO question : questions) {
            fillQuestionSnapshot(question);
            allObjective &= isObjective(question.getQuestionType());
            EduHomeworkQuestionRecordDO record = previous.get(question.getId());
            if (record == null) {
                record = new EduHomeworkQuestionRecordDO();
                record.setSchoolId(homework.getSchoolId());
                record.setHomeworkId(homework.getId());
                record.setSubmissionId(submission.getId());
                record.setHomeworkQuestionId(question.getId());
                record.setQuestionId(question.getQuestionId());
                record.setStudentId(student.getId());
            }
            String studentAnswer = answerMap.get(question.getId());
            record.setStudentAnswer(studentAnswer);
            record.setCorrectAnswer(question.getAnswer());
            record.setFullScore(question.getScore());
            if (isObjective(question.getQuestionType())) {
                boolean correct = studentAnswer != null
                        && isAnswerCorrect(question.getQuestionType(), question.getAnswer(), studentAnswer);
                record.setCorrectFlag(correct);
                record.setScore(correct ? question.getScore() : BigDecimal.ZERO);
                record.setReviewStatus(1);
                record.setGradedTime(now);
                total = total.add(record.getScore());
                if (!correct && studentAnswer != null) wrongAnswers.add(record);
            } else {
                // 主观题重新提交后需要教师重新评分。
                record.setCorrectFlag(null);
                record.setScore(null);
                record.setReviewStatus(0);
                record.setGradedTime(null);
            }
            if (record.getId() == null) questionRecordMapper.insert(record);
            else questionRecordMapper.updateById(record);
        }
        if (allObjective) {
            submission.setStatus(2);
            submission.setScore(total);
            submission.setGradedByUserId(null);
            submission.setGradedTime(now);
            submissionMapper.updateById(submission);
            messageService.send(resolveStudentUsers(student), "HOMEWORK_GRADED", "HOMEWORK", homework.getId(),
                    "作业已批改：" + homework.getTitle(),
                    "客观题已自动判分，得分 " + total.stripTrailingZeros().toPlainString() + " 分");
        }
        syncWrongQuestions(homework, student, wrongAnswers, previous);
    }

    /** 错题本按学生+题目累计；重复提交同一错误不重复计数。 */
    private void syncWrongQuestions(EduHomeworkDO homework, EduStudentDO student,
                                    List<EduHomeworkQuestionRecordDO> records,
                                    Map<Long, EduHomeworkQuestionRecordDO> previous) {
        if (records.isEmpty()) return;
        Long tenantId = TenantContextHolder.getTenantId();
        if (tenantId == null || !Objects.equals(tenantId, homework.getTenantId())) return;
        for (EduHomeworkQuestionRecordDO record : records) {
            EduWrongQuestionDO wrong = DataPermissionUtils.executeIgnore(() -> wrongQuestionMapper.selectAggregateForUpdate(
                    tenantId, homework.getSchoolId(), student.getId(), record.getQuestionId(), homework.getSubjectId()));
            if (wrong == null) {
                wrongQuestionMapper.insert(new EduWrongQuestionDO().setSchoolId(homework.getSchoolId())
                        .setStudentId(student.getId()).setQuestionId(record.getQuestionId())
                        .setSubjectId(homework.getSubjectId()).setGradeId(student.getGradeId())
                        .setClassId(student.getClassId()).setSourceType(2).setSourceId(homework.getId())
                        .setWrongCount(1).setLastWrongTime(LocalDateTime.now()).setMasterStatus(0));
                continue;
            }
            EduHomeworkQuestionRecordDO old = previous.get(record.getHomeworkQuestionId());
            int increment = old == null || Boolean.TRUE.equals(old.getCorrectFlag()) ? 1 : 0;
            int count = wrong.getWrongCount() == null ? 1 : Math.addExact(wrong.getWrongCount(), increment);
            updateWrongAggregate(tenantId, homework, student, record, wrong,
                    increment > 0 ? count : null, increment > 0 ? LocalDateTime.now() : null,
                    increment > 0 ? 0 : null);
        }
    }

    private void updateWrongAggregate(Long tenantId, EduHomeworkDO homework, EduStudentDO student,
                                      EduHomeworkQuestionRecordDO record, EduWrongQuestionDO wrong,
                                      Integer count, LocalDateTime time, Integer progress) {
        EduWrongQuestionDO update = new EduWrongQuestionDO().setId(wrong.getId())
                .setSchoolId(homework.getSchoolId()).setStudentId(student.getId())
                .setQuestionId(record.getQuestionId()).setSubjectId(homework.getSubjectId())
                .setGradeId(student.getGradeId()).setClassId(student.getClassId())
                .setWrongCount(count).setLastWrongTime(time).setMasterStatus(progress);
        if (DataPermissionUtils.executeIgnore(() -> wrongQuestionMapper.updateAggregate(tenantId, update)) != 1) {
            throw exception(HOMEWORK_QUESTION_INVALID, "错题本同步失败，请重试");
        }
    }

    public List<EduMobileHomeworkSubmissionRespVO> getSubmissions(Long homeworkId) {
        requireManageable(homeworkId);
        List<Long> classIds = targetMapper.selectByHomeworkId(homeworkId).stream()
                .map(EduHomeworkTargetDO::getClassId).filter(Objects::nonNull).distinct().toList();
        // 作业已通过所有者校验，目标班级也在保存时通过任教关系校验。这里按精确 ID 补齐完整名单，
        // 让教师能看到未提交学生；DataPermission ignore 不会绕过租户隔离。
        List<EduStudentDO> students = classIds.isEmpty() ? List.of()
                : DataPermissionUtils.executeIgnore(() -> studentMapper.selectListByClassIds(classIds));
        List<EduHomeworkSubmissionDO> submissions = submissionMapper.selectByHomeworkId(homeworkId);
        Map<Long, EduHomeworkSubmissionDO> submissionMap = submissions.stream()
                .collect(Collectors.toMap(EduHomeworkSubmissionDO::getStudentId, Function.identity(), (left, right) -> right));

        // 学生调班后保留其历史提交，不因当前班级名单变化而丢失批改记录。
        Set<Long> rosterStudentIds = students.stream().map(EduStudentDO::getId).collect(Collectors.toSet());
        List<Long> historicalStudentIds = submissions.stream().map(EduHomeworkSubmissionDO::getStudentId)
                .filter(Objects::nonNull).filter(id -> !rosterStudentIds.contains(id)).distinct().toList();
        if (!historicalStudentIds.isEmpty()) {
            students = new ArrayList<>(students);
            students.addAll(DataPermissionUtils.executeIgnore(() -> studentMapper.selectBatchIds(historicalStudentIds)));
        }

        List<EduClassDO> classes = classIds.isEmpty() ? List.of()
                : DataPermissionUtils.executeIgnore(() -> classMapper.selectBatchIds(classIds));
        Map<Long, String> classNames = classes.stream().collect(Collectors.toMap(
                EduClassDO::getId, item -> Objects.toString(item.getName(), ""), (left, right) -> left));
        List<EduHomeworkQuestionDO> questions = homeworkQuestionMapper.selectListByHomeworkId(homeworkId);
        Map<Long, Map<Long, EduHomeworkQuestionRecordDO>> records = loadQuestionRecords(submissions, questions);
        return students.stream()
                .sorted(Comparator.comparing((EduStudentDO item) -> Objects.toString(classNames.get(item.getClassId()), ""))
                        .thenComparing(item -> Objects.toString(item.getStudentNo(), ""))
                        .thenComparing(item -> Objects.toString(item.getName(), "")))
                .map(student -> {
                    EduHomeworkSubmissionDO submission = submissionMap.get(student.getId());
                    Map<Long, EduHomeworkQuestionRecordDO> studentRecords =
                            submission == null || submission.getId() == null
                                    ? Map.of() : records.getOrDefault(submission.getId(), Map.of());
                    return toSubmissionResp(student, submission, classNames.get(student.getClassId()),
                            questions, studentRecords);
                })
                .toList();
    }

    private Map<Long, Map<Long, EduHomeworkQuestionRecordDO>> loadQuestionRecords(
            List<EduHomeworkSubmissionDO> submissions, List<EduHomeworkQuestionDO> questions) {
        if (submissions.isEmpty() || questions.isEmpty()) return Map.of();
        List<Long> ids = submissions.stream().map(EduHomeworkSubmissionDO::getId).filter(Objects::nonNull).toList();
        if (ids.isEmpty()) return Map.of();
        return questionRecordMapper.selectListBySubmissionIds(ids).stream()
                .collect(Collectors.groupingBy(EduHomeworkQuestionRecordDO::getSubmissionId,
                        Collectors.toMap(EduHomeworkQuestionRecordDO::getHomeworkQuestionId,
                                Function.identity(), (left, right) -> right)));
    }

    @Transactional(rollbackFor = Exception.class)
    public void grade(EduMobileHomeworkGradeReqVO req) {
        EduHomeworkSubmissionDO submission = submissionMapper.selectById(req.getSubmissionId());
        if (submission == null) throw exception(HOMEWORK_SUBMISSION_NOT_EXISTS);
        EduHomeworkDO homework = requireManageable(submission.getHomeworkId());
        applyGrade(homework, submission, req.getScore(), req.getComment());
    }

    @Transactional(rollbackFor = Exception.class)
    public int gradeBatch(EduHomeworkGradeBatchReqVO req) {
        Map<Long, EduHomeworkDO> homeworkCache = new HashMap<>();
        for (EduHomeworkGradeBatchReqVO.Item item : req.getItems()) {
            EduHomeworkSubmissionDO submission = submissionMapper.selectById(item.getSubmissionId());
            if (submission == null) throw exception(HOMEWORK_SUBMISSION_NOT_EXISTS);
            EduHomeworkDO homework = homeworkCache.computeIfAbsent(
                    submission.getHomeworkId(), this::requireManageable);
            applyGrade(homework, submission, item.getScore(), item.getComment());
        }
        return req.getItems().size();
    }

    private void applyGrade(EduHomeworkDO homework, EduHomeworkSubmissionDO submission,
                            BigDecimal score, String comment) {
        BigDecimal fullScore = fullScoreOf(homework);
        if (score == null || score.signum() < 0 || score.compareTo(fullScore) > 0) {
            throw exception(HOMEWORK_SCORE_INVALID,
                    "得分必须在 0 至 " + fullScore.stripTrailingZeros().toPlainString() + " 之间");
        }
        submission.setStatus(2);
        submission.setScore(score);
        submission.setTeacherComment(comment);
        submission.setGradedByUserId(identityService.currentUserId());
        submission.setGradedTime(LocalDateTime.now());
        submissionMapper.updateById(submission);
        // 整份批改视为逐题阅卷完成：主观题保留原逐题得分，未有逐题得分时不再显示“待判分”。
        LocalDateTime now = LocalDateTime.now();
        questionRecordMapper.selectListBySubmissionId(submission.getId()).stream()
                .filter(item -> !Objects.equals(item.getReviewStatus(), 1))
                .forEach(item -> {
                    item.setReviewStatus(1);
                    item.setGradedTime(now);
                    questionRecordMapper.updateById(item);
                });
        EduStudentDO student = studentMapper.selectById(submission.getStudentId());
        messageService.send(resolveStudentUsers(student), "HOMEWORK_GRADED", "HOMEWORK", homework.getId(),
                "作业已批改：" + homework.getTitle(), comment);
    }

    /** 教师逐题给主观题评分；所有题目判分后自动汇总并完成批改。 */
    @Transactional(rollbackFor = Exception.class)
    public void gradeQuestion(EduHomeworkQuestionGradeReqVO req) {
        EduHomeworkQuestionRecordDO record = questionRecordMapper.selectById(req.getRecordId());
        if (record == null) throw exception(HOMEWORK_QUESTION_RECORD_NOT_EXISTS);
        EduHomeworkSubmissionDO submission = submissionMapper.selectById(record.getSubmissionId());
        if (submission == null || !Objects.equals(submission.getHomeworkId(), record.getHomeworkId())) {
            throw exception(HOMEWORK_SUBMISSION_NOT_EXISTS);
        }
        EduHomeworkDO homework = requireManageable(submission.getHomeworkId());
        EduHomeworkQuestionDO question = homeworkQuestionMapper.selectById(record.getHomeworkQuestionId());
        if (question == null || !Objects.equals(question.getHomeworkId(), homework.getId())) {
            throw exception(HOMEWORK_QUESTION_RECORD_NOT_EXISTS);
        }
        fillQuestionSnapshot(question);
        if (isObjective(question.getQuestionType())) {
            throw exception(HOMEWORK_QUESTION_INVALID, "客观题已自动判分，无需人工评分");
        }
        BigDecimal fullScore = record.getFullScore() == null ? question.getScore() : record.getFullScore();
        if (req.getScore() == null || req.getScore().signum() < 0
                || (fullScore != null && req.getScore().compareTo(fullScore) > 0)) {
            throw exception(HOMEWORK_SCORE_INVALID, "本题得分必须在 0 至 "
                    + (fullScore == null ? "满分" : fullScore.stripTrailingZeros().toPlainString()) + " 之间");
        }
        boolean wasPending = !Objects.equals(submission.getStatus(), 2);
        record.setScore(req.getScore());
        record.setCorrectFlag(null);
        record.setReviewStatus(1);
        record.setGradedTime(LocalDateTime.now());
        questionRecordMapper.updateById(record);
        finalizeSubmissionIfReviewed(homework, submission, wasPending);
    }

    private void finalizeSubmissionIfReviewed(EduHomeworkDO homework, EduHomeworkSubmissionDO submission,
                                              boolean wasPending) {
        List<EduHomeworkQuestionRecordDO> records = questionRecordMapper.selectListBySubmissionId(submission.getId());
        if (records.isEmpty()) return;
        boolean allReviewed = records.stream().allMatch(item -> Objects.equals(item.getReviewStatus(), 1));
        if (!allReviewed) {
            if (Objects.equals(submission.getStatus(), 2)) {
                submission.setStatus(1);
                submission.setScore(null);
                submission.setGradedByUserId(null);
                submission.setGradedTime(null);
                submissionMapper.updateById(submission);
            }
            return;
        }
        BigDecimal total = records.stream().map(item -> item.getScore() == null ? BigDecimal.ZERO : item.getScore())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal fullScore = fullScoreOf(homework);
        if (total.compareTo(fullScore) > 0) {
            throw exception(HOMEWORK_SCORE_INVALID, "逐题得分合计超过作业满分");
        }
        submission.setStatus(2);
        submission.setScore(total);
        submission.setGradedByUserId(identityService.currentUserId());
        submission.setGradedTime(LocalDateTime.now());
        submissionMapper.updateById(submission);
        if (wasPending) {
            EduStudentDO student = studentMapper.selectById(submission.getStudentId());
            messageService.send(resolveStudentUsers(student), "HOMEWORK_GRADED", "HOMEWORK", homework.getId(),
                    "作业已批改：" + homework.getTitle(), "逐题批改完成，得分 "
                            + total.stripTrailingZeros().toPlainString() + " 分");
        }
    }

    private BigDecimal fullScoreOf(EduHomeworkDO homework) {
        return homework.getFullScore() == null ? new BigDecimal("100") : homework.getFullScore();
    }

    // ==================== PC 教师端作业管理 ====================

    public PageResult<EduHomeworkPageRespVO> getPage(EduHomeworkPageReqVO reqVO) {
        EduDataScope scope = dataScopeService.resolveCurrent();
        Long ownerUserId = null;
        if (!scope.isAllSchool()) {
            identityService.requireTeacher();
            ownerUserId = identityService.currentUserId();
        }
        List<Long> homeworkIds = null;
        if (reqVO.getClassId() != null) {
            homeworkIds = targetMapper.selectByClassId(reqVO.getClassId()).stream()
                    .map(EduHomeworkTargetDO::getHomeworkId).distinct().toList();
            if (homeworkIds.isEmpty()) return PageResult.empty();
        }
        PageResult<EduHomeworkDO> page = homeworkMapper.selectPage(reqVO,
                managementService.getCurrentSchoolId(), ownerUserId, homeworkIds);
        List<EduHomeworkPageRespVO> list = page.getList().stream()
                .map(item -> toPageResp(item, true)).toList();
        return new PageResult<>(list, page.getTotal());
    }

    public EduHomeworkDetailRespVO getDetail(Long id) {
        EduHomeworkDO value = requireManageable(id);
        EduHomeworkDetailRespVO result = new EduHomeworkDetailRespVO();
        fillPageResp(result, value, true);
        result.setContent(value.getContent());
        result.setAttachments(attachmentMapper.selectByHomeworkId(id).stream()
                .map(item -> new EduHomeworkDetailRespVO.Attachment(item.getFileId(), item.getFileName()))
                .toList());
        result.setQuestions(homeworkQuestionMapper.selectListByHomeworkId(id).stream()
                .map(item -> toQuestionResp(item, true)).toList());
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long copy(Long id, EduHomeworkCopyReqVO req) {
        EduHomeworkDO source = requireManageable(id);
        EduHomeworkDO value = new EduHomeworkDO();
        value.setSchoolId(source.getSchoolId());
        value.setSemesterId(source.getSemesterId());
        value.setSubjectId(source.getSubjectId());
        value.setTeacherId(source.getTeacherId());
        value.setOwnerUserId(identityService.currentUserId());
        value.setTitle(StrUtil.blankToDefault(req.getTitle(), source.getTitle() + "（副本）").trim());
        value.setContent(source.getContent());
        value.setDeadline(req.getDeadline() == null ? LocalDateTime.now().plusDays(3) : req.getDeadline());
        value.setAllowLate(source.getAllowLate());
        value.setFullScore(fullScoreOf(source));
        value.setStatus(0);
        homeworkMapper.insert(value);
        targetMapper.selectByHomeworkId(id).forEach(item -> {
            EduHomeworkTargetDO target = new EduHomeworkTargetDO();
            target.setHomeworkId(value.getId());
            target.setClassId(item.getClassId());
            targetMapper.insert(target);
        });
        attachmentMapper.selectByHomeworkId(id).forEach(item -> {
            EduHomeworkAttachmentDO attachment = new EduHomeworkAttachmentDO();
            attachment.setHomeworkId(value.getId());
            attachment.setFileId(item.getFileId());
            attachment.setFileName(item.getFileName());
            attachmentMapper.insert(attachment);
        });
        homeworkQuestionMapper.selectListByHomeworkId(id).forEach(item -> {
            EduHomeworkQuestionDO question = new EduHomeworkQuestionDO();
            question.setSchoolId(value.getSchoolId());
            question.setHomeworkId(value.getId());
            question.setQuestionId(item.getQuestionId());
            question.setQuestionNo(item.getQuestionNo());
            question.setScore(item.getScore());
            question.setSort(item.getSort());
            question.setSnapshotJson(item.getSnapshotJson());
            question.setSnapshotVersion(item.getSnapshotVersion());
            question.setSnapshotHash(item.getSnapshotHash());
            question.setSnapshotCapturedAt(item.getSnapshotCapturedAt());
            homeworkQuestionMapper.insert(question);
        });
        return value.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDraft(Long id) {
        EduHomeworkDO value = requireManageable(id);
        if (!Objects.equals(value.getStatus(), 0)) throw exception(HOMEWORK_STATE_INVALID);
        targetMapper.deleteByHomeworkId(id);
        attachmentMapper.deleteByHomeworkId(id);
        homeworkQuestionMapper.physicalDeleteByHomeworkId(currentTenantId(), id);
        homeworkMapper.deleteById(id);
    }

    /** 向未提交的学生与家长发送催交提醒，返回通知账号数。 */
    public int remind(Long id) {
        EduHomeworkDO value = requireManageable(id);
        if (!Objects.equals(value.getStatus(), 1)) throw exception(HOMEWORK_STATE_INVALID);
        List<Long> classIds = targetMapper.selectByHomeworkId(id).stream()
                .map(EduHomeworkTargetDO::getClassId).filter(Objects::nonNull).distinct().toList();
        if (classIds.isEmpty()) return 0;
        Set<Long> submittedStudentIds = submissionMapper.selectByHomeworkId(id).stream()
                .map(EduHomeworkSubmissionDO::getStudentId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<EduStudentDO> students = studentMapper.selectListByClassIds(classIds).stream()
                .filter(student -> !submittedStudentIds.contains(student.getId())).toList();
        Set<Long> users = resolveStudentUsers(students);
        if (users.isEmpty()) return 0;
        messageService.send(users, "HOMEWORK_REMIND", "HOMEWORK", id,
                "作业提醒：" + value.getTitle(), "请于 " + value.getDeadline() + " 前完成并提交");
        return users.size();
    }

    @Transactional(rollbackFor = Exception.class)
    public void schedulePublish(Long id, LocalDateTime time) {
        EduHomeworkDO value = requireManageable(id);
        if (!Objects.equals(value.getStatus(), 0)) throw exception(HOMEWORK_STATE_INVALID);
        if (!time.isAfter(LocalDateTime.now())) {
            publishHomework(value);
            return;
        }
        value.setScheduledPublishTime(time);
        homeworkMapper.updateById(value);
    }

    public EduHomeworkOptionsRespVO getTeacherOptions() {
        Long schoolId = managementService.getCurrentSchoolId();
        boolean allSchool = dataScopeService.resolveCurrent().isAllSchool();
        List<EduTeachingAssignmentDO> assignments = allSchool
                ? List.of() : identityService.getActiveTeacherAssignments();
        List<EduSubjectDO> subjects;
        List<EduClassDO> classes;
        if (allSchool) {
            subjects = subjectMapper.selectList(EduSubjectDO::getStatus, 0).stream()
                    .filter(item -> Objects.equals(item.getSchoolId(), schoolId)).toList();
            classes = classMapper.selectList(EduClassDO::getStatus, 0).stream()
                    .filter(item -> Objects.equals(item.getSchoolId(), schoolId)).toList();
        } else {
            Set<Long> subjectIds = assignments.stream().map(EduTeachingAssignmentDO::getSubjectId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            Set<Long> classIds = assignments.stream().map(EduTeachingAssignmentDO::getClassId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            subjects = subjectIds.isEmpty() ? List.of()
                    : subjectMapper.selectBatchIds(subjectIds).stream()
                    .filter(item -> Objects.equals(item.getSchoolId(), schoolId)).toList();
            classes = classIds.isEmpty() ? List.of()
                    : classMapper.selectBatchIds(classIds).stream()
                    .filter(item -> Objects.equals(item.getSchoolId(), schoolId)).toList();
        }
        Set<Long> gradeIds = classes.stream().map(EduClassDO::getGradeId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> gradeNames = gradeIds.isEmpty() ? Collections.emptyMap()
                : gradeMapper.selectBatchIds(gradeIds).stream()
                .collect(Collectors.toMap(EduGradeDO::getId,
                        item -> Objects.toString(item.getName(), ""), (left, right) -> left));
        EduHomeworkOptionsRespVO result = new EduHomeworkOptionsRespVO();
        result.setSubjects(subjects.stream()
                .sorted(Comparator.comparing(item -> Objects.toString(item.getName(), "")))
                .map(item -> new EduHomeworkOptionsRespVO.SubjectOption(item.getId(), item.getName()))
                .toList());
        result.setClasses(classes.stream()
                .sorted(Comparator.comparing(item -> Objects.toString(item.getName(), "")))
                .map(item -> new EduHomeworkOptionsRespVO.ClassOption(item.getId(), item.getName(),
                        gradeNames.get(item.getGradeId()), item.getGradeId()))
                .toList());
        result.setAssignments(assignments.stream()
                .map(item -> new EduHomeworkOptionsRespVO.AssignmentOption(item.getSubjectId(), item.getClassId()))
                .toList());
        return result;
    }

    /** AI 预批改上下文；调用方必须先通过教师权限校验，正式分数仍由教师确认写入。 */
    public HomeworkGradingContext getGradingContext(Long submissionId) {
        EduHomeworkSubmissionDO submission = submissionMapper.selectById(submissionId);
        if (submission == null) throw exception(HOMEWORK_SUBMISSION_NOT_EXISTS);
        EduHomeworkDO homework = requireManageable(submission.getHomeworkId());
        EduStudentDO student = studentMapper.selectById(submission.getStudentId());
        List<String> attachmentNames = submissionAttachmentMapper.selectBySubmissionId(submission.getId()).stream()
                .map(EduHomeworkSubmissionAttachmentDO::getFileName).filter(Objects::nonNull).toList();
        return new HomeworkGradingContext(homework.getId(), homework.getTitle(), homework.getContent(),
                fullScoreOf(homework), student == null ? "" : Objects.toString(student.getName(), ""),
                Objects.toString(submission.getContent(), ""), submission.getLateFlag(), attachmentNames);
    }

    public record HomeworkGradingContext(Long homeworkId, String homeworkTitle, String homeworkContent,
                                         BigDecimal fullScore, String studentName,
                                         String submissionContent, Boolean lateFlag,
                                         List<String> submissionAttachmentNames) { }

    private EduHomeworkPageRespVO toPageResp(EduHomeworkDO homework, boolean includeStats) {
        EduHomeworkPageRespVO result = new EduHomeworkPageRespVO();
        fillPageResp(result, homework, includeStats);
        return result;
    }

    private void fillPageResp(EduHomeworkPageRespVO value, EduHomeworkDO homework, boolean includeStats) {
        value.setId(homework.getId());
        value.setSubjectId(homework.getSubjectId());
        EduSubjectDO subject = DataPermissionUtils.executeIgnore(() -> subjectMapper.selectById(homework.getSubjectId()));
        value.setSubjectName(subject == null ? null : subject.getName());
        value.setTeacherId(homework.getTeacherId());
        EduTeacherDO teacher = DataPermissionUtils.executeIgnore(() -> teacherMapper.selectById(homework.getTeacherId()));
        value.setTeacherName(teacher == null ? null : teacher.getName());
        value.setTitle(homework.getTitle());
        value.setDeadline(homework.getDeadline());
        value.setAllowLate(homework.getAllowLate());
        value.setFullScore(fullScoreOf(homework));
        value.setStatus(homework.getStatus());
        value.setPublishTime(homework.getPublishTime());
        value.setScheduledPublishTime(homework.getScheduledPublishTime());
        List<Long> classIds = targetMapper.selectByHomeworkId(homework.getId()).stream()
                .map(EduHomeworkTargetDO::getClassId).filter(Objects::nonNull).distinct().toList();
        value.setClassIds(classIds);
        if (!includeStats) return;
        List<EduClassDO> classes = classIds.isEmpty() ? List.of()
                : DataPermissionUtils.executeIgnore(() -> classMapper.selectBatchIds(classIds));
        Map<Long, String> classNames = classes.stream().collect(Collectors.toMap(
                EduClassDO::getId, item -> Objects.toString(item.getName(), ""), (left, right) -> left));
        value.setClassNames(classIds.stream().map(classNames::get).filter(Objects::nonNull).toList());
        value.setTargetStudentCount(classIds.isEmpty() ? 0
                : DataPermissionUtils.executeIgnore(() -> studentMapper.selectListByClassIds(classIds)).size());
        List<EduHomeworkSubmissionDO> submissions = submissionMapper.selectByHomeworkId(homework.getId());
        value.setSubmittedCount(submissions.size());
        value.setGradedCount((int) submissions.stream()
                .filter(item -> Objects.equals(item.getStatus(), 2)).count());
    }

    private EduHomeworkDO requireManageable(Long id) {
        EduHomeworkDO value = homeworkMapper.selectById(id);
        if (value == null || !Objects.equals(value.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(HOMEWORK_NOT_EXISTS);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (scope.isAllSchool()) return value;
        if (!Objects.equals(value.getOwnerUserId(), identityService.currentUserId())) {
            throw exception(HOMEWORK_NOT_EXISTS);
        }
        identityService.requireTeacher();
        if (!hasCurrentTeachingScope(value)) throw exception(DATA_SCOPE_DENIED);
        return value;
    }

    private EduHomeworkDO requireOwned(Long id) {
        EduHomeworkDO value = homeworkMapper.selectById(id);
        if (value == null || !Objects.equals(value.getOwnerUserId(), identityService.currentUserId())) {
            throw exception(HOMEWORK_NOT_EXISTS);
        }
        identityService.requireTeacher();
        if (!hasCurrentTeachingScope(value)) throw exception(DATA_SCOPE_DENIED);
        return value;
    }

    private boolean hasCurrentTeachingScope(EduHomeworkDO homework) {
        List<EduHomeworkTargetDO> targets = targetMapper.selectByHomeworkId(homework.getId());
        List<EduTeachingAssignmentDO> assignments = identityService.getActiveTeacherAssignments();
        return !targets.isEmpty() && targets.stream().allMatch(target -> assignments.stream().anyMatch(
                assignment -> Objects.equals(assignment.getClassId(), target.getClassId())
                        && Objects.equals(assignment.getSubjectId(), homework.getSubjectId())));
    }

    private EduHomeworkDO requireStudentReadable(Long id, EduStudentDO student) {
        EduHomeworkDO value = homeworkMapper.selectById(id);
        boolean target = targetMapper.selectByHomeworkId(id).stream()
                .anyMatch(item -> Objects.equals(item.getClassId(), student.getClassId()));
        if (value == null || !target || !Objects.equals(value.getStatus(), 1)) throw exception(HOMEWORK_NOT_EXISTS);
        return value;
    }

    private void replaceTargets(Long homeworkId, List<Long> classIds) {
        targetMapper.deleteByHomeworkId(homeworkId);
        classIds.forEach(classId -> {
            EduHomeworkTargetDO target = new EduHomeworkTargetDO();
            target.setHomeworkId(homeworkId); target.setClassId(classId); targetMapper.insert(target);
        });
    }

    private void replaceAttachments(Long homeworkId, List<EduMobileHomeworkSaveReqVO.Attachment> attachments) {
        attachmentMapper.deleteByHomeworkId(homeworkId);
        if (attachments == null) return;
        attachments.forEach(item -> {
            requireOwnedPrivateFile(item.fileId());
            EduHomeworkAttachmentDO value = new EduHomeworkAttachmentDO();
            value.setHomeworkId(homeworkId); value.setFileId(item.fileId()); value.setFileName(item.fileName());
            attachmentMapper.insert(value);
        });
    }

    /**
     * 重建草稿题目并冻结题库快照。已在草稿中的题目即使题库后续下架，也沿用原快照，
     * 避免教师无法继续编辑同一份草稿。
     */
    private void replaceQuestions(EduHomeworkDO homework, List<EduMobileHomeworkSaveReqVO.QuestionItem> items) {
        Map<Long, EduHomeworkQuestionDO> existing = homeworkQuestionMapper
                .selectListByHomeworkId(homework.getId()).stream()
                .collect(Collectors.toMap(EduHomeworkQuestionDO::getQuestionId,
                        Function.identity(), (left, right) -> right));
        homeworkQuestionMapper.physicalDeleteByHomeworkId(currentTenantId(), homework.getId());
        if (items == null || items.isEmpty()) return;
        Set<Long> questionIds = new HashSet<>();
        Set<String> questionNos = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        int sort = 0;
        for (EduMobileHomeworkSaveReqVO.QuestionItem item : items) {
            if (item == null || item.questionId() == null) {
                throw exception(HOMEWORK_QUESTION_INVALID, "题目编号不能为空");
            }
            if (!questionIds.add(item.questionId())) {
                throw exception(HOMEWORK_QUESTION_INVALID, "同一道题不能重复选择");
            }
            sort++;
            String questionNo = StrUtil.isBlank(item.questionNo())
                    ? String.valueOf(sort) : item.questionNo().trim();
            if (!questionNos.add(questionNo)) {
                throw exception(HOMEWORK_QUESTION_INVALID, "题号重复：" + questionNo);
            }
            EduHomeworkQuestionDO old = existing.get(item.questionId());
            EduQuestionDO source = loadQuestionForHomework(item.questionId(), homework.getSubjectId(), old);
            BigDecimal score = item.score() != null ? item.score()
                    : old != null && old.getScore() != null ? old.getScore()
                    : source == null || source.getDefaultScore() == null
                    ? new BigDecimal("5") : source.getDefaultScore();
            if (score.signum() <= 0) {
                throw exception(HOMEWORK_QUESTION_INVALID, "第 " + questionNo + " 题分值必须大于 0");
            }
            EduHomeworkQuestionDO value = new EduHomeworkQuestionDO();
            value.setSchoolId(homework.getSchoolId());
            value.setHomeworkId(homework.getId());
            value.setQuestionId(item.questionId());
            value.setQuestionNo(questionNo);
            value.setScore(score);
            value.setSort(sort);
            if (source != null) {
                String snapshotJson = JsonUtils.toJsonString(new EduHomeworkQuestionDO.Snapshot(
                        source.getQuestionType(), source.getStem(), source.getOptionsJson(), source.getAnswer(),
                        source.getAnalysis(), source.getDefaultScore(),
                        source.getKnowledgePointIds(), source.getKnowledgePointNames()));
                value.setSnapshotJson(snapshotJson);
                value.setSnapshotVersion(1);
                value.setSnapshotHash(DigestUtil.sha256Hex(snapshotJson));
                value.setSnapshotCapturedAt(LocalDateTime.now());
            } else {
                value.setSnapshotJson(old.getSnapshotJson());
                value.setSnapshotVersion(old.getSnapshotVersion());
                value.setSnapshotHash(old.getSnapshotHash());
                value.setSnapshotCapturedAt(old.getSnapshotCapturedAt());
            }
            homeworkQuestionMapper.insert(value);
            total = total.add(score);
        }
        if (total.compareTo(fullScoreOf(homework)) > 0) {
            throw exception(HOMEWORK_QUESTION_INVALID, "题目总分 "
                    + total.stripTrailingZeros().toPlainString() + " 超过作业满分");
        }
    }

    private EduQuestionDO loadQuestionForHomework(Long questionId, Long subjectId, EduHomeworkQuestionDO fallback) {
        try {
            EduQuestionDO question = questionBankService.getQuestion(questionId);
            if (!Objects.equals(question.getSubjectId(), subjectId)) {
                throw exception(HOMEWORK_QUESTION_INVALID, "题目学科与作业学科不一致");
            }
            return question;
        } catch (ServiceException ex) {
            if (fallback == null || !isQuestionAccessLost(ex)) throw ex;
            return null;
        }
    }

    private boolean isQuestionAccessLost(ServiceException ex) {
        return Objects.equals(ex.getCode(), QUESTION_NOT_EXISTS.getCode())
                || Objects.equals(ex.getCode(), QUESTION_BANK_NOT_EXISTS.getCode())
                || Objects.equals(ex.getCode(), DATA_SCOPE_DENIED.getCode());
    }

    private void validateQuestionsForPublish(EduHomeworkDO homework) {
        List<EduHomeworkQuestionDO> questions = homeworkQuestionMapper.selectListByHomeworkId(homework.getId());
        if (questions.isEmpty()) return;
        BigDecimal total = BigDecimal.ZERO;
        for (EduHomeworkQuestionDO question : questions) {
            if (question.getScore() == null || question.getScore().signum() <= 0) {
                throw exception(HOMEWORK_QUESTION_INVALID,
                        "第 " + question.getQuestionNo() + " 题分值必须大于 0");
            }
            total = total.add(question.getScore());
        }
        if (total.compareTo(fullScoreOf(homework)) > 0) {
            throw exception(HOMEWORK_QUESTION_INVALID, "题目总分 "
                    + total.stripTrailingZeros().toPlainString() + " 超过作业满分");
        }
    }

    private void replaceSubmissionAttachments(Long submissionId,
            List<EduMobileHomeworkSaveReqVO.Attachment> attachments) {
        submissionAttachmentMapper.deleteBySubmissionId(submissionId);
        if (attachments == null) return;
        attachments.forEach(item -> {
            requireOwnedPrivateFile(item.fileId());
            EduHomeworkSubmissionAttachmentDO value = new EduHomeworkSubmissionAttachmentDO();
            value.setSubmissionId(submissionId); value.setFileId(item.fileId()); value.setFileName(item.fileName());
            submissionAttachmentMapper.insert(value);
        });
    }

    private EduMobileHomeworkRespVO toResp(EduHomeworkDO homework, EduHomeworkSubmissionDO submission,
                                            boolean includeStats) {
        EduMobileHomeworkRespVO value = new EduMobileHomeworkRespVO();
        value.setId(homework.getId()); value.setSubjectId(homework.getSubjectId());
        // 作业本身已通过学生班级/监护/教师所有权校验；这里只忽略角色数据权限补充展示名称，租户隔离仍生效。
        EduSubjectDO subject = DataPermissionUtils.executeIgnore(() -> subjectMapper.selectById(homework.getSubjectId()));
        value.setSubjectName(subject == null ? null : subject.getName());
        value.setTeacherId(homework.getTeacherId());
        EduTeacherDO teacher = DataPermissionUtils.executeIgnore(() -> teacherMapper.selectById(homework.getTeacherId()));
        value.setTeacherName(teacher == null ? null : teacher.getName());
        value.setTitle(homework.getTitle()); value.setContent(homework.getContent());
        value.setDeadline(homework.getDeadline()); value.setAllowLate(homework.getAllowLate());
        value.setFullScore(fullScoreOf(homework));
        value.setStatus(homework.getStatus()); value.setPublishTime(homework.getPublishTime());
        List<Long> classIds = targetMapper.selectByHomeworkId(homework.getId()).stream()
                .map(EduHomeworkTargetDO::getClassId).filter(Objects::nonNull).distinct().toList();
        value.setClassIds(classIds);
        value.setAttachments(attachmentMapper.selectByHomeworkId(homework.getId()).stream()
                .map(item -> new EduMobileHomeworkRespVO.Attachment(item.getFileId(), item.getFileName())).toList());
        List<EduHomeworkQuestionDO> questions = homeworkQuestionMapper.selectListByHomeworkId(homework.getId());
        boolean graded = submission != null && Objects.equals(submission.getStatus(), 2);
        boolean includeSolution = includeStats || graded;
        value.setQuestions(questions.stream().map(item -> toQuestionResp(item, includeSolution)).toList());
        if (submission != null) {
            List<EduMobileHomeworkRespVO.Attachment> files = submissionAttachmentMapper
                    .selectBySubmissionId(submission.getId()).stream()
                    .map(item -> new EduMobileHomeworkRespVO.Attachment(item.getFileId(), item.getFileName())).toList();
            Map<Long, EduHomeworkQuestionRecordDO> records = questionRecordMapper
                    .selectListBySubmissionId(submission.getId()).stream()
                    .collect(Collectors.toMap(EduHomeworkQuestionRecordDO::getHomeworkQuestionId,
                            Function.identity(), (left, right) -> right));
            value.setSubmission(new EduMobileHomeworkRespVO.Submission(submission.getId(), submission.getContent(),
                    submission.getStatus(), submission.getSubmitTime(), submission.getLateFlag(), submission.getScore(),
                    submission.getTeacherComment(), files,
                    buildQuestionResults(questions, records, includeSolution)));
        }
        if (includeStats) {
            List<EduClassDO> classes = classIds.isEmpty() ? List.of()
                    : DataPermissionUtils.executeIgnore(() -> classMapper.selectBatchIds(classIds));
            Map<Long, String> classNames = classes.stream().collect(Collectors.toMap(
                    EduClassDO::getId, item -> Objects.toString(item.getName(), ""), (left, right) -> left));
            value.setClassNames(classIds.stream().map(classNames::get).filter(Objects::nonNull).toList());
            value.setTargetStudentCount(classIds.isEmpty() ? 0
                    : studentMapper.selectListByClassIds(classIds).size());
            List<EduHomeworkSubmissionDO> values = submissionMapper.selectByHomeworkId(homework.getId());
            value.setSubmittedCount(values.size());
            value.setGradedCount((int) values.stream().filter(item -> Objects.equals(item.getStatus(), 2)).count());
        }
        return value;
    }

    private EduMobileHomeworkSubmissionRespVO toSubmissionResp(EduStudentDO student,
                                                                 EduHomeworkSubmissionDO submission,
                                                                 String className,
                                                                 List<EduHomeworkQuestionDO> questions,
                                                                 Map<Long, EduHomeworkQuestionRecordDO> records) {
        EduMobileHomeworkSubmissionRespVO value = new EduMobileHomeworkSubmissionRespVO();
        value.setStudentId(student.getId());
        value.setStudentName(student.getName());
        value.setStudentNo(student.getStudentNo());
        value.setClassId(student.getClassId());
        value.setClassName(className);
        value.setSubmitted(submission != null);
        if (submission == null) {
            value.setStatus(0);
            value.setAttachments(List.of());
            value.setQuestionResults(List.of());
            return value;
        }
        value.setId(submission.getId());
        value.setContent(submission.getContent());
        value.setStatus(submission.getStatus());
        value.setSubmitTime(submission.getSubmitTime());
        value.setLateFlag(submission.getLateFlag());
        value.setScore(submission.getScore());
        value.setTeacherComment(submission.getTeacherComment());
        value.setAttachments(submissionAttachmentMapper.selectBySubmissionId(submission.getId()).stream()
                .map(item -> new EduMobileHomeworkRespVO.Attachment(item.getFileId(), item.getFileName())).toList());
        value.setQuestionResults(buildQuestionResults(questions, records, true));
        return value;
    }

    private EduHomeworkQuestionRespVO toQuestionResp(EduHomeworkQuestionDO value, boolean includeSolution) {
        fillQuestionSnapshot(value);
        EduHomeworkQuestionRespVO result = new EduHomeworkQuestionRespVO();
        result.setId(value.getId());
        result.setHomeworkId(value.getHomeworkId());
        result.setQuestionId(value.getQuestionId());
        result.setQuestionNo(value.getQuestionNo());
        result.setScore(value.getScore());
        result.setSort(value.getSort());
        result.setQuestionType(value.getQuestionType());
        result.setStem(value.getStem());
        result.setOptionsJson(value.getOptionsJson());
        result.setKnowledgePointIds(value.getKnowledgePointIds());
        result.setKnowledgePointNames(value.getKnowledgePointNames());
        if (includeSolution) {
            result.setAnswer(value.getAnswer());
            result.setAnalysis(value.getAnalysis());
        }
        return result;
    }

    private List<EduHomeworkQuestionResultRespVO> buildQuestionResults(
            List<EduHomeworkQuestionDO> questions, Map<Long, EduHomeworkQuestionRecordDO> records,
            boolean includeSolution) {
        List<EduHomeworkQuestionResultRespVO> result = new ArrayList<>();
        for (EduHomeworkQuestionDO question : questions) {
            fillQuestionSnapshot(question);
            EduHomeworkQuestionRecordDO record = records.get(question.getId());
            EduHomeworkQuestionResultRespVO item = new EduHomeworkQuestionResultRespVO();
            item.setRecordId(record == null ? null : record.getId());
            item.setHomeworkQuestionId(question.getId());
            item.setQuestionId(question.getQuestionId());
            item.setQuestionNo(question.getQuestionNo());
            item.setQuestionType(question.getQuestionType());
            item.setStem(question.getStem());
            item.setOptionsJson(question.getOptionsJson());
            item.setFullScore(question.getScore());
            if (record != null) {
                item.setStudentAnswer(record.getStudentAnswer());
                item.setCorrectFlag(record.getCorrectFlag());
                item.setScore(record.getScore());
                item.setReviewStatus(record.getReviewStatus());
            }
            if (includeSolution) {
                item.setCorrectAnswer(question.getAnswer());
                item.setAnalysis(question.getAnalysis());
            }
            result.add(item);
        }
        return result;
    }

    private void fillQuestionSnapshot(EduHomeworkQuestionDO value) {
        if (StrUtil.isBlank(value.getSnapshotJson())) return;
        try {
            EduHomeworkQuestionDO.Snapshot snapshot = JsonUtils.parseObject(
                    value.getSnapshotJson(), EduHomeworkQuestionDO.Snapshot.class);
            if (snapshot == null) return;
            value.setQuestionType(snapshot.questionType());
            value.setStem(snapshot.stem());
            value.setOptionsJson(snapshot.optionsJson());
            value.setAnswer(snapshot.answer());
            value.setAnalysis(snapshot.analysis());
            value.setKnowledgePointIds(snapshot.knowledgePointIds());
            value.setKnowledgePointNames(snapshot.knowledgePointNames());
        } catch (RuntimeException ignored) {
            // 快照损坏时按主观题处理，交由教师人工评分，避免误判学生答案。
        }
    }

    static boolean isObjective(Integer questionType) {
        return questionType != null && questionType >= 1 && questionType <= 3;
    }

    /** 单选按字母、多选按无序集合、判断按真值进行归一化比较。 */
    static boolean isAnswerCorrect(Integer questionType, String correctAnswer, String studentAnswer) {
        if (correctAnswer == null || studentAnswer == null) return false;
        if (Objects.equals(questionType, 2)) {
            return normalizeMultiAnswer(correctAnswer).equals(normalizeMultiAnswer(studentAnswer));
        }
        if (Objects.equals(questionType, 3)) {
            Boolean correct = normalizeBoolean(correctAnswer);
            Boolean student = normalizeBoolean(studentAnswer);
            return correct != null && correct.equals(student);
        }
        return normalizeChoice(correctAnswer).equals(normalizeChoice(studentAnswer));
    }

    static List<String> normalizeMultiAnswer(String value) {
        String text = StrUtil.trimToNull(value);
        if (text == null) return List.of();
        if (text.startsWith("[")) {
            try {
                List<String> parsed = JsonUtils.parseArray(text, String.class);
                return parsed.stream().map(EduHomeworkService::normalizeChoice)
                        .filter(StrUtil::isNotBlank).distinct().sorted().toList();
            } catch (RuntimeException ignored) {
                // 不是合法 JSON 数组时按分隔符解析。
            }
        }
        return Arrays.stream(text.split("[,，;；\\s]+"))
                .map(EduHomeworkService::normalizeChoice).filter(StrUtil::isNotBlank)
                .distinct().sorted().toList();
    }

    static String normalizeChoice(String value) {
        return StrUtil.trimToEmpty(value).toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
    }

    static Boolean normalizeBoolean(String value) {
        String text = normalizeChoice(value);
        if (text.isEmpty()) return null;
        if (List.of("TRUE", "T", "1", "对", "正确", "YES", "√").contains(text)) return true;
        if (List.of("FALSE", "F", "0", "错", "错误", "NO", "×").contains(text)) return false;
        return null;
    }

    private Long currentTenantId() {
        return TenantContextHolder.getTenantId() == null ? 0L : TenantContextHolder.getTenantId();
    }

    private Set<Long> resolveClassUsers(Collection<Long> classIds) {
        return resolveStudentUsers(studentMapper.selectListByClassIds(classIds));
    }

    /** 学生账号与已绑定家长账号；用于发布、催交和批改通知。 */
    private Set<Long> resolveStudentUsers(Collection<EduStudentDO> students) {
        if (students == null || students.isEmpty()) return Set.of();
        Set<Long> result = new LinkedHashSet<>();
        students.stream().map(EduStudentDO::getUserId).filter(Objects::nonNull).forEach(result::add);
        List<Long> studentIds = students.stream().map(EduStudentDO::getId).filter(Objects::nonNull).toList();
        if (studentIds.isEmpty()) return result;
        List<Long> guardianIds = studentGuardianMapper.selectListByStudentIds(studentIds).stream()
                .filter(item -> item.getBindStatus() == null || Objects.equals(item.getBindStatus(), 1))
                .map(EduStudentGuardianDO::getGuardianId).distinct().toList();
        if (!guardianIds.isEmpty()) guardianMapper.selectBatchIds(guardianIds).stream()
                .map(EduGuardianDO::getUserId).filter(Objects::nonNull).forEach(result::add);
        return result;
    }

    public FileDO requireAttachmentReadable(Long fileId) {
        FileDO file = fileService.getFile(fileId);
        if (file == null || !Integer.valueOf(1).equals(file.getAccessScope())
                || !Objects.equals(file.getTenantId(), TenantContextHolder.getRequiredTenantId())) {
            throw exception(MOBILE_FILE_ACCESS_DENIED);
        }
        Long userId = identityService.currentUserId();
        EduHomeworkAttachmentDO homeworkAttachment = attachmentMapper.selectByFileId(fileId);
        if (homeworkAttachment != null && canReadHomework(homeworkAttachment.getHomeworkId(), userId)) return file;
        EduHomeworkSubmissionAttachmentDO submissionAttachment = submissionAttachmentMapper.selectByFileId(fileId);
        if (submissionAttachment != null) {
            EduHomeworkSubmissionDO submission = submissionMapper.selectById(submissionAttachment.getSubmissionId());
            if (submission != null && (canReadSubmissionAsTeacher(submission, userId)
                    || canReadStudentSubmission(submission, userId))) return file;
        }
        throw exception(MOBILE_FILE_ACCESS_DENIED);
    }

    /** PC 管理端附件读取：教师按任教范围、管理者按全校范围重新校验。 */
    public FileDO requireAttachmentReadableForManagement(Long fileId) {
        FileDO file = fileService.getFile(fileId);
        if (file == null || !Integer.valueOf(1).equals(file.getAccessScope())
                || !Objects.equals(file.getTenantId(), TenantContextHolder.getRequiredTenantId())) {
            throw exception(MOBILE_FILE_ACCESS_DENIED);
        }
        EduHomeworkAttachmentDO homeworkAttachment = attachmentMapper.selectByFileId(fileId);
        if (homeworkAttachment != null) {
            requireManageable(homeworkAttachment.getHomeworkId());
            return file;
        }
        EduHomeworkSubmissionAttachmentDO submissionAttachment = submissionAttachmentMapper.selectByFileId(fileId);
        if (submissionAttachment != null) {
            EduHomeworkSubmissionDO submission = submissionMapper.selectById(submissionAttachment.getSubmissionId());
            if (submission != null) {
                requireManageable(submission.getHomeworkId());
                return file;
            }
        }
        throw exception(MOBILE_FILE_ACCESS_DENIED);
    }

    private void requireOwnedPrivateFile(Long fileId) {
        FileDO file = fileService.getFile(fileId);
        if (file == null || !Integer.valueOf(1).equals(file.getAccessScope())
                || !Objects.equals(file.getOwnerUserId(), identityService.currentUserId())
                || !Objects.equals(file.getTenantId(), TenantContextHolder.getRequiredTenantId())) {
            throw exception(MOBILE_FILE_ACCESS_DENIED);
        }
    }

    private boolean canReadHomework(Long homeworkId, Long userId) {
        EduHomeworkDO homework = homeworkMapper.selectById(homeworkId);
        if (homework == null) return false;
        if (Objects.equals(homework.getOwnerUserId(), userId)) return hasCurrentTeachingScope(homework);
        if (!Objects.equals(homework.getStatus(), 1)) return false;
        Set<Long> classIds = targetMapper.selectByHomeworkId(homeworkId).stream()
                .map(EduHomeworkTargetDO::getClassId).collect(Collectors.toSet());
        EduStudentDO student = studentMapper.selectByUserId(userId);
        if (student != null) return classIds.contains(student.getClassId());
        if (guardianMapper.selectByUserId(userId) == null) return false;
        return identityService.getGuardianChildren().stream().anyMatch(child -> classIds.contains(child.getClassId()));
    }

    private boolean canReadStudentSubmission(EduHomeworkSubmissionDO submission, Long userId) {
        EduStudentDO student = studentMapper.selectById(submission.getStudentId());
        if (student != null && Objects.equals(student.getUserId(), userId)) return true;
        if (guardianMapper.selectByUserId(userId) == null) return false;
        return identityService.getGuardianChildren().stream()
                .anyMatch(child -> Objects.equals(child.getId(), submission.getStudentId()));
    }

    private boolean canReadSubmissionAsTeacher(EduHomeworkSubmissionDO submission, Long userId) {
        EduHomeworkDO homework = homeworkMapper.selectById(submission.getHomeworkId());
        return homework != null && Objects.equals(homework.getOwnerUserId(), userId)
                && hasCurrentTeachingScope(homework);
    }

    private Set<Long> resolveStudentUsers(EduStudentDO student) {
        if (student == null) return Set.of();
        Set<Long> result = new LinkedHashSet<>();
        if (student.getUserId() != null) result.add(student.getUserId());
        List<Long> guardianIds = studentGuardianMapper.selectListByStudentId(student.getId()).stream()
                .filter(item -> item.getBindStatus() == null || Objects.equals(item.getBindStatus(), 1))
                .map(EduStudentGuardianDO::getGuardianId).distinct().toList();
        if (!guardianIds.isEmpty()) guardianMapper.selectBatchIds(guardianIds).stream()
                .map(EduGuardianDO::getUserId).filter(Objects::nonNull).forEach(result::add);
        return result;
    }
}
