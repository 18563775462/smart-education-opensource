package cn.iocoder.yudao.module.ai.service.education;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.module.ai.controller.admin.knowledge.vo.knowledge.AiKnowledgeDocumentCreateReqVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentAttachmentDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDocumentDO;
import cn.iocoder.yudao.module.ai.dal.mysql.education.AiEducationAgentAttachmentMapper;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeDocumentService;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeService;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.EDUCATION_ATTACHMENT_NOT_EXISTS;

/**
 * 教育 Agent 附件与知识库之间的受控桥接。
 *
 * <p>只允许当前登录人把自己上传、且已解析出文字的附件写入当前租户内已启用的知识库；
 * 图片附件不在这里做 OCR，避免重复识别和不可审计内容。</p>
 */
@Service
public class EducationAgentKnowledgeService {

    private static final int MAX_TITLE_LENGTH = 200;
    private static final int DEFAULT_SEGMENT_MAX_TOKENS = 800;

    @Resource private AiEducationAgentAttachmentMapper attachmentMapper;
    @Resource private AiKnowledgeService knowledgeService;
    @Resource private AiKnowledgeDocumentService documentService;
    @Resource private EduDataScopeService dataScopeService;

    public record KnowledgeBaseOption(Long id, String name, String description) { }

    public List<KnowledgeBaseOption> listEnabledKnowledgeBases() {
        return knowledgeService.getKnowledgeSimpleListByStatus(CommonStatusEnum.ENABLE.getStatus()).stream()
                .map(item -> new KnowledgeBaseOption(item.getId(), item.getName(), item.getDescription()))
                .toList();
    }

    public Long ingestAttachment(Long attachmentId, Long knowledgeId, String title, Long userId) {
        List<AiEducationAgentAttachmentDO> owned = attachmentMapper
                .selectListByIdsAndUser(List.of(attachmentId), userId);
        if (owned.size() != 1) {
            throw exception(EDUCATION_ATTACHMENT_NOT_EXISTS);
        }
        AiEducationAgentAttachmentDO attachment = owned.getFirst();
        if (AiEducationAgentAttachmentDO.KIND_IMAGE.equals(attachment.getKind())) {
            throw new IllegalArgumentException("图片附件暂不支持直接存入知识库，请上传 PDF、Word、文本类文档");
        }
        String content = StrUtil.trim(attachment.getExtractedText());
        if (StrUtil.isBlank(content)) {
            throw new IllegalArgumentException("该附件没有可入库的文字内容，请确认文件可正常解析");
        }
        AiKnowledgeDO knowledge = knowledgeService.validateKnowledgeExists(knowledgeId);
        if (!CommonStatusEnum.ENABLE.getStatus().equals(knowledge.getStatus())) {
            throw new IllegalArgumentException("所选知识库未启用");
        }

        String name = StrUtil.blankToDefault(StrUtil.trim(title),
                FileUtil.mainName(attachment.getName()) + "（附件入库）");
        AiKnowledgeDocumentCreateReqVO request = new AiKnowledgeDocumentCreateReqVO();
        request.setKnowledgeId(knowledgeId);
        request.setName(StrUtil.maxLength(name, MAX_TITLE_LENGTH));
        request.setSegmentMaxTokens(DEFAULT_SEGMENT_MAX_TOKENS);
        request.setMaterialType("OTHER");
        applyVisibilityScope(request);
        return documentService.createKnowledgeDocumentFromContent(request, content);
    }

    /**
     * 教师不能发布全校文档；按当前账号的真实班级/年级/校区范围设置可见范围。
     * 学校管理员仍保持全校可见。
     */
    private void applyVisibilityScope(AiKnowledgeDocumentCreateReqVO request) {
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (scope.isAllSchool()) {
            request.setScopeType(AiKnowledgeDocumentDO.SCOPE_SCHOOL);
            return;
        }
        request.setScopeType(AiKnowledgeDocumentDO.SCOPE_CUSTOM);
        if (!scope.getClassIds().isEmpty()) {
            request.setClassIds(new ArrayList<>(scope.getClassIds()));
            return;
        }
        if (!scope.getGradeIds().isEmpty()) {
            request.setGradeIds(new ArrayList<>(scope.getGradeIds()));
            return;
        }
        if (!scope.getCampusIds().isEmpty()) {
            request.setCampusIds(new ArrayList<>(scope.getCampusIds()));
            return;
        }
        throw new IllegalArgumentException("当前账号没有可用于知识文档的班级、年级或校区范围");
    }
}
