package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationCompleteReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationCreateReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychConsultationDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychConsultationLogDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychWarningDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychConsultationLogMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychConsultationMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychWarningMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_CONSULTATION_NOT_EXISTS;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_CONSULTATION_PRIVACY_DENIED;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_CONSULTATION_STATE_INVALID;

/**
 * 心理咨询个案服务。学生本人仅可见自己的诉求与公开摘要；家长不自动继承读取权。
 * Agent 产生的内容只允许来自 V2，且不能直接写入人工风险结论。
 */
@Service
public class EduPsychConsultationService {

    private static final DateTimeFormatter NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    @Resource private EduPsychConsultationMapper psychConsultationMapper;
    @Resource private EduPsychConsultationLogMapper psychConsultationLogMapper;
    @Resource private EduPsychWarningMapper psychWarningMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduManagementService managementService;

    public PageResult<EduPsychConsultationRespVO> getPage(EduPsychConsultationPageReqVO reqVO) {
        Access access = resolveAccess();
        PageResult<EduPsychConsultationDO> page = psychConsultationMapper.selectPage(reqVO,
                managementService.getCurrentSchoolId(), access.allSchool(), access.selfStudentId(),
                access.counselorMode(), access.userId());
        Set<Long> studentIds = page.getList().stream().map(EduPsychConsultationDO::getStudentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, EduStudentDO> students = studentIds.isEmpty() ? Map.of() : studentMapper.selectBatchIds(studentIds)
                .stream().collect(Collectors.toMap(EduStudentDO::getId, Function.identity()));
        boolean privateDetails = access.selfStudentId() == null;
        return new PageResult<>(page.getList().stream().map(item -> toResp(item,
                students.get(item.getStudentId()), privateDetails)).toList(), page.getTotal());
    }

    public EduPsychConsultationRespVO get(Long id) {
        Access access = resolveAccess();
        EduPsychConsultationDO consultation = validateReadable(id, access);
        boolean privateDetails = access.selfStudentId() == null;
        EduPsychConsultationRespVO response = toResp(consultation,
                studentMapper.selectById(consultation.getStudentId()), privateDetails);
        if (privateDetails) response.setLogs(psychConsultationLogMapper.selectByConsultationId(id));
        return response;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(EduPsychConsultationCreateReqVO reqVO) {
        Access access = resolveAccess();
        Long studentId;
        Long counselorUserId;
        if (access.selfStudentId() != null) {
            studentId = access.selfStudentId();
            counselorUserId = 0L; // 学生自助发起后由管理员分派
        } else {
            if (!access.counselorMode()) throw exception(PSYCH_CONSULTATION_PRIVACY_DENIED);
            studentId = reqVO.getStudentId();
            EduStudentDO student = validateStudent(studentId);
            EduDataScope scope = dataScopeService.resolveCurrent();
            if (!scope.isAllSchool() && !scope.getStudentIds().contains(student.getId())) {
                throw exception(PSYCH_CONSULTATION_PRIVACY_DENIED);
            }
            counselorUserId = scope.isAllSchool() && reqVO.getCounselorUserId() != null
                    ? reqVO.getCounselorUserId() : access.userId();
        }
        EduStudentDO student = validateStudent(studentId);
        EduPsychConsultationDO consultation = new EduPsychConsultationDO();
        consultation.setSchoolId(student.getSchoolId());
        consultation.setStudentId(student.getId());
        consultation.setCounselorId(counselorUserId);
        consultation.setConsultationNo("PC" + LocalDateTime.now().format(NO_TIME)
                + IdUtil.fastSimpleUUID().substring(0, 8).toUpperCase());
        consultation.setRequestTitle(reqVO.getRequestTitle().trim());
        consultation.setRequestContent(reqVO.getRequestContent().trim());
        consultation.setConsultationChannel(reqVO.getConsultationChannel());
        consultation.setConsultationStatus(0);
        consultation.setRiskLevel(0);
        consultation.setPrivacyLevel(reqVO.getPrivacyLevel());
        consultation.setCreatedByUserId(access.userId());
        consultation.setArchiveStatus(0);
        consultation.setAgentRuntimeVersion("");
        consultation.setAiAnalysisStatus(0);
        consultation.setHumanReviewUserId(0L);
        psychConsultationMapper.insert(consultation);
        insertLog(consultation, 0, 0, 1, "创建心理咨询请求");
        return consultation.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void assign(Long id, Long counselorUserId, String remark) {
        Access access = resolveAccess();
        if (!access.allSchool()) throw exception(PSYCH_CONSULTATION_PRIVACY_DENIED);
        EduPsychConsultationDO current = validateReadable(id, access);
        if (!Objects.equals(current.getConsultationStatus(), 0)) {
            throw exception(PSYCH_CONSULTATION_STATE_INVALID, "只有待开始个案可以分派");
        }
        EduPsychConsultationDO update = new EduPsychConsultationDO();
        update.setId(id); update.setCounselorId(counselorUserId);
        psychConsultationMapper.updateById(update);
        insertLog(current, 0, 0, 7, "分派咨询师：" + counselorUserId + "；" + StrUtil.blankToDefault(remark, ""));
    }

    @Transactional(rollbackFor = Exception.class)
    public void start(Long id) {
        EduPsychConsultationDO current = validateWritable(id);
        if (!Objects.equals(current.getConsultationStatus(), 0) || current.getCounselorId() == null
                || current.getCounselorId() <= 0) {
            throw exception(PSYCH_CONSULTATION_STATE_INVALID, "个案未分派或已经开始");
        }
        EduPsychConsultationDO update = new EduPsychConsultationDO();
        update.setId(id); update.setConsultationStatus(1); update.setSessionStartTime(LocalDateTime.now());
        psychConsultationMapper.updateById(update);
        insertLog(current, 0, 1, 2, "开始人工咨询");
    }

    @Transactional(rollbackFor = Exception.class)
    public void complete(EduPsychConsultationCompleteReqVO reqVO) {
        EduPsychConsultationDO current = validateWritable(reqVO.getId());
        if (!Objects.equals(current.getConsultationStatus(), 1)) {
            throw exception(PSYCH_CONSULTATION_STATE_INVALID, "只有进行中的个案可以完成");
        }
        EduPsychConsultationDO update = new EduPsychConsultationDO();
        update.setId(current.getId()); update.setConsultationStatus(2);
        update.setSessionEndTime(LocalDateTime.now()); update.setRiskLevel(reqVO.getRiskLevel());
        update.setEmotionTags(StrUtil.blankToDefault(reqVO.getEmotionTags(), "").trim());
        update.setCognitivePatternTags(StrUtil.blankToDefault(reqVO.getCognitivePatternTags(), "").trim());
        update.setBehaviorPatternTags(StrUtil.blankToDefault(reqVO.getBehaviorPatternTags(), "").trim());
        update.setDialogueSummary(reqVO.getDialogueSummary().trim());
        update.setInterventionStrategy(reqVO.getInterventionStrategy().trim());
        update.setStudentVisibleSummary(reqVO.getStudentVisibleSummary().trim());
        update.setTranscriptText(StrUtil.blankToDefault(reqVO.getTranscriptText(), "").trim());
        update.setNextStep(reqVO.getNextStep().trim());
        update.setAiAnalysisStatus(1); // 仅进入 Agent V2 待分析，不调用第一版
        update.setAgentRuntimeVersion("agent-v2");
        psychConsultationMapper.updateById(update);
        insertLog(current, 1, 2, 3, "完成人工咨询，等待 Agent V2 辅助分析与人工复核");
        if (reqVO.getRiskLevel() >= 2) createWarningIfAbsent(current, reqVO.getRiskLevel(),
                "心理咨询人工评估达到中高风险，需继续跟进");
    }

    @Transactional(rollbackFor = Exception.class)
    public void archive(Long id, String archiveSummary) {
        EduPsychConsultationDO current = validateWritable(id);
        if (!Objects.equals(current.getConsultationStatus(), 2)) {
            throw exception(PSYCH_CONSULTATION_STATE_INVALID, "只有已完成个案可以归档");
        }
        EduPsychConsultationDO update = new EduPsychConsultationDO();
        update.setId(id); update.setConsultationStatus(3); update.setArchiveStatus(1);
        update.setArchiveSummary(StrUtil.blankToDefault(archiveSummary, "").trim());
        psychConsultationMapper.updateById(update);
        insertLog(current, 2, 3, 4, "咨询个案归档");
    }

    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long id, String remark) {
        Access access = resolveAccess();
        EduPsychConsultationDO current = validateReadable(id, access);
        if (!Objects.equals(current.getConsultationStatus(), 0)) {
            throw exception(PSYCH_CONSULTATION_STATE_INVALID, "只有待开始个案可以取消");
        }
        if (access.selfStudentId() == null && !access.allSchool()
                && !Objects.equals(current.getCounselorId(), access.userId())) {
            throw exception(PSYCH_CONSULTATION_PRIVACY_DENIED);
        }
        EduPsychConsultationDO update = new EduPsychConsultationDO();
        update.setId(id); update.setConsultationStatus(4);
        psychConsultationMapper.updateById(update);
        insertLog(current, 0, 4, 5, StrUtil.blankToDefault(remark, "取消咨询"));
    }

    private EduPsychConsultationDO validateWritable(Long id) {
        Access access = resolveAccess();
        if (access.selfStudentId() != null || !access.counselorMode()) {
            throw exception(PSYCH_CONSULTATION_PRIVACY_DENIED);
        }
        EduPsychConsultationDO current = validateReadable(id, access);
        if (!access.allSchool() && !Objects.equals(current.getCounselorId(), access.userId())) {
            throw exception(PSYCH_CONSULTATION_PRIVACY_DENIED);
        }
        return current;
    }

    private EduPsychConsultationDO validateReadable(Long id, Access access) {
        EduPsychConsultationDO current = id == null ? null : psychConsultationMapper.selectById(id);
        if (current == null || !Objects.equals(current.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(PSYCH_CONSULTATION_NOT_EXISTS);
        }
        if (access.selfStudentId() != null && !Objects.equals(current.getStudentId(), access.selfStudentId())) {
            throw exception(PSYCH_CONSULTATION_NOT_EXISTS);
        }
        if (access.selfStudentId() == null && !access.allSchool()
                && (!access.counselorMode() || !Objects.equals(current.getCounselorId(), access.userId()))) {
            throw exception(PSYCH_CONSULTATION_NOT_EXISTS);
        }
        return current;
    }

    private Access resolveAccess() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        if (userId == null) throw exception(PSYCH_CONSULTATION_PRIVACY_DENIED);
        EduStudentDO self = studentMapper.selectByUserId(userId);
        if (self != null && Objects.equals(self.getSchoolId(), managementService.getCurrentSchoolId())) {
            return new Access(userId, self.getId(), false, false);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        return new Access(userId, null, scope.isAllSchool(), scope.isContentManagementAllowed());
    }

    private EduStudentDO validateStudent(Long studentId) {
        EduStudentDO student = studentId == null ? null : studentMapper.selectById(studentId);
        if (student == null || !Objects.equals(student.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(PSYCH_CONSULTATION_PRIVACY_DENIED);
        }
        return student;
    }

    private void createWarningIfAbsent(EduPsychConsultationDO consultation, Integer level, String reason) {
        if (psychWarningMapper.selectBySource(3, consultation.getId()) != null) return;
        EduPsychWarningDO warning = new EduPsychWarningDO();
        warning.setTenantId(TenantContextHolder.getRequiredTenantId());
        warning.setSchoolId(consultation.getSchoolId()); warning.setStudentId(consultation.getStudentId());
        warning.setSourceType(3); warning.setSourceId(consultation.getId());
        warning.setWarningLevel(level); warning.setWarningReason(reason);
        warning.setWarningStatus(0); warning.setFollowUserId(0L);
        psychWarningMapper.insert(warning);
    }

    private void insertLog(EduPsychConsultationDO consultation, int before, int after, int action, String remark) {
        EduPsychConsultationLogDO log = new EduPsychConsultationLogDO();
        log.setTenantId(TenantContextHolder.getRequiredTenantId());
        log.setSchoolId(consultation.getSchoolId()); log.setConsultationId(consultation.getId());
        log.setOperatorUserId(SecurityFrameworkUtils.getLoginUserId());
        log.setBeforeStatus(before); log.setAfterStatus(after); log.setActionType(action);
        log.setRemark(StrUtil.blankToDefault(remark, "")); log.setOperationTime(LocalDateTime.now());
        psychConsultationLogMapper.insert(log);
    }

    private EduPsychConsultationRespVO toResp(EduPsychConsultationDO source, EduStudentDO student,
                                               boolean privateDetails) {
        EduPsychConsultationRespVO target = new EduPsychConsultationRespVO();
        target.setId(source.getId()); target.setStudentId(source.getStudentId());
        target.setStudentName(student == null ? "已删除学生" : student.getName());
        target.setStudentNo(student == null ? "" : student.getStudentNo());
        target.setCounselorUserId(source.getCounselorId()); target.setConsultationNo(source.getConsultationNo());
        target.setRequestTitle(source.getRequestTitle()); target.setRequestContent(source.getRequestContent());
        target.setConsultationChannel(source.getConsultationChannel());
        target.setConsultationStatus(source.getConsultationStatus());
        target.setSessionStartTime(source.getSessionStartTime()); target.setSessionEndTime(source.getSessionEndTime());
        target.setRiskLevel(source.getRiskLevel()); target.setPrivacyLevel(source.getPrivacyLevel());
        target.setStudentVisibleSummary(source.getStudentVisibleSummary()); target.setPrivateDetailsVisible(privateDetails);
        if (privateDetails) {
            target.setEmotionTags(source.getEmotionTags()); target.setCognitivePatternTags(source.getCognitivePatternTags());
            target.setBehaviorPatternTags(source.getBehaviorPatternTags());
            target.setInterventionStrategy(source.getInterventionStrategy()); target.setDialogueSummary(source.getDialogueSummary());
            target.setTranscriptText(source.getTranscriptText()); target.setArchiveStatus(source.getArchiveStatus());
            target.setArchiveSummary(source.getArchiveSummary()); target.setAiInsight(source.getAiInsight());
            target.setAgentRuntimeVersion(source.getAgentRuntimeVersion()); target.setAiAnalysisStatus(source.getAiAnalysisStatus());
            target.setAiAnalysisJson(source.getAiAnalysisJson()); target.setNextStep(source.getNextStep());
        }
        return target;
    }

    private record Access(Long userId, Long selfStudentId, boolean allSchool, boolean counselorMode) {}
}
