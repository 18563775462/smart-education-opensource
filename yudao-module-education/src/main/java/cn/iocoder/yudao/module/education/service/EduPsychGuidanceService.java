package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychGuidanceAuditReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychGuidancePageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychGuidanceRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychGuidanceSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychGuidanceAuditLogDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychGuidanceDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychGuidanceAuditLogMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychGuidanceMapper;
import jakarta.annotation.Resource;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_GUIDANCE_NOT_EXISTS;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_GUIDANCE_STATE_INVALID;

/**
 * 心理指导内容服务。只有人工审核通过并发布的内容才允许进入 Agent V2 RAG。
 */
@Service
public class EduPsychGuidanceService {

    private static final int AUDIT_DRAFT = 0;
    private static final int AUDIT_PENDING = 1;
    private static final int AUDIT_APPROVED = 2;
    private static final int PUBLISH_UNPUBLISHED = 0;
    private static final int PUBLISH_PUBLISHED = 1;
    private static final int PUBLISH_OFFLINE = 2;

    @Resource private EduPsychGuidanceMapper psychGuidanceMapper;
    @Resource private EduPsychGuidanceAuditLogMapper psychGuidanceAuditLogMapper;
    @Resource private EduManagementService managementService;

    public PageResult<EduPsychGuidanceRespVO> getPage(EduPsychGuidancePageReqVO reqVO) {
        PageResult<EduPsychGuidanceDO> page = psychGuidanceMapper.selectPage(reqVO,
                managementService.getCurrentSchoolId());
        return new PageResult<>(page.getList().stream().map(this::toResp).toList(), page.getTotal());
    }

    public EduPsychGuidanceRespVO get(Long id) {
        EduPsychGuidanceDO guidance = validateExists(id);
        EduPsychGuidanceRespVO response = toResp(guidance);
        response.setAuditLogs(psychGuidanceAuditLogMapper.selectByGuidanceId(id));
        return response;
    }

