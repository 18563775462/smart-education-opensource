package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentSubmitReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScaleRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScaleSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychAssessmentAnswerDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychAssessmentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychWarningDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychAssessmentAnswerMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychAssessmentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychWarningMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_ASSESSMENT_ANSWER_INVALID;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_ASSESSMENT_NOT_EXISTS;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_ASSESSMENT_STUDENT_DENIED;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_RESULT_RULE_NOT_MATCHED;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_SCALE_DISABLED;

/** 心理测评的确定性提交、计分、分级与预警联动。 */
@Service
public class EduPsychAssessmentService {

    private static final DateTimeFormatter ASSESSMENT_NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    @Resource private EduPsychAssessmentMapper assessmentMapper;
    @Resource private EduPsychAssessmentAnswerMapper answerMapper;
    @Resource private EduPsychWarningMapper warningMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduManagementService managementService;
    @Resource private EduPsychologyService psychologyService;

    public PageResult<EduPsychAssessmentRespVO> getPage(EduPsychAssessmentPageReqVO reqVO) {
        EduDataScope scope = dataScopeService.resolveCurrent();
        PageResult<EduPsychAssessmentDO> page = assessmentMapper.selectPage(reqVO,
                managementService.getCurrentSchoolId(), scope.isAllSchool(), scope.getStudentIds());
        // 空集合直接返回，避免 selectBatchIds(empty) 生成 "id IN ()" 导致 MySQL 语法错误（学生无评测记录时必现）。
        if (page.getList().isEmpty()) {
            return PageResult.empty(page.getTotal());
        }
        Map<Long, EduStudentDO> students = studentMapper.selectBatchIds(page.getList().stream()
                        .map(EduPsychAssessmentDO::getStudentId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(EduStudentDO::getId, Function.identity()));
        Map<Long, String> scales = page.getList().stream().map(EduPsychAssessmentDO::getScaleId).distinct()
                .collect(Collectors.toMap(Function.identity(), id -> psychologyService.getScale(id).getName()));
        return new PageResult<>(page.getList().stream().map(item -> toResp(item,
                students.get(item.getStudentId()), scales.get(item.getScaleId()))).toList(), page.getTotal());
    }

    public EduPsychAssessmentRespVO get(Long id) {
        EduPsychAssessmentDO assessment = validateReadable(id);
        EduStudentDO student = studentMapper.selectById(assessment.getStudentId());
        EduPsychScaleRespVO scale = psychologyService.getScale(assessment.getScaleId());
        EduPsychAssessmentRespVO response = toResp(assessment, student, scale.getName());
        Map<Long, EduPsychScaleRespVO.Question> questions = scale.getQuestions().stream()
                .collect(Collectors.toMap(EduPsychScaleRespVO.Question::getId, Function.identity()));
        response.setAnswers(answerMapper.selectByAssessmentId(id).stream().map(answer -> {
            EduPsychAssessmentRespVO.Answer target = new EduPsychAssessmentRespVO.Answer();
            target.setQuestionId(answer.getQuestionId());
            target.setOptionId(answer.getOptionId());
            target.setScore(answer.getScoreValue());
            EduPsychScaleRespVO.Question question = questions.get(answer.getQuestionId());
            if (question != null) {
                target.setQuestionTitle(question.getTitle());
                question.getOptions().stream().filter(option -> Objects.equals(option.getId(), answer.getOptionId()))
                        .findFirst().ifPresent(option -> target.setOptionContent(option.getContent()));
            }
            return target;
        }).toList());
        return response;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long submit(EduPsychAssessmentSubmitReqVO reqVO) {
        return submit(reqVO, 1, 0L, "");
    }

    /** Agent V2 只提交学生在对话中明确确认的选项；学生身份、计分、分级和预警仍由 Java 决定。 */
    @Transactional(rollbackFor = Exception.class)
    public Long submitFromAgentV2(Long scaleId, List<EduPsychAssessmentSubmitReqVO.Answer> answers,
                                  Long actionId) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduStudentDO student = userId == null ? null : studentMapper.selectByUserId(userId);
        if (student == null || !Objects.equals(student.getUserId(), userId)
                || !Objects.equals(student.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(PSYCH_ASSESSMENT_STUDENT_DENIED);
        }
        EduPsychAssessmentSubmitReqVO request = new EduPsychAssessmentSubmitReqVO();
        request.setStudentId(student.getId());
        request.setScaleId(scaleId);
        request.setSubmissionToken("AGENTV2-" + TenantContextHolder.getRequiredTenantId() + "-" + actionId);
        request.setAnswers(answers);
        return submit(request, 2, actionId, "V2");
    }

    /** 校验 Agent V2 草案答案完整性，不返回分数或风险结论。 */
    public void validateAgentV2Draft(Long scaleId, List<EduPsychAssessmentSubmitReqVO.Answer> answers) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduStudentDO student = userId == null ? null : studentMapper.selectByUserId(userId);
        if (student == null || !Objects.equals(student.getUserId(), userId)
                || !Objects.equals(student.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(PSYCH_ASSESSMENT_STUDENT_DENIED);
        }
        EduPsychScaleRespVO scale = psychologyService.getScale(scaleId);
        if (!Objects.equals(scale.getStatus(), 0)) throw exception(PSYCH_SCALE_DISABLED);
        calculate(scale, answers);
    }

    private Long submit(EduPsychAssessmentSubmitReqVO reqVO, Integer sourceType, Long sourceActionId,
                        String agentVersion) {
        EduPsychAssessmentDO existing = assessmentMapper.selectBySubmissionToken(reqVO.getSubmissionToken().trim());
        if (existing != null) {
            validateStudentAccess(existing.getStudentId());
            if (!Objects.equals(existing.getStudentId(), reqVO.getStudentId())
                    || !Objects.equals(existing.getScaleId(), reqVO.getScaleId())) {
                throw exception(PSYCH_ASSESSMENT_ANSWER_INVALID, "幂等令牌已用于其他测评");
            }
            return existing.getId();
        }

        EduStudentDO student = validateStudentAccess(reqVO.getStudentId());
        EduPsychScaleRespVO scale = psychologyService.getScale(reqVO.getScaleId());
        if (!Objects.equals(scale.getStatus(), 0)) throw exception(PSYCH_SCALE_DISABLED);
        ScoreResult score = calculate(scale, reqVO.getAnswers());
        EduPsychScaleSaveReqVO.ResultRule resultRule = scale.getResultRules().stream()
                .filter(rule -> score.total().compareTo(rule.getMinScore()) >= 0
                        && score.total().compareTo(rule.getMaxScore()) <= 0)
                .findFirst().orElseThrow(() -> exception(PSYCH_RESULT_RULE_NOT_MATCHED));

        Long tenantId = TenantContextHolder.getRequiredTenantId();
        EduPsychAssessmentDO assessment = new EduPsychAssessmentDO();
        assessment.setTenantId(tenantId);
        assessment.setSchoolId(student.getSchoolId());
        assessment.setStudentId(student.getId());
        assessment.setCompletedByUserId(SecurityFrameworkUtils.getLoginUserId());
        assessment.setSourceType(sourceType);
        assessment.setSourceActionId(sourceActionId);
        assessment.setAgentVersion(agentVersion);
        assessment.setScaleId(scale.getId());
        assessment.setScaleVersion(scale.getVersionNo());
        assessment.setAssessmentNo("PA" + LocalDateTime.now().format(ASSESSMENT_NO_TIME)
                + IdUtil.fastSimpleUUID().substring(0, 8).toUpperCase());
        assessment.setSubmissionToken(reqVO.getSubmissionToken().trim());
        assessment.setSubmitTime(LocalDateTime.now());
        assessment.setTotalScore(score.total());
        assessment.setDimensionScoresJson(JsonUtils.toJsonString(score.dimensions()));
        assessment.setRiskLevel(resultRule.getRiskLevel());
        assessment.setWarningFlag(resultRule.getWarning());
        assessment.setResultSummary(resultRule.getResultSummary().trim());
        assessmentMapper.insert(assessment);

        for (SelectedAnswer selected : score.answers()) {
            EduPsychAssessmentAnswerDO answer = new EduPsychAssessmentAnswerDO();
            answer.setTenantId(tenantId);
            answer.setSchoolId(student.getSchoolId());
            answer.setAssessmentId(assessment.getId());
            answer.setQuestionId(selected.questionId());
            answer.setOptionId(selected.optionId());
            answer.setScoreValue(selected.score());
            answerMapper.insert(answer);
        }
        if (Boolean.TRUE.equals(resultRule.getWarning())) createWarning(assessment, resultRule);
        return assessment.getId();
    }

    private ScoreResult calculate(EduPsychScaleRespVO scale,
                                  List<EduPsychAssessmentSubmitReqVO.Answer> submittedAnswers) {
        Map<Long, EduPsychAssessmentSubmitReqVO.Answer> submitted = new HashMap<>();
        for (EduPsychAssessmentSubmitReqVO.Answer answer : submittedAnswers) {
            if (submitted.put(answer.getQuestionId(), answer) != null) {
                throw exception(PSYCH_ASSESSMENT_ANSWER_INVALID, "同一道题不能重复作答");
            }
        }
        Set<Long> validQuestionIds = scale.getQuestions().stream().map(EduPsychScaleRespVO.Question::getId)
                .collect(Collectors.toSet());
        if (!validQuestionIds.containsAll(submitted.keySet())) {
            throw exception(PSYCH_ASSESSMENT_ANSWER_INVALID, "答案中包含不属于该量表的题目");
        }
        BigDecimal total = BigDecimal.ZERO;
        Map<String, BigDecimal> dimensions = new LinkedHashMap<>();
        List<SelectedAnswer> selectedAnswers = new java.util.ArrayList<>();
        for (EduPsychScaleRespVO.Question question : scale.getQuestions()) {
            EduPsychAssessmentSubmitReqVO.Answer answer = submitted.get(question.getId());
            if (answer == null) {
                if (Boolean.TRUE.equals(question.getRequired())) {
                    throw exception(PSYCH_ASSESSMENT_ANSWER_INVALID, "第 " + question.getQuestionNo() + " 题为必答题");
                }
                continue;
            }
            EduPsychScaleRespVO.Option selected = question.getOptions().stream()
                    .filter(option -> Objects.equals(option.getId(), answer.getOptionId())).findFirst()
                    .orElseThrow(() -> exception(PSYCH_ASSESSMENT_ANSWER_INVALID,
                            "第 " + question.getQuestionNo() + " 题选项无效"));
            total = total.add(selected.getScore());
            String dimension = StrUtil.blankToDefault(question.getDimensionCode(), "GENERAL");
            dimensions.merge(dimension, selected.getScore(), BigDecimal::add);
            selectedAnswers.add(new SelectedAnswer(question.getId(), selected.getId(), selected.getScore()));
        }
        return new ScoreResult(total, dimensions, selectedAnswers);
    }

    private EduStudentDO validateStudentAccess(Long studentId) {
        EduStudentDO student = studentId == null ? null : studentMapper.selectById(studentId);
        if (student == null || !Objects.equals(student.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(PSYCH_ASSESSMENT_STUDENT_DENIED);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && !scope.getStudentIds().contains(studentId)) {
            throw exception(PSYCH_ASSESSMENT_STUDENT_DENIED);
        }
        return student;
    }

    private EduPsychAssessmentDO validateReadable(Long id) {
        EduPsychAssessmentDO assessment = id == null ? null : assessmentMapper.selectById(id);
        if (assessment == null || !Objects.equals(assessment.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(PSYCH_ASSESSMENT_NOT_EXISTS);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && !scope.getStudentIds().contains(assessment.getStudentId())) {
            throw exception(PSYCH_ASSESSMENT_NOT_EXISTS);
        }
        return assessment;
    }

    private void createWarning(EduPsychAssessmentDO assessment, EduPsychScaleSaveReqVO.ResultRule resultRule) {
        EduPsychWarningDO warning = new EduPsychWarningDO();
        warning.setTenantId(assessment.getTenantId());
        warning.setSchoolId(assessment.getSchoolId());
        warning.setStudentId(assessment.getStudentId());
        warning.setSourceType(1);
        warning.setSourceId(assessment.getId());
        warning.setWarningLevel(resultRule.getRiskLevel());
        warning.setWarningReason(resultRule.getResultSummary().trim());
        warning.setWarningStatus(0);
        warning.setFollowUserId(0L);
        warningMapper.insert(warning);
    }

    private EduPsychAssessmentRespVO toResp(EduPsychAssessmentDO source, EduStudentDO student, String scaleName) {
        EduPsychAssessmentRespVO target = new EduPsychAssessmentRespVO();
        target.setId(source.getId());
        target.setAssessmentNo(source.getAssessmentNo());
        target.setSourceType(source.getSourceType());
        target.setSourceActionId(source.getSourceActionId());
        target.setAgentVersion(source.getAgentVersion());
        target.setStudentId(source.getStudentId());
        target.setStudentName(student == null ? "已删除学生" : student.getName());
        target.setStudentNo(student == null ? "" : student.getStudentNo());
        target.setScaleId(source.getScaleId());
        target.setScaleName(scaleName);
        target.setScaleVersion(source.getScaleVersion());
        target.setSubmitTime(source.getSubmitTime());
        target.setTotalScore(source.getTotalScore());
        target.setDimensionScores(parseDimensions(source.getDimensionScoresJson()));
        target.setRiskLevel(source.getRiskLevel());
        target.setWarningFlag(source.getWarningFlag());
        target.setResultSummary(source.getResultSummary());
        return target;
    }

    @SuppressWarnings("unchecked")
    private Map<String, BigDecimal> parseDimensions(String json) {
        if (StrUtil.isBlank(json)) return Map.of();
        Map<String, Object> raw = JsonUtils.parseObject(json, Map.class);
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        if (raw != null) raw.forEach((key, value) -> result.put(key, new BigDecimal(String.valueOf(value))));
        return result;
    }

    private record SelectedAnswer(Long questionId, Long optionId, BigDecimal score) {}
    private record ScoreResult(BigDecimal total, Map<String, BigDecimal> dimensions,
                               List<SelectedAnswer> answers) {}
}
