package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.hutool.json.JSONUtil;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.*;
import cn.iocoder.yudao.module.ai.dal.mysql.knowledge.AiKnowledgeSegmentMapper;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeDocumentService;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentIdentityService;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

import java.util.*;

/** 小批量补齐缺失向量引用，不删除原分段、不重建已有向量、不自动更换模型。 */
@Service
@Slf4j
public class EducationAgentV2VectorIndexService {
    private static final String QUERY_PERMISSION = "ai:knowledge:query";
    private static final String UPDATE_PERMISSION = "ai:knowledge:update";
    @Resource private AiKnowledgeService knowledgeService;
    @Resource private AiKnowledgeDocumentService documentService;
    @Resource private AiKnowledgeSegmentMapper segmentMapper;
    @Resource private AiModelService modelService;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EducationAgentIdentityService identityService;
    @Resource private PermissionApi permissionApi;

    public record Coverage(Long knowledgeId, long enabledSegments, long referencedSegments, long missingSegments) { }
    public record Item(Long segmentId, String status) { }
    public record RepairResult(List<Item> items, long nextAfterId, Coverage coverage) { }

    private AiKnowledgeDO authorize(Long knowledgeId, String permission) {
        if (TenantContextHolder.getTenantId() == null) throw new ServiceException(403, "缺少租户上下文");
        var identity = identityService.resolveCurrent();
        if (identity == null || identity.userId() == null
                || identity.audience() != EducationAgentIdentityService.Audience.STAFF) {
            throw new ServiceException(403, "学生和家长不能维护知识索引");
        }
        if (!permissionApi.hasAnyPermissions(identity.userId(), permission)) {
            throw new ServiceException(403, "缺少当前知识索引操作权限");
        }
        var scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() || !scope.isContentManagementAllowed()) {
            throw new ServiceException(403, "仅学校内容管理员可维护学校知识索引");
        }
        var knowledge = knowledgeService.validateKnowledgeExists(knowledgeId);
        if (!Objects.equals(knowledge.getStatus(), 0)) throw new ServiceException(409, "知识库已停用");
        return knowledge;
    }

    public Coverage coverage(Long knowledgeId) {
        authorize(knowledgeId, QUERY_PERMISSION);
        return loadCoverage(knowledgeId);
    }

    /** 调用方必须刚刚完成相应读/写权限复核；修复响应不额外授予独立查询能力。 */
    private Coverage loadCoverage(Long knowledgeId) {
        // 这是数据库引用完整性，不据此宣称向量服务在线或每个远端point都存在。
        var counts = segmentMapper.selectVectorCoverage(knowledgeId, TenantContextHolder.getTenantId());
        return new Coverage(knowledgeId, counts.enabledSegments(), counts.enabledSegments() - counts.missingSegments(), counts.missingSegments());
    }

    public RepairResult repair(Long knowledgeId, long afterId, int limit) {
        if (afterId < 0 || limit < 1 || limit > 20) throw new ServiceException(400, "批次范围无效");
        var knowledge = authorize(knowledgeId, UPDATE_PERMISSION);
        List<AiKnowledgeSegmentDO> rows = segmentMapper.selectMissingVectorBatch(knowledgeId, afterId, limit);
        if (rows.isEmpty()) {
            authorize(knowledgeId, UPDATE_PERMISSION);
            return new RepairResult(List.of(), afterId, loadCoverage(knowledgeId));
        }
        VectorStore store;
        try {
            store = modelService.getOrCreateVectorStore(knowledge.getEmbeddingModelId(), Map.of(
                    "knowledgeId", String.class, "documentId", String.class, "segmentId", String.class, "tenantId", String.class));
        } catch (RuntimeException error) {
            log.warn("[repairMissingVector][向量模型初始化失败: {}]", error.getClass().getSimpleName());
            throw new ServiceException(503, "向量模型或向量库暂不可用，未修改分段，请稍后重试");
        }
        List<Item> items = new ArrayList<>();
        for (var row : rows) {
            var currentKnowledge = authorize(knowledgeId, UPDATE_PERMISSION);
            if (!Objects.equals(currentKnowledge.getEmbeddingModelId(), knowledge.getEmbeddingModelId())) {
                throw new ServiceException(409, "向量模型配置发生变化，请重新检查覆盖率后重试");
            }
            var doc = documentService.getKnowledgeDocument(row.getDocumentId());
            if (doc == null || !Objects.equals(doc.getStatus(), 0) || !Objects.equals(doc.getKnowledgeId(), knowledgeId)) {
                items.add(new Item(row.getId(), "SKIPPED_CHANGED"));
                continue;
            }
            String newId = UUID.randomUUID().toString();
            boolean attaching = false;
            boolean recheckingAuthorization = false;
            try {
                store.add(List.of(new Document(newId, row.getContent(), metadata(row, doc))));
                // 外部调用可能耗时；返回后重新计算登录身份、功能权限和学校范围。
                // 这不是与权限变更事务的线性一致承诺，后续挂接仍由原有CAS保护。
                recheckingAuthorization = true;
                authorize(knowledgeId, UPDATE_PERMISSION);
                recheckingAuthorization = false;
                // 写远端成功之后再CAS挂接；内容被改、撤回、并发修复均不能覆盖新状态。
                attaching = true;
                if (segmentMapper.attachMissingVector(row, newId, knowledge.getEmbeddingModelId()) == 1) {
                    items.add(new Item(row.getId(), "INDEXED"));
                } else {
                    items.add(new Item(row.getId(), cleanup(store, newId) ? "SKIPPED_CHANGED" : "CLEANUP_PENDING"));
                }
            } catch (RuntimeException error) {
                log.warn("[repairMissingVector][分段({})补齐失败: {}]", row.getId(), error.getClass().getSimpleName());
                if (recheckingAuthorization) {
                    // 尚未尝试挂接，只清理本轮新UUID。更早批次已成功的引用/原文不回滚。
                    cleanup(store, newId);
                    throw error;
                }
                if (attaching) {
                    // 网络错误可能发生在数据库已提交之后；不能删除已经挂接的向量。
                    try {
                        var current = segmentMapper.selectById(row.getId());
                        if (current != null && Objects.equals(current.getVectorId(), newId)) {
                            items.add(new Item(row.getId(), "INDEXED"));
                            continue;
                        }
                    } catch (RuntimeException uncertain) {
                        log.warn("[repairMissingVector][向量({})提交状态未知，待核查]", newId);
                        items.add(new Item(row.getId(), "CLEANUP_PENDING"));
                        continue;
                    }
                }
                items.add(new Item(row.getId(), cleanup(store, newId) ? "FAILED" : "CLEANUP_PENDING"));
            }
        }
        authorize(knowledgeId, UPDATE_PERMISSION);
        return new RepairResult(List.copyOf(items), rows.getLast().getId(), loadCoverage(knowledgeId));
    }

    private boolean cleanup(VectorStore store, String newId) {
        try { store.delete(List.of(newId)); return true; }
        catch (RuntimeException error) {
            log.warn("[repairMissingVector][未挂接的新增向量({})待清理: {}]", newId, error.getClass().getSimpleName());
            return false;
        }
    }

    private Map<String, Object> metadata(AiKnowledgeSegmentDO row, AiKnowledgeDocumentDO doc) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("tenantId", TenantContextHolder.getTenantId().toString());
        metadata.put("knowledgeId", row.getKnowledgeId().toString());
        metadata.put("documentId", row.getDocumentId().toString());
        metadata.put("segmentId", row.getId().toString());
        metadata.put("scopeType", String.valueOf(doc.getScopeType()));
        metadata.put("semester", String.valueOf(Objects.requireNonNullElse(doc.getSemester(), 0)));
        metadata.put("materialType", Objects.requireNonNullElse(doc.getMaterialType(), "OTHER"));
        metadata.put("campusIds", JSONUtil.toJsonStr(Objects.requireNonNullElse(doc.getCampusIds(), List.of())));
        metadata.put("gradeIds", JSONUtil.toJsonStr(Objects.requireNonNullElse(doc.getGradeIds(), List.of())));
        metadata.put("classIds", JSONUtil.toJsonStr(Objects.requireNonNullElse(doc.getClassIds(), List.of())));
        metadata.put("subjectIds", JSONUtil.toJsonStr(Objects.requireNonNullElse(doc.getSubjectIds(), List.of())));
        metadata.put("curriculumGradeIds", JSONUtil.toJsonStr(Objects.requireNonNullElse(doc.getCurriculumGradeIds(), List.of())));
        return metadata;
    }
}
