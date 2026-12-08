package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDocumentDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.dal.mysql.knowledge.AiKnowledgeDocumentMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.knowledge.AiKnowledgeMapper;
import cn.iocoder.yudao.module.ai.enums.model.AiModelTypeEnum;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeSegmentService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychGuidanceDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychGuidanceMapper;
import cn.iocoder.yudao.module.education.service.EduPsychGuidanceService;
import jakarta.annotation.Resource;
import org.jsoup.Jsoup;
import org.springframework.ai.tokenizer.TokenCountEstimator;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/** 将人工审核并发布的心理指导同步到 Agent V2 向量知识库。 */
@Service
public class EducationAgentV2PsychGuidanceRagService {

    public static final String KNOWLEDGE_NAME = "心理服务 Agent V2 知识库";
    public static final String MATERIAL_TYPE = "PSYCHOLOGY_GUIDANCE";

    @Resource private EduPsychGuidanceService guidanceService;
    @Resource private EduPsychGuidanceMapper guidanceMapper;
    @Resource private AiKnowledgeMapper knowledgeMapper;
    @Resource private AiKnowledgeDocumentMapper documentMapper;
    @Resource private AiKnowledgeSegmentService segmentService;
    @Resource private AiModelService modelService;
    @Resource private TokenCountEstimator tokenCountEstimator;

    public Long sync(Long guidanceId) {
        guidanceService.get(guidanceId); // 学校范围校验
        EduPsychGuidanceDO guidance = guidanceMapper.selectById(guidanceId);
        try {
            Long documentId = Objects.equals(guidance.getPublishStatus(), 1)
                    && Objects.equals(guidance.getAuditStatus(), 2)
                    ? upsertPublished(guidance) : disableDocument(guidance);
            guidanceMapper.updateById(new EduPsychGuidanceDO().setId(guidanceId)
                    .setRagSyncStatus(2).setRagDocumentId(documentId == null ? 0L : documentId));
            return documentId == null ? 0L : documentId;
        } catch (RuntimeException exception) {
            guidanceMapper.updateById(new EduPsychGuidanceDO().setId(guidanceId).setRagSyncStatus(3));
            throw exception;
        }
    }

    private Long upsertPublished(EduPsychGuidanceDO guidance) {
        String content = buildContent(guidance);
        AiKnowledgeDocumentDO document = guidance.getRagDocumentId() == null || guidance.getRagDocumentId() <= 0
                ? null : documentMapper.selectById(guidance.getRagDocumentId());
        if (document == null) {
            document = new AiKnowledgeDocumentDO()
                    .setKnowledgeId(getOrCreateKnowledge().getId())
                    .setName(guidance.getTitle()).setUrl("psych-guidance://" + guidance.getId())
                    .setContent(content).setContentLength(content.length())
                    .setTokens(tokenCountEstimator.estimate(content)).setSegmentMaxTokens(600)
                    .setRetrievalCount(0).setStatus(CommonStatusEnum.ENABLE.getStatus())
                    .setScopeType(AiKnowledgeDocumentDO.SCOPE_SCHOOL)
                    .setCampusIds(List.of()).setGradeIds(List.of()).setClassIds(List.of())
                    .setSubjectIds(List.of()).setCurriculumGradeIds(List.of())
                    .setMaterialType(MATERIAL_TYPE).setLessonName(guidance.getTopicCategory());
            documentMapper.insert(document);
        } else {
            segmentService.deleteKnowledgeSegmentByDocumentId(document.getId());
            document.setName(guidance.getTitle()).setContent(content).setContentLength(content.length())
                    .setTokens(tokenCountEstimator.estimate(content))
                    .setStatus(CommonStatusEnum.ENABLE.getStatus()).setMaterialType(MATERIAL_TYPE)
                    .setLessonName(guidance.getTopicCategory());
            documentMapper.updateById(document);
        }
        segmentService.createKnowledgeSegmentBySplitContentAsync(document.getId(), content);
        return document.getId();
    }

    private Long disableDocument(EduPsychGuidanceDO guidance) {
        Long documentId = guidance.getRagDocumentId();
        if (documentId == null || documentId <= 0) return 0L;
        AiKnowledgeDocumentDO document = documentMapper.selectById(documentId);
        if (document != null) {
            documentMapper.updateById(new AiKnowledgeDocumentDO().setId(documentId)
                    .setStatus(CommonStatusEnum.DISABLE.getStatus()));
            segmentService.deleteKnowledgeSegmentByDocumentId(documentId);
        }
        return documentId;
    }

    private AiKnowledgeDO getOrCreateKnowledge() {
        AiKnowledgeDO knowledge = knowledgeMapper.selectOne(AiKnowledgeDO::getName, KNOWLEDGE_NAME);
        if (knowledge != null) return knowledge;
        AiModelDO embedding = modelService.getRequiredDefaultModel(AiModelTypeEnum.EMBEDDING.getType());
        knowledge = new AiKnowledgeDO().setName(KNOWLEDGE_NAME)
                .setDescription("仅收录当前学校人工审核并发布的心理指导，供 Agent V2 Agentic RAG 使用")
                .setEmbeddingModelId(embedding.getId()).setEmbeddingModel(embedding.getModel())
                .setTopK(10).setSimilarityThreshold(0.3).setStatus(CommonStatusEnum.ENABLE.getStatus());
        knowledgeMapper.insert(knowledge);
        return knowledge;
    }

    private String buildContent(EduPsychGuidanceDO source) {
        return "标题：" + source.getTitle() + "\n"
                + "主题：" + source.getTopicCategory() + "\n"
                + "摘要：" + source.getSummary() + "\n"
                + "关键词：" + source.getKeywords() + "\n"
                + "适用学段：" + source.getTargetStage() + "\n"
                + "正文：" + Jsoup.parse(source.getContent()).text() + "\n"
                + "来源：" + source.getSourceName();
    }
}