    /** Agent V2 的候选语料接口只暴露已审核且仍在线的内容。 */
    public List<EduPsychGuidanceRespVO> getPublished(Integer targetStage, String topicCategory,
                                                      String keyword, Integer limit) {
        return psychGuidanceMapper.selectPublished(managementService.getCurrentSchoolId(), targetStage,
                topicCategory, keyword, limit).stream().map(this::toResp).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public Long save(EduPsychGuidanceSaveReqVO reqVO) {
        EduPsychGuidanceDO target;
        if (reqVO.getId() == null) {
            target = new EduPsychGuidanceDO();
            target.setSchoolId(managementService.getCurrentSchoolId());
            target.setVersionNo(1);
            target.setAuditStatus(AUDIT_DRAFT);
            target.setAuditRemark("");
            target.setAuditorUserId(0L);
            target.setPublishStatus(PUBLISH_UNPUBLISHED);
            target.setPublishedByUserId(0L);
            target.setRagSyncStatus(0);
            target.setRagDocumentId(0L);
            copyAndSanitize(reqVO, target);
            psychGuidanceMapper.insert(target);
            return target.getId();
        }
        EduPsychGuidanceDO current = validateExists(reqVO.getId());
        if (Objects.equals(current.getPublishStatus(), PUBLISH_PUBLISHED)
                || Objects.equals(current.getAuditStatus(), AUDIT_PENDING)) {
            throw exception(PSYCH_GUIDANCE_STATE_INVALID, "已发布或审核中的内容不能直接修改，请先下线或等待审核");
        }
        target = new EduPsychGuidanceDO();
        target.setId(current.getId());
        target.setVersionNo(Math.max(current.getVersionNo() == null ? 1 : current.getVersionNo(), 1) + 1);
        target.setAuditStatus(AUDIT_DRAFT);
        target.setAuditRemark("");
        target.setAuditorUserId(0L);
        target.setAuditTime(null);
        target.setPublishStatus(PUBLISH_UNPUBLISHED);
        target.setRagSyncStatus(0);
        copyAndSanitize(reqVO, target);
        psychGuidanceMapper.updateById(target);
        return target.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void submitAudit(Long id) {
        EduPsychGuidanceDO current = validateExists(id);
        if (Objects.equals(current.getPublishStatus(), PUBLISH_PUBLISHED)
                || !(Objects.equals(current.getAuditStatus(), AUDIT_DRAFT)
                || Objects.equals(current.getAuditStatus(), 3))) {
            throw exception(PSYCH_GUIDANCE_STATE_INVALID, "只有草稿或已驳回内容可以提交审核");
        }
        updateState(current, AUDIT_PENDING, PUBLISH_UNPUBLISHED, 0, "");
        insertLog(current, 1, AUDIT_PENDING, "提交审核");
    }

    @Transactional(rollbackFor = Exception.class)
    public void audit(EduPsychGuidanceAuditReqVO reqVO) {
        EduPsychGuidanceDO current = validateExists(reqVO.getId());
        if (!Objects.equals(current.getAuditStatus(), AUDIT_PENDING)) {
            throw exception(PSYCH_GUIDANCE_STATE_INVALID, "只有待审核内容可以执行审核");
        }
        EduPsychGuidanceDO update = new EduPsychGuidanceDO();
        update.setId(current.getId());
        update.setAuditStatus(reqVO.getResult());
        update.setAuditRemark(reqVO.getRemark().trim());
        update.setAuditorUserId(currentUserId());
        update.setAuditTime(LocalDateTime.now());
        update.setPublishStatus(PUBLISH_UNPUBLISHED);
        update.setRagSyncStatus(0);
        psychGuidanceMapper.updateById(update);
        insertLog(current, Objects.equals(reqVO.getResult(), AUDIT_APPROVED) ? 2 : 3,
                reqVO.getResult(), reqVO.getRemark().trim());
    }

    @Transactional(rollbackFor = Exception.class)
    public void publish(Long id) {
        EduPsychGuidanceDO current = validateExists(id);
        if (!Objects.equals(current.getAuditStatus(), AUDIT_APPROVED)
                || Objects.equals(current.getPublishStatus(), PUBLISH_PUBLISHED)) {
            throw exception(PSYCH_GUIDANCE_STATE_INVALID, "只有审核通过且尚未发布的内容可以发布");
        }
        EduPsychGuidanceDO update = new EduPsychGuidanceDO();
        update.setId(current.getId());
        update.setPublishStatus(PUBLISH_PUBLISHED);
        update.setPublishedByUserId(currentUserId());
        update.setPublishedTime(LocalDateTime.now());
        update.setRagSyncStatus(1); // Agent V2 的同步任务只消费此状态
        psychGuidanceMapper.updateById(update);
        insertLog(current, 4, current.getAuditStatus(), "发布并进入 Agent V2 RAG 待同步队列");
    }

    @Transactional(rollbackFor = Exception.class)
    public void offline(Long id) {
        EduPsychGuidanceDO current = validateExists(id);
        if (!Objects.equals(current.getPublishStatus(), PUBLISH_PUBLISHED)) {
            throw exception(PSYCH_GUIDANCE_STATE_INVALID, "只有已发布内容可以下线");
        }
        EduPsychGuidanceDO update = new EduPsychGuidanceDO();
        update.setId(current.getId());
        update.setPublishStatus(PUBLISH_OFFLINE);
        update.setRagSyncStatus(1); // V2 同步器据此删除/禁用向量文档
        psychGuidanceMapper.updateById(update);
        insertLog(current, 5, current.getAuditStatus(), "内容下线并等待从 Agent V2 RAG 移除");
    }

    public void delete(Long id) {
        EduPsychGuidanceDO current = validateExists(id);
        if (Objects.equals(current.getPublishStatus(), PUBLISH_PUBLISHED)
                || Objects.equals(current.getAuditStatus(), AUDIT_PENDING)) {
            throw exception(PSYCH_GUIDANCE_STATE_INVALID, "已发布或审核中的内容不能删除");
        }
        psychGuidanceMapper.deleteById(id);
    }

    private void updateState(EduPsychGuidanceDO current, int auditStatus, int publishStatus,
                             int ragSyncStatus, String auditRemark) {
        EduPsychGuidanceDO update = new EduPsychGuidanceDO();
        update.setId(current.getId());
        update.setAuditStatus(auditStatus);
        update.setPublishStatus(publishStatus);
        update.setRagSyncStatus(ragSyncStatus);
        update.setAuditRemark(auditRemark);
        psychGuidanceMapper.updateById(update);
    }

    private void insertLog(EduPsychGuidanceDO current, int action, int afterAuditStatus, String remark) {
        EduPsychGuidanceAuditLogDO log = new EduPsychGuidanceAuditLogDO();
        log.setTenantId(TenantContextHolder.getRequiredTenantId());
        log.setSchoolId(current.getSchoolId());
        log.setGuidanceId(current.getId());
        log.setOperatorUserId(currentUserId());
        log.setActionType(action);
        log.setBeforeAuditStatus(current.getAuditStatus());
        log.setAfterAuditStatus(afterAuditStatus);
        log.setRemark(StrUtil.blankToDefault(remark, ""));
        log.setOperationTime(LocalDateTime.now());
        psychGuidanceAuditLogMapper.insert(log);
    }

    private EduPsychGuidanceDO validateExists(Long id) {
        EduPsychGuidanceDO guidance = id == null ? null : psychGuidanceMapper.selectById(id);
        if (guidance == null || !Objects.equals(guidance.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(PSYCH_GUIDANCE_NOT_EXISTS);
        }
        return guidance;
    }

    private void copyAndSanitize(EduPsychGuidanceSaveReqVO source, EduPsychGuidanceDO target) {
        target.setTitle(source.getTitle().trim());
        target.setTopicCategory(source.getTopicCategory().trim());
        target.setContent(cleanHtml(source.getContent()));
        if (Jsoup.parse(target.getContent()).text().isBlank()) {
            throw exception(PSYCH_GUIDANCE_STATE_INVALID, "指导内容不能为空");
        }
        target.setSummary(source.getSummary().trim());
        target.setKeywords(StrUtil.blankToDefault(source.getKeywords(), "").trim());
        target.setSourceName(StrUtil.blankToDefault(source.getSourceName(), "").trim());
        target.setSourceUrl(StrUtil.blankToDefault(source.getSourceUrl(), "").trim());
        target.setTargetStage(source.getTargetStage());
    }

    private String cleanHtml(String content) {
        Safelist safelist = Safelist.relaxed()
                .addTags("table", "thead", "tbody", "tfoot", "tr", "th", "td", "span")
                .addAttributes(":all", "class")
                .addAttributes("a", "target")
                .addProtocols("img", "src", "data");
        return Jsoup.clean(content, safelist);
    }

    private long currentUserId() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        return userId == null ? 0L : userId;
    }

    private EduPsychGuidanceRespVO toResp(EduPsychGuidanceDO source) {
        EduPsychGuidanceRespVO target = new EduPsychGuidanceRespVO();
        target.setId(source.getId()); target.setTitle(source.getTitle());
        target.setTopicCategory(source.getTopicCategory()); target.setContent(source.getContent());
        target.setSummary(source.getSummary()); target.setKeywords(source.getKeywords());
        target.setSourceName(source.getSourceName()); target.setSourceUrl(source.getSourceUrl());
        target.setTargetStage(source.getTargetStage()); target.setVersionNo(source.getVersionNo());
        target.setAuditStatus(source.getAuditStatus()); target.setAuditRemark(source.getAuditRemark());
        target.setAuditorUserId(source.getAuditorUserId()); target.setAuditTime(source.getAuditTime());
        target.setPublishStatus(source.getPublishStatus()); target.setPublishedByUserId(source.getPublishedByUserId());
        target.setPublishedTime(source.getPublishedTime()); target.setRagSyncStatus(source.getRagSyncStatus());
        target.setRagDocumentId(source.getRagDocumentId()); target.setCreateTime(source.getCreateTime());
        return target;
    }
}
