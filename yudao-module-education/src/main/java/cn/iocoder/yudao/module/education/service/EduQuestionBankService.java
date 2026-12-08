package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.DigestUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.infra.api.file.FileApi;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import cn.iocoder.yudao.module.system.api.user.dto.AdminUserRespDTO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;

import jakarta.annotation.Resource;
import java.math.BigDecimal;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

/** 知识点、题库与题目业务。所有入口都在服务端重新校验任教学科和年级。 */
@Service
public class EduQuestionBankService {

    private static final String PUBLIC_BANK_MAINTAIN_PERMISSION =
            "edu:analysis:question-bank:public-maintain";

    @Resource private EduKnowledgePointMapper knowledgePointMapper;
    @Resource private EduQuestionBankMapper questionBankMapper;
    @Resource private EduQuestionMapper questionMapper;
    @Resource private EduQuestionKnowledgeRelMapper relationMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduGradeMapper gradeMapper;
    @Resource private EduManagementService managementService;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private PermissionApi permissionApi;
    @Resource private AdminUserApi adminUserApi;
    @Resource private EduQuestionAuditLogMapper questionAuditLogMapper;
    @Resource private EduQuestionVersionMapper questionVersionMapper;
    @Resource private EduQuestionAttachmentMapper questionAttachmentMapper;
    @Resource private FileApi fileApi;

    public List<EduKnowledgePointDO> getKnowledgePointList(EduKnowledgePointListReqVO reqVO) {
        AccessFilter filter = resolveFilter();
        if (!filter.accessible()) return Collections.emptyList();
        List<EduKnowledgePointDO> list = knowledgePointMapper.selectList(reqVO, filter.scope());
        enrichKnowledgePoints(list);
        return list;
    }

    public EduKnowledgePointDO getKnowledgePoint(Long id) {
        return enrichKnowledgePoint(validateKnowledgePoint(id));
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveKnowledgePoint(EduKnowledgePointSaveReqVO reqVO) {
        checkPublicContentWritable();
        validateTeachingScope(reqVO.getSubjectId(), reqVO.getGradeId());
        EduKnowledgePointDO parent = null;
        if (!Objects.equals(reqVO.getParentId(), 0L)) {
            parent = validateKnowledgePoint(reqVO.getParentId());
            if (!Objects.equals(parent.getSubjectId(), reqVO.getSubjectId())
                    || !Objects.equals(parent.getGradeId(), reqVO.getGradeId())
                    || !Objects.equals(parent.getSemester(), reqVO.getSemester())) {
                throw exception(KNOWLEDGE_POINT_TREE_INVALID);
            }
        }
        if (reqVO.getId() != null) {
            EduKnowledgePointDO old = validateKnowledgePoint(reqVO.getId());
            if (Objects.equals(reqVO.getId(), reqVO.getParentId()) || isDescendant(reqVO.getId(), reqVO.getParentId())) {
                throw exception(KNOWLEDGE_POINT_TREE_INVALID);
            }
            if (!Objects.equals(old.getSubjectId(), reqVO.getSubjectId())
                    || !Objects.equals(old.getGradeId(), reqVO.getGradeId())
                    || !Objects.equals(old.getSemester(), reqVO.getSemester())) {
                if (CollUtil.isNotEmpty(knowledgePointMapper.selectListByParentId(old.getId()))
                        || CollUtil.isNotEmpty(relationMapper.selectListByKnowledgePointId(old.getId()))) {
                    throw exception(KNOWLEDGE_POINT_TREE_INVALID);
                }
            }
        }
        EduKnowledgePointDO sameCode = knowledgePointMapper.selectByScopeAndCode(
                reqVO.getSubjectId(), reqVO.getGradeId(), reqVO.getSemester(), reqVO.getCode());
        if (sameCode != null && !Objects.equals(sameCode.getId(), reqVO.getId())) {
            throw exception(KNOWLEDGE_POINT_CODE_DUPLICATE);
        }
        EduKnowledgePointDO entity = BeanUtils.toBean(reqVO, EduKnowledgePointDO.class);
        entity.setSchoolId(managementService.getCurrentSchoolId());
        entity.setLevel(parent == null ? 1 : parent.getLevel() + 1);
        if (entity.getSort() == null) entity.setSort(0);
        if (reqVO.getId() == null) knowledgePointMapper.insert(entity); else knowledgePointMapper.updateById(entity);
        syncDescendantLevelsAndStatus(entity.getId(), entity.getLevel(), entity.getStatus());
        return entity.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteKnowledgePoint(Long id) {
        checkPublicContentWritable();
        EduKnowledgePointDO item = validateKnowledgePoint(id);
        if (CollUtil.isNotEmpty(knowledgePointMapper.selectListByParentId(id))) throw exception(KNOWLEDGE_POINT_HAS_CHILDREN);
        if (CollUtil.isNotEmpty(relationMapper.selectListByKnowledgePointId(id))) throw exception(KNOWLEDGE_POINT_IN_USE);
        knowledgePointMapper.deleteById(item.getId());
    }

    @Transactional(rollbackFor = Exception.class)
    public int batchUpdateKnowledgePointStatus(EduKnowledgePointBatchStatusReqVO reqVO) {
        checkPublicContentWritable();
        int count = 0;
        for (Long id : reqVO.getIds().stream().filter(Objects::nonNull).distinct().toList()) {
            EduKnowledgePointDO item = validateKnowledgePoint(id);
            item.setStatus(reqVO.getStatus());
            knowledgePointMapper.updateById(item);
            syncDescendantLevelsAndStatus(item.getId(), item.getLevel(), item.getStatus());
            count++;
        }
        return count;
    }

    @Transactional(rollbackFor = Exception.class)
    public int copyKnowledgePointTree(EduKnowledgePointCopyReqVO reqVO) {
        checkPublicContentWritable();
        validateTeachingScope(reqVO.getSourceSubjectId(), reqVO.getSourceGradeId());
        validateTeachingScope(reqVO.getTargetSubjectId(), reqVO.getTargetGradeId());
        if (Objects.equals(reqVO.getSourceSubjectId(), reqVO.getTargetSubjectId())
                && Objects.equals(reqVO.getSourceGradeId(), reqVO.getTargetGradeId())
                && Objects.equals(reqVO.getSourceSemester(), reqVO.getTargetSemester())) {
            throw exception(KNOWLEDGE_POINT_TREE_INVALID);
        }
        EduKnowledgePointListReqVO query = new EduKnowledgePointListReqVO();
        query.setSubjectId(reqVO.getSourceSubjectId()); query.setGradeId(reqVO.getSourceGradeId());
        query.setSemester(reqVO.getSourceSemester());
        List<EduKnowledgePointDO> sources = knowledgePointMapper.selectList(query, dataScopeService.resolveCurrent())
                .stream().sorted(Comparator.comparing(EduKnowledgePointDO::getLevel)
                        .thenComparing(EduKnowledgePointDO::getSort).thenComparing(EduKnowledgePointDO::getId)).toList();
        Map<Long, Long> idMap = new HashMap<>();
        for (EduKnowledgePointDO source : sources) {
            if (knowledgePointMapper.selectByScopeAndCode(reqVO.getTargetSubjectId(), reqVO.getTargetGradeId(),
                    reqVO.getTargetSemester(), source.getCode()) != null) {
                throw exception(KNOWLEDGE_POINT_CODE_DUPLICATE);
            }
            EduKnowledgePointDO target = BeanUtils.toBean(source, EduKnowledgePointDO.class);
            target.setId(null); target.setSubjectId(reqVO.getTargetSubjectId()); target.setGradeId(reqVO.getTargetGradeId());
            target.setSemester(reqVO.getTargetSemester()); target.setParentId(source.getParentId() == null
                    || source.getParentId() == 0 ? 0L : idMap.get(source.getParentId()));
            if (target.getParentId() == null) throw exception(KNOWLEDGE_POINT_TREE_INVALID);
            knowledgePointMapper.insert(target); idMap.put(source.getId(), target.getId());
        }
        return sources.size();
    }

    public EduContentImportRespVO importKnowledgePoints(List<EduKnowledgePointImportExcelVO> rows) {
        checkPublicContentWritable();
        int success = 0;
        List<String> errors = new ArrayList<>();
        for (int index = 0; index < rows.size(); index++) {
            EduKnowledgePointImportExcelVO row = rows.get(index);
            try {
                EduSubjectDO subject = subjectMapper.selectByCode(row.getSubjectCode());
                if (subject == null) throw exception(SUBJECT_NOT_EXISTS);
                Integer semester = row.getSemester() == null ? 0 : row.getSemester();
                Long parentId = 0L;
                if (StrUtil.isNotBlank(row.getParentCode())) {
                    EduKnowledgePointDO parent = knowledgePointMapper.selectByScopeAndCode(
                            subject.getId(), row.getGradeId(), semester, row.getParentCode());
                    if (parent == null) throw exception(KNOWLEDGE_POINT_TREE_INVALID);
                    parentId = parent.getId();
                }
                EduKnowledgePointSaveReqVO request = new EduKnowledgePointSaveReqVO();
                request.setSubjectId(subject.getId()); request.setGradeId(row.getGradeId());
                request.setSemester(semester); request.setParentId(parentId); request.setCode(row.getCode());
                request.setName(row.getName()); request.setSort(row.getSort() == null ? 0 : row.getSort());
                request.setStatus(row.getStatus() == null ? 0 : row.getStatus());
                request.setDescription(row.getDescription()); request.setRemark(row.getRemark());
                saveKnowledgePoint(request); success++;
            } catch (Exception ex) {
                errors.add("第 " + (index + 2) + " 行：" + ex.getMessage());
            }
        }
        return new EduContentImportRespVO(success, errors.size(), errors);
    }

    public List<EduKnowledgePointImportExcelVO> exportKnowledgePoints(EduKnowledgePointListReqVO reqVO) {
        return getKnowledgePointList(reqVO).stream().map(item -> new EduKnowledgePointImportExcelVO(
                Optional.ofNullable(subjectMapper.selectById(item.getSubjectId())).map(EduSubjectDO::getCode).orElse(""),
                item.getGradeId(), item.getSemester(),
                item.getParentId() == null || item.getParentId() == 0 ? "" : Optional.ofNullable(knowledgePointMapper.selectById(item.getParentId())).map(EduKnowledgePointDO::getCode).orElse(""),
                item.getCode(), item.getName(), item.getSort(), item.getStatus(), item.getDescription(), item.getRemark())).toList();
    }

    public PageResult<EduQuestionBankDO> getQuestionBankPage(EduQuestionBankPageReqVO reqVO) {
        AccessFilter filter = resolveFilter();
        if (!filter.accessible()) return PageResult.empty();
        PageResult<EduQuestionBankDO> page = questionBankMapper.selectPage(reqVO, filter.scope(),
                SecurityFrameworkUtils.getLoginUserId());
        page.getList().forEach(this::enrichBank);
        return page;
    }

    public EduQuestionBankDO getQuestionBank(Long id) {
        return enrichBank(validateBank(id));
    }

    public List<EduQuestionBankDO> getWritableQuestionBankOptions(Long subjectId, Long gradeId, Long excludeId) {
        resolveFilter();
        return questionBankMapper.selectList(new cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX<EduQuestionBankDO>()
                        .eq(EduQuestionBankDO::getSchoolId, managementService.getCurrentSchoolId())
                        .eq(EduQuestionBankDO::getSubjectId, subjectId)
                        .eq(EduQuestionBankDO::getGradeId, gradeId)
                        .eq(EduQuestionBankDO::getStatus, 0)
                        .neIfPresent(EduQuestionBankDO::getId, excludeId)
                        .orderByAsc(EduQuestionBankDO::getBankType).orderByAsc(EduQuestionBankDO::getName))
                .stream().filter(bank -> canReadBank(bank, dataScopeService.resolveCurrent()) && isBankWritable(bank))
                .map(this::enrichBank).toList();
    }

    public EduQuestionBankStatsRespVO getQuestionBankStats(Long id) {
        EduQuestionBankDO bank = validateBank(id);
        List<EduQuestionDO> questions = questionMapper.selectList(EduQuestionDO::getBankId, id);
        if (!Objects.equals(bank.getBankType(), 2) && !canMaintainPublicContent()) {
            questions = questions.stream().filter(item -> Objects.equals(item.getAuditStatus(), 2)
                    && Objects.equals(item.getStatus(), 0)).toList();
        }
        EduKnowledgePointListReqVO pointReq = new EduKnowledgePointListReqVO();
        pointReq.setSubjectId(bank.getSubjectId()); pointReq.setGradeId(bank.getGradeId()); pointReq.setStatus(0);
        Set<Long> activePointIds = knowledgePointMapper.selectList(pointReq, dataScopeService.resolveCurrent()).stream()
                .map(EduKnowledgePointDO::getId).collect(Collectors.toSet());
        long totalPoints = activePointIds.size();
        long coveredPoints = questions.isEmpty() ? 0L : relationMapper.selectListByQuestionIds(
                questions.stream().map(EduQuestionDO::getId).toList()).stream()
                .map(EduQuestionKnowledgeRelDO::getKnowledgePointId).filter(activePointIds::contains).distinct().count();
        EduQuestionBankStatsRespVO result = new EduQuestionBankStatsRespVO();
        result.setTotalQuestions((long) questions.size());
        result.setEnabledQuestions(countQuestions(questions, item -> Objects.equals(item.getStatus(), 0)));
        result.setPendingQuestions(countQuestions(questions, item -> Objects.equals(item.getAuditStatus(), 1)));
        result.setApprovedQuestions(countQuestions(questions, item -> Objects.equals(item.getAuditStatus(), 2)));
        result.setRejectedQuestions(countQuestions(questions, item -> Objects.equals(item.getAuditStatus(), 3)));
        result.setEasyQuestions(countQuestions(questions, item -> Objects.equals(item.getDifficultyLevel(), 1)));
        result.setMediumQuestions(countQuestions(questions, item -> Objects.equals(item.getDifficultyLevel(), 2)));
        result.setHardQuestions(countQuestions(questions, item -> Objects.equals(item.getDifficultyLevel(), 3)));
        result.setCoveredKnowledgePoints(coveredPoints); result.setTotalKnowledgePoints(totalPoints);
        result.setKnowledgeCoverageRate(totalPoints == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(coveredPoints)
                .multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(totalPoints), 2, java.math.RoundingMode.HALF_UP));
        return result;
    }

    public Long saveQuestionBank(EduQuestionBankSaveReqVO reqVO) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduQuestionBankDO old = reqVO.getId() == null ? null : validateBank(reqVO.getId());
        if (old != null) checkBankWritable(old);
        boolean unchangedOwnPersonal = old != null && Objects.equals(old.getBankType(), 2)
                && Objects.equals(reqVO.getBankType(), 2)
                && Objects.equals(old.getSubjectId(), reqVO.getSubjectId())
                && Objects.equals(old.getGradeId(), reqVO.getGradeId());
        if (!unchangedOwnPersonal) validateTeachingScope(reqVO.getSubjectId(), reqVO.getGradeId());
        if (!Objects.equals(reqVO.getBankType(), 2)) checkPublicContentWritable();
        if (Objects.equals(reqVO.getBankType(), 3)) dataScopeService.checkSchoolWide();
        EduQuestionBankDO entity = BeanUtils.toBean(reqVO, EduQuestionBankDO.class);
        entity.setSchoolId(managementService.getCurrentSchoolId());
        entity.setOwnerUserId(Objects.equals(reqVO.getBankType(), 2) ?
                (old == null ? userId : old.getOwnerUserId()) : 0L);
        if (reqVO.getId() == null) questionBankMapper.insert(entity); else questionBankMapper.updateById(entity);
        return entity.getId();
    }

    public void updateQuestionBankStatus(EduContentStatusReqVO reqVO) {
        EduQuestionBankDO item = validateBank(reqVO.getId());
        checkBankWritable(item);
        questionBankMapper.updateById(new EduQuestionBankDO().setId(item.getId()).setStatus(reqVO.getStatus()));
    }

    public void deleteQuestionBank(Long id) {
        EduQuestionBankDO item = validateBank(id);
        checkBankWritable(item);
        if (questionMapper.selectCountByBankId(id) > 0) throw exception(QUESTION_BANK_HAS_QUESTIONS);
        questionBankMapper.deleteById(item.getId());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long copyQuestionBank(EduQuestionBankCopyReqVO reqVO) {
        EduQuestionBankDO source = validateBank(reqVO.getSourceBankId());
        validateTeachingScope(source.getSubjectId(), source.getGradeId());
        EduQuestionBankDO target = BeanUtils.toBean(source, EduQuestionBankDO.class);
        target.setId(null); target.setName(StrUtil.blankToDefault(reqVO.getTargetName(), source.getName() + " - 副本"));
        target.setBankType(2); target.setOwnerUserId(SecurityFrameworkUtils.getLoginUserId()); target.setStatus(0);
        questionBankMapper.insert(target);
        List<EduQuestionDO> questions = questionMapper.selectList(EduQuestionDO::getBankId, source.getId());
        if (!Objects.equals(source.getBankType(), 2) && !canMaintainPublicContent()) {
            questions = questions.stream().filter(item -> Objects.equals(item.getAuditStatus(), 2)
                    && Objects.equals(item.getStatus(), 0)).toList();
        }
        for (EduQuestionDO question : questions) {
            EduQuestionDO copied = BeanUtils.toBean(question, EduQuestionDO.class);
            copied.setId(null); copied.setBankId(target.getId()); copied.setOwnerUserId(SecurityFrameworkUtils.getLoginUserId());
            resetAuditForTarget(copied, target); questionMapper.insert(copied);
            copyQuestionRelations(question.getId(), copied.getId(), target.getSchoolId());
            copyQuestionAttachments(question.getId(), copied.getId(), target.getSchoolId());
            insertQuestionVersion(copied, "从题库“" + source.getName() + "”复制");
        }
        return target.getId();
    }

    public PageResult<EduQuestionDO> getQuestionPage(EduQuestionPageReqVO reqVO) {
        resolveFilter();
        EduQuestionBankDO bank = validateBank(reqVO.getBankId());
        List<Long> questionIds = null;
        if (reqVO.getKnowledgePointId() != null) {
            validateKnowledgePoint(reqVO.getKnowledgePointId());
            questionIds = relationMapper.selectListByKnowledgePointId(reqVO.getKnowledgePointId()).stream()
                    .map(EduQuestionKnowledgeRelDO::getQuestionId).toList();
            if (questionIds.isEmpty()) return PageResult.empty();
        }
        boolean onlyPublished = !Objects.equals(bank.getBankType(), 2) && !canMaintainPublicContent();
        PageResult<EduQuestionDO> page = questionMapper.selectPage(reqVO, questionIds, onlyPublished);
        enrichQuestions(page.getList());
        return page;
    }

    /**
     * 出卷蓝图候选题目：只返回当前账号可读题库中已启用且审核通过的题目。
     * 多取一条用于判断结果是否被截断。
     */
    public List<EduQuestionDO> listGeneratableQuestions(Long subjectId, Long gradeId,
            Collection<Long> bankIds, int limit) {
        AccessFilter filter = resolveFilter();
        if (!filter.accessible()) return Collections.emptyList();
        List<EduQuestionBankDO> banks = questionBankMapper.selectList(
                new cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX<EduQuestionBankDO>()
                        .eq(EduQuestionBankDO::getSchoolId, managementService.getCurrentSchoolId())
                        .eq(EduQuestionBankDO::getSubjectId, subjectId)
                        .eq(EduQuestionBankDO::getGradeId, gradeId)
                        .eq(EduQuestionBankDO::getStatus, 0)
                        .inIfPresent(EduQuestionBankDO::getId, bankIds)
                        .orderByAsc(EduQuestionBankDO::getId));
        List<Long> readableBankIds = banks.stream().filter(bank -> canReadBank(bank, filter.scope()))
                .map(EduQuestionBankDO::getId).toList();
        if (readableBankIds.isEmpty()) return Collections.emptyList();
        int size = Math.max(1, limit);
        List<EduQuestionDO> questions = questionMapper.selectList(
                new cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX<EduQuestionDO>()
                        .in(EduQuestionDO::getBankId, readableBankIds)
                        .eq(EduQuestionDO::getSubjectId, subjectId)
                        .eq(EduQuestionDO::getGradeId, gradeId)
                        .eq(EduQuestionDO::getStatus, 0)
                        .eq(EduQuestionDO::getAuditStatus, 2)
                        .orderByAsc(EduQuestionDO::getId)
                        .last("LIMIT " + (size + 1)));
        enrichQuestions(questions);
        return questions;
    }

    public EduQuestionDO getQuestion(Long id) {
        EduQuestionDO item = validateQuestion(id);
        enrichQuestions(List.of(item));
        return item;
    }

    public List<EduQuestionAuditLogDO> getQuestionAuditLogs(Long questionId) {
        validateQuestion(questionId);
        List<EduQuestionAuditLogDO> logs = questionAuditLogMapper.selectListByQuestionId(questionId);
        Map<Long, AdminUserRespDTO> users = adminUserApi.getUserMap(logs.stream()
                .map(EduQuestionAuditLogDO::getOperatorUserId).filter(Objects::nonNull).collect(Collectors.toSet()));
        logs.forEach(log -> log.setOperatorName(Optional.ofNullable(users.get(log.getOperatorUserId()))
                .map(AdminUserRespDTO::getNickname).orElse("账号 " + log.getOperatorUserId())));
        return logs;
    }

    public List<EduQuestionVersionDO> getQuestionVersions(Long questionId) {
        validateQuestion(questionId);
        List<EduQuestionVersionDO> versions = questionVersionMapper.selectListByQuestionId(questionId);
        Map<Long, AdminUserRespDTO> users = adminUserApi.getUserMap(versions.stream()
                .map(EduQuestionVersionDO::getOperatorUserId).filter(Objects::nonNull).collect(Collectors.toSet()));
        versions.forEach(version -> version.setOperatorName(Optional.ofNullable(users.get(version.getOperatorUserId()))
                .map(AdminUserRespDTO::getNickname).orElse("账号 " + version.getOperatorUserId())));
        return versions;
    }

    public EduQuestionAttachmentReqVO uploadQuestionAttachment(MultipartFile file) throws IOException {
        resolveFilter();
        if (file == null || file.isEmpty()) throw exception(QUESTION_CONTENT_INVALID, "附件不能为空");
        if (file.getSize() > 20L * 1024 * 1024) throw exception(QUESTION_CONTENT_INVALID, "单个附件不能超过 20MB");
        String name = StrUtil.blankToDefault(file.getOriginalFilename(), "attachment");
        String lower = name.toLowerCase(Locale.ROOT);
        if (List.of(".exe", ".dll", ".sh", ".bat", ".cmd", ".js", ".html", ".htm").stream()
                .anyMatch(lower::endsWith)) {
            throw exception(QUESTION_CONTENT_INVALID, "不允许上传可执行文件或脚本");
        }
        String url = fileApi.createFile(file.getBytes(), name, "education/question", file.getContentType());
        EduQuestionAttachmentReqVO result = new EduQuestionAttachmentReqVO();
        result.setName(name); result.setUrl(url); result.setType(file.getContentType()); result.setSize(file.getSize());
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveQuestion(EduQuestionSaveReqVO reqVO) {
        EduQuestionBankDO bank = validateBank(reqVO.getBankId());
        checkBankWritable(bank);
        sanitizeQuestionContent(reqVO);
        validateQuestionContent(reqVO);
        List<EduQuestionKnowledgeReqVO> knowledgeSpecs = normalizeKnowledgeSpecs(reqVO, bank);
        List<EduKnowledgePointDO> points = validateKnowledgePoints(knowledgeSpecs.stream()
                .map(EduQuestionKnowledgeReqVO::getKnowledgePointId).toList(), bank);
        EduQuestionDO old = null;
        if (reqVO.getId() != null) {
            old = validateQuestion(reqVO.getId());
            checkBankWritable(validateBank(old.getBankId()));
        }
        EduQuestionDO entity = BeanUtils.toBean(reqVO, EduQuestionDO.class);
        entity.setSchoolId(bank.getSchoolId());
        entity.setSubjectId(bank.getSubjectId());
        entity.setGradeId(bank.getGradeId());
        entity.setOwnerUserId(old == null ? SecurityFrameworkUtils.getLoginUserId() : old.getOwnerUserId());
        entity.setContentHash(buildContentHash(entity.getStem()));
        EduQuestionDO duplicate = questionMapper.selectByBankIdAndContentHash(bank.getId(), entity.getContentHash());
        if (duplicate != null && !Objects.equals(duplicate.getId(), entity.getId())) throw exception(QUESTION_DUPLICATE);
        entity.setAuditStatus(Objects.equals(bank.getBankType(), 2) ? 2 : 0);
        entity.setAuditRemark(null); entity.setAuditorUserId(null); entity.setAuditTime(null);
        if (!Objects.equals(bank.getBankType(), 2)) entity.setStatus(1);
        if (entity.getSourceType() == null) entity.setSourceType(1);
        if (reqVO.getId() == null) questionMapper.insert(entity); else questionMapper.updateById(entity);
        relationMapper.deleteByQuestionId(entity.getId());
        Map<Long, EduQuestionKnowledgeReqVO> specMap = knowledgeSpecs.stream().collect(Collectors.toMap(
                EduQuestionKnowledgeReqVO::getKnowledgePointId, Function.identity()));
        List<EduQuestionKnowledgeRelDO> relations = points.stream().map(point -> new EduQuestionKnowledgeRelDO()
                .setTenantId(TenantContextHolder.getRequiredTenantId()).setSchoolId(bank.getSchoolId())
                .setQuestionId(entity.getId()).setKnowledgePointId(point.getId())
                .setWeight(specMap.get(point.getId()).getWeight())
                .setIsPrimary(specMap.get(point.getId()).getPrimary())).toList();
        relationMapper.insertBatch(relations);
        replaceQuestionAttachments(entity.getId(), bank.getSchoolId(), reqVO.getAttachments());
        insertQuestionVersion(entity, old == null ? "创建题目" : "修改题目");
        return entity.getId();
    }

    public void updateQuestionStatus(EduContentStatusReqVO reqVO) {
        EduQuestionDO item = validateQuestion(reqVO.getId());
        EduQuestionBankDO bank = validateBank(item.getBankId());
        checkBankWritable(bank);
        if (Objects.equals(reqVO.getStatus(), 0) && !Objects.equals(bank.getBankType(), 2)
                && !Objects.equals(item.getAuditStatus(), 2)) throw exception(QUESTION_AUDIT_STATE_INVALID);
        questionMapper.updateById(new EduQuestionDO().setId(item.getId()).setStatus(reqVO.getStatus()));
    }

    @Transactional(rollbackFor = Exception.class)
    public int batchUpdateQuestionStatus(EduQuestionBatchStatusReqVO reqVO) {
        int count = 0;
        for (Long id : reqVO.getQuestionIds().stream().filter(Objects::nonNull).distinct().toList()) {
            EduContentStatusReqVO status = new EduContentStatusReqVO(); status.setId(id); status.setStatus(reqVO.getStatus());
            updateQuestionStatus(status); count++;
        }
        return count;
    }

    @Transactional(rollbackFor = Exception.class)
    public int batchSetQuestionKnowledge(EduQuestionBatchKnowledgeReqVO reqVO) {
        int count = 0;
        for (Long id : reqVO.getQuestionIds().stream().filter(Objects::nonNull).distinct().toList()) {
            EduQuestionDO question = validateQuestion(id);
            EduQuestionBankDO bank = validateBank(question.getBankId()); checkBankWritable(bank);
            List<EduKnowledgePointDO> points = validateKnowledgePoints(reqVO.getKnowledgePointIds(), bank);
            replaceQuestionRelations(question.getId(), bank.getSchoolId(), points);
            insertQuestionVersion(question, "批量调整知识点关联"); count++;
        }
        return count;
    }

    @Transactional(rollbackFor = Exception.class)
    public void submitQuestionAudit(Long id) {
        EduQuestionDO item = validateQuestion(id);
        EduQuestionBankDO bank = validateBank(item.getBankId());
        checkBankWritable(bank);
        if (Objects.equals(bank.getBankType(), 2) || !Set.of(0, 3).contains(item.getAuditStatus())) {
            throw exception(QUESTION_AUDIT_STATE_INVALID);
        }
        questionMapper.updateById(new EduQuestionDO().setId(id).setAuditStatus(1)
                .setAuditRemark(null).setAuditorUserId(null).setAuditTime(null).setStatus(1));
        insertAuditLog(item, 1, item.getAuditStatus(), 1, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public int batchSubmitQuestionAudit(EduQuestionBatchDeleteReqVO reqVO) {
        int count = 0;
        for (Long id : reqVO.getQuestionIds().stream().distinct().toList()) {
            submitQuestionAudit(id); count++;
        }
        return count;
    }

    @Transactional(rollbackFor = Exception.class)
    public void auditQuestion(EduQuestionAuditReqVO reqVO) {
        checkPublicContentWritable();
        EduQuestionDO item = validateQuestion(reqVO.getId());
        EduQuestionBankDO bank = validateBank(item.getBankId());
        if (Objects.equals(bank.getBankType(), 2) || !Objects.equals(item.getAuditStatus(), 1)) {
            throw exception(QUESTION_AUDIT_STATE_INVALID);
        }
        questionMapper.updateById(new EduQuestionDO().setId(item.getId())
                .setAuditStatus(reqVO.getAuditStatus()).setAuditRemark(reqVO.getAuditRemark())
                .setAuditorUserId(SecurityFrameworkUtils.getLoginUserId()).setAuditTime(LocalDateTime.now())
                .setStatus(Objects.equals(reqVO.getAuditStatus(), 2) ? 0 : 1));
        insertAuditLog(item, reqVO.getAuditStatus(), item.getAuditStatus(), reqVO.getAuditStatus(), reqVO.getAuditRemark());
    }

    @Transactional(rollbackFor = Exception.class)
    public int batchAuditQuestions(EduQuestionBatchAuditReqVO reqVO) {
        int count = 0;
        for (Long id : reqVO.getQuestionIds().stream().distinct().toList()) {
            EduQuestionAuditReqVO audit = new EduQuestionAuditReqVO();
            audit.setId(id); audit.setAuditStatus(reqVO.getAuditStatus()); audit.setAuditRemark(reqVO.getAuditRemark());
            auditQuestion(audit); count++;
        }
        return count;
    }

    @Transactional(rollbackFor = Exception.class)
    public void batchDeleteQuestions(EduQuestionBatchDeleteReqVO reqVO) {
        for (Long id : reqVO.getQuestionIds().stream().distinct().toList()) deleteQuestion(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public int batchTransferQuestions(EduQuestionBatchReqVO reqVO) {
        EduQuestionBankDO target = validateBank(reqVO.getTargetBankId());
        checkBankWritable(target);
        int count = 0;
        for (Long id : reqVO.getQuestionIds().stream().distinct().toList()) {
            EduQuestionDO source = validateQuestion(id);
            EduQuestionBankDO sourceBank = validateBank(source.getBankId());
            if (!Objects.equals(source.getSubjectId(), target.getSubjectId())
                    || !Objects.equals(source.getGradeId(), target.getGradeId())) {
                throw exception(QUESTION_BATCH_SCOPE_INVALID);
            }
            if (reqVO.getOperation() == EduQuestionBatchReqVO.Operation.MOVE) {
                checkBankWritable(sourceBank);
                assertNoDuplicate(target.getId(), source.getContentHash(), source.getId());
                source.setBankId(target.getId());
                resetAuditForTarget(source, target);
                questionMapper.updateById(source); insertQuestionVersion(source, "移动到题库“" + target.getName() + "”"); count++; continue;
            }
            EduQuestionDO copied = BeanUtils.toBean(source, EduQuestionDO.class);
            copied.setId(null); copied.setBankId(target.getId());
            copied.setOwnerUserId(SecurityFrameworkUtils.getLoginUserId());
            resetAuditForTarget(copied, target);
            assertNoDuplicate(target.getId(), copied.getContentHash(), null);
            questionMapper.insert(copied);
            copyQuestionRelations(source.getId(), copied.getId(), target.getSchoolId());
            copyQuestionAttachments(source.getId(), copied.getId(), target.getSchoolId());
            insertQuestionVersion(copied, "复制到题库“" + target.getName() + "”");
            count++;
        }
        return count;
    }

    public PageResult<EduQuestionDO> getKnowledgePointQuestionPage(EduKnowledgePointQuestionPageReqVO reqVO) {
        validateKnowledgePoint(reqVO.getKnowledgePointId());
        List<Long> ids = relationMapper.selectListByKnowledgePointId(reqVO.getKnowledgePointId()).stream()
                .map(EduQuestionKnowledgeRelDO::getQuestionId).distinct().toList();
        if (ids.isEmpty()) return PageResult.empty();
        List<EduQuestionDO> accessible = questionMapper.selectBatchIds(ids).stream().filter(item -> {
            EduQuestionBankDO bank = questionBankMapper.selectById(item.getBankId());
            if (bank == null || !canReadBank(bank, dataScopeService.resolveCurrent())) return false;
            return Objects.equals(bank.getBankType(), 2) || canMaintainPublicContent()
                    || Objects.equals(item.getAuditStatus(), 2) && Objects.equals(item.getStatus(), 0);
        }).sorted(Comparator.comparing(EduQuestionDO::getId).reversed()).toList();
        int from = Math.min((reqVO.getPageNo() - 1) * reqVO.getPageSize(), accessible.size());
        int to = Math.min(from + reqVO.getPageSize(), accessible.size());
        List<EduQuestionDO> page = new ArrayList<>(accessible.subList(from, to));
        enrichQuestions(page);
        return new PageResult<>(page, (long) accessible.size());
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteQuestion(Long id) {
        EduQuestionDO item = validateQuestion(id);
        checkBankWritable(validateBank(item.getBankId()));
        if (questionMapper.selectExamReferenceCount(id) > 0 || questionMapper.selectWrongQuestionReferenceCount(id) > 0) {
            throw exception(QUESTION_IN_USE);
        }
        relationMapper.deleteByQuestionId(id);
        questionAttachmentMapper.deleteByQuestionId(id);
        questionMapper.deleteById(item.getId());
    }

    public EduContentImportRespVO importQuestions(Long bankId, List<EduQuestionImportExcelVO> rows) {
        EduQuestionBankDO bank = validateBank(bankId);
        checkBankWritable(bank);
        int success = 0;
        List<String> errors = new ArrayList<>();
        for (int index = 0; index < rows.size(); index++) {
            EduQuestionImportExcelVO row = rows.get(index);
            try {
                List<Long> pointIds = Arrays.stream(StrUtil.blankToDefault(row.getKnowledgePointIds(), "").split(","))
                        .map(String::trim).filter(StrUtil::isNotBlank).map(Long::valueOf).distinct().toList();
                EduQuestionSaveReqVO request = new EduQuestionSaveReqVO();
                request.setBankId(bank.getId()); request.setQuestionType(row.getQuestionType());
                request.setDifficultyLevel(row.getDifficultyLevel()); request.setStem(row.getStem());
                request.setOptionsJson(row.getOptionsJson()); request.setAnswer(row.getAnswer());
                request.setAnalysis(row.getAnalysis()); request.setDefaultScore(row.getDefaultScore());
                request.setKnowledgePointIds(pointIds); request.setSourceType(2); request.setSourceName(row.getSourceName());
                request.setTags(row.getTags()); request.setStatus(row.getStatus() == null ? 0 : row.getStatus());
                saveQuestion(request); success++;
            } catch (Exception ex) {
                errors.add("第 " + (index + 2) + " 行：" + ex.getMessage());
            }
        }
        return new EduContentImportRespVO(success, errors.size(), errors);
    }

    public List<EduQuestionImportExcelVO> exportQuestions(Long bankId) {
        EduQuestionBankDO bank = validateBank(bankId);
        List<EduQuestionDO> list = questionMapper.selectList(EduQuestionDO::getBankId, bank.getId());
        if (!Objects.equals(bank.getBankType(), 2) && !canMaintainPublicContent()) {
            list = list.stream().filter(item -> Objects.equals(item.getAuditStatus(), 2)
                    && Objects.equals(item.getStatus(), 0)).toList();
        }
        enrichQuestions(list);
        return list.stream().map(item -> new EduQuestionImportExcelVO(item.getQuestionType(), item.getDifficultyLevel(),
                item.getStem(), item.getOptionsJson(), item.getAnswer(), item.getAnalysis(), item.getDefaultScore(),
                item.getKnowledgePointIds().stream().map(String::valueOf).collect(Collectors.joining(",")),
                item.getSourceName(), item.getTags(), item.getStatus())).toList();
    }

    private EduKnowledgePointDO validateKnowledgePoint(Long id) {
        EduKnowledgePointDO item = id == null ? null : knowledgePointMapper.selectById(id);
        if (item == null || !Objects.equals(item.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(KNOWLEDGE_POINT_NOT_EXISTS);
        }
        if (!dataScopeService.resolveCurrent().permitsTeachingContent(item.getSubjectId(), item.getGradeId())) {
            throw exception(KNOWLEDGE_POINT_NOT_EXISTS);
        }
        return item;
    }

    private EduQuestionBankDO validateBank(Long id) {
        EduQuestionBankDO item = id == null ? null : questionBankMapper.selectById(id);
        if (item == null || !Objects.equals(item.getSchoolId(), managementService.getCurrentSchoolId())
                || !canReadBank(item, dataScopeService.resolveCurrent())) {
            throw exception(QUESTION_BANK_NOT_EXISTS);
        }
        return item;
    }

    private EduQuestionDO validateQuestion(Long id) {
        EduQuestionDO item = id == null ? null : questionMapper.selectById(id);
        if (item == null || !Objects.equals(item.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(QUESTION_NOT_EXISTS);
        }
        EduQuestionBankDO bank = validateBank(item.getBankId());
        if (!Objects.equals(bank.getBankType(), 2) && !canMaintainPublicContent()
                && (!Objects.equals(item.getAuditStatus(), 2) || !Objects.equals(item.getStatus(), 0))) {
            throw exception(QUESTION_NOT_EXISTS);
        }
        return item;
    }

    private void resetAuditForTarget(EduQuestionDO question, EduQuestionBankDO target) {
        boolean personal = Objects.equals(target.getBankType(), 2);
        question.setAuditStatus(personal ? 2 : 0);
        question.setAuditRemark(null); question.setAuditorUserId(null); question.setAuditTime(null);
        if (!personal) question.setStatus(1);
    }

    private long countQuestions(List<EduQuestionDO> questions, java.util.function.Predicate<EduQuestionDO> predicate) {
        return questions.stream().filter(predicate).count();
    }

    private void insertAuditLog(EduQuestionDO question, Integer actionType, Integer beforeStatus,
            Integer afterStatus, String remark) {
        questionAuditLogMapper.insert(new EduQuestionAuditLogDO().setSchoolId(question.getSchoolId())
                .setQuestionId(question.getId()).setActionType(actionType).setBeforeStatus(beforeStatus)
                .setAfterStatus(afterStatus).setOperatorUserId(SecurityFrameworkUtils.getLoginUserId())
                .setRemark(remark));
    }

    private void validateTeachingScope(Long subjectId, Long gradeId) {
        EduSubjectDO subject = subjectMapper.selectById(subjectId);
        EduGradeDO grade = gradeMapper.selectById(gradeId);
        Long schoolId = managementService.getCurrentSchoolId();
        if (subject == null || !Objects.equals(subject.getSchoolId(), schoolId)) throw exception(SUBJECT_NOT_EXISTS);
        if (grade == null || !Objects.equals(grade.getSchoolId(), schoolId)) throw exception(GRADE_NOT_EXISTS);
        dataScopeService.checkTeachingContent(subjectId, gradeId);
    }

    private List<EduKnowledgePointDO> validateKnowledgePoints(List<Long> ids, EduQuestionBankDO bank) {
        List<Long> unique = Optional.ofNullable(ids).orElse(Collections.emptyList()).stream()
                .filter(Objects::nonNull).distinct().toList();
        if (unique.isEmpty()) throw exception(QUESTION_CONTENT_INVALID, "至少关联一个知识点");
        List<EduKnowledgePointDO> points = unique.stream().map(this::validateKnowledgePoint).toList();
        if (points.stream().anyMatch(item -> !Objects.equals(item.getSubjectId(), bank.getSubjectId())
                || !Objects.equals(item.getGradeId(), bank.getGradeId()))) {
            throw exception(QUESTION_CONTENT_INVALID, "知识点与题库的学科或年级不一致");
        }
        return points;
    }

    private List<EduQuestionKnowledgeReqVO> normalizeKnowledgeSpecs(EduQuestionSaveReqVO reqVO,
            EduQuestionBankDO bank) {
        List<EduQuestionKnowledgeReqVO> specs = reqVO.getKnowledgePoints();
        if (CollUtil.isEmpty(specs)) {
            List<Long> ids = Optional.ofNullable(reqVO.getKnowledgePointIds()).orElse(Collections.emptyList())
                    .stream().filter(Objects::nonNull).distinct().toList();
            if (ids.isEmpty()) throw exception(QUESTION_CONTENT_INVALID, "至少关联一个知识点");
            BigDecimal weight = BigDecimal.ONE.divide(BigDecimal.valueOf(ids.size()), 4,
                    java.math.RoundingMode.HALF_UP);
            specs = new ArrayList<>();
            for (int i = 0; i < ids.size(); i++) {
                EduQuestionKnowledgeReqVO spec = new EduQuestionKnowledgeReqVO();
                spec.setKnowledgePointId(ids.get(i)); spec.setWeight(weight); spec.setPrimary(i == 0); specs.add(spec);
            }
            BigDecimal allocated = weight.multiply(BigDecimal.valueOf(ids.size()));
            specs.get(0).setWeight(specs.get(0).getWeight().add(BigDecimal.ONE.subtract(allocated)));
        }
        if (specs.stream().anyMatch(item -> item == null || item.getKnowledgePointId() == null
                || item.getWeight() == null || item.getPrimary() == null
                || item.getWeight().compareTo(BigDecimal.ZERO) <= 0 || item.getWeight().compareTo(BigDecimal.ONE) > 0)) {
            throw exception(QUESTION_CONTENT_INVALID, "知识点权重必须大于 0 且不超过 100%");
        }
        if (specs.stream().map(EduQuestionKnowledgeReqVO::getKnowledgePointId).distinct().count() != specs.size()) {
            throw exception(QUESTION_CONTENT_INVALID, "知识点不能重复");
        }
        if (specs.stream().filter(item -> Boolean.TRUE.equals(item.getPrimary())).count() != 1) {
            throw exception(QUESTION_CONTENT_INVALID, "必须且只能设置一个主知识点");
        }
        BigDecimal total = specs.stream().map(EduQuestionKnowledgeReqVO::getWeight).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.subtract(BigDecimal.ONE).abs().compareTo(new BigDecimal("0.0001")) > 0) {
            throw exception(QUESTION_CONTENT_INVALID, "知识点权重合计必须为 100%");
        }
        validateKnowledgePoints(specs.stream().map(EduQuestionKnowledgeReqVO::getKnowledgePointId).toList(), bank);
        return specs;
    }

    private void validateQuestionContent(EduQuestionSaveReqVO reqVO) {
        if ((Objects.equals(reqVO.getQuestionType(), 1) || Objects.equals(reqVO.getQuestionType(), 2))) {
            if (StrUtil.isBlank(reqVO.getOptionsJson())) throw exception(QUESTION_CONTENT_INVALID, "选择题必须填写选项");
            try {
                List<Map> options = JsonUtils.parseArray(reqVO.getOptionsJson(), Map.class);
                if (options == null || options.size() < 2) throw new IllegalArgumentException();
                Set<String> optionKeys = options.stream().map(item -> Objects.toString(item.get("key"), ""))
                        .filter(StrUtil::isNotBlank).collect(Collectors.toSet());
                if (optionKeys.size() != options.size()) throw new IllegalArgumentException();
                if (Objects.equals(reqVO.getQuestionType(), 1) && !optionKeys.contains(reqVO.getAnswer())) {
                    throw new IllegalArgumentException();
                }
                if (Objects.equals(reqVO.getQuestionType(), 2)) {
                    List<String> answers = JsonUtils.parseArray(reqVO.getAnswer(), String.class);
                    if (answers == null || answers.isEmpty() || !optionKeys.containsAll(answers)) throw new IllegalArgumentException();
                }
            } catch (RuntimeException ex) {
                throw exception(QUESTION_CONTENT_INVALID, "选项或正确答案格式不合法");
            }
        }
        if (Objects.equals(reqVO.getQuestionType(), 3)
                && !Set.of("true", "false").contains(reqVO.getAnswer().toLowerCase(Locale.ROOT))) {
            throw exception(QUESTION_CONTENT_INVALID, "判断题答案只能是 true 或 false");
        }
    }

    private void sanitizeQuestionContent(EduQuestionSaveReqVO reqVO) {
        reqVO.setStem(cleanRichText(reqVO.getStem()));
        reqVO.setAnalysis(cleanRichText(reqVO.getAnalysis()));
        if (StrUtil.isBlank(reqVO.getOptionsJson())) return;
        try {
            List<Map> options = JsonUtils.parseArray(reqVO.getOptionsJson(), Map.class);
            if (options != null) {
                options.forEach(option -> option.computeIfPresent("content", (key, value) -> cleanRichText(Objects.toString(value, ""))));
                reqVO.setOptionsJson(JsonUtils.toJsonString(options));
            }
        } catch (RuntimeException ignored) {
            // 统一交给 validateQuestionContent 返回格式错误。
        }
    }

    private String cleanRichText(String html) {
        if (StrUtil.isBlank(html)) return html;
        Safelist safelist = Safelist.relaxed().addTags("table", "thead", "tbody", "tfoot", "tr", "th", "td",
                        "sub", "sup", "span")
                .addAttributes("img", "width", "height", "alt", "title")
                .addAttributes("table", "border", "cellpadding", "cellspacing")
                .addAttributes("span", "class", "data-latex")
                .addProtocols("img", "src", "http", "https");
        return Jsoup.clean(html, safelist);
    }

    private String buildContentHash(String stem) {
        String normalized = Jsoup.parse(StrUtil.blankToDefault(stem, "")).text()
                .replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
        return DigestUtil.sha256Hex(normalized);
    }

    private void assertNoDuplicate(Long bankId, String contentHash, Long ignoredQuestionId) {
        if (StrUtil.isBlank(contentHash)) return;
        EduQuestionDO duplicate = questionMapper.selectByBankIdAndContentHash(bankId, contentHash);
        if (duplicate != null && !Objects.equals(duplicate.getId(), ignoredQuestionId)) throw exception(QUESTION_DUPLICATE);
    }

    private void replaceQuestionRelations(Long questionId, Long schoolId, List<EduKnowledgePointDO> points) {
        relationMapper.deleteByQuestionId(questionId);
        BigDecimal weight = BigDecimal.ONE.divide(BigDecimal.valueOf(points.size()), 4, java.math.RoundingMode.HALF_UP);
        relationMapper.insertBatch(points.stream().map(point -> new EduQuestionKnowledgeRelDO()
                .setTenantId(TenantContextHolder.getRequiredTenantId()).setSchoolId(schoolId)
                .setQuestionId(questionId).setKnowledgePointId(point.getId()).setWeight(weight)
                .setIsPrimary(Objects.equals(point.getId(), points.get(0).getId()))).toList());
    }

    private void copyQuestionRelations(Long sourceQuestionId, Long targetQuestionId, Long schoolId) {
        List<EduQuestionKnowledgeRelDO> relations = relationMapper.selectListByQuestionIds(List.of(sourceQuestionId));
        if (!relations.isEmpty()) relationMapper.insertBatch(relations.stream().map(rel -> new EduQuestionKnowledgeRelDO()
                .setTenantId(TenantContextHolder.getRequiredTenantId()).setSchoolId(schoolId)
                .setQuestionId(targetQuestionId).setKnowledgePointId(rel.getKnowledgePointId()).setWeight(rel.getWeight())
                .setIsPrimary(rel.getIsPrimary())).toList());
    }

    private void replaceQuestionAttachments(Long questionId, Long schoolId,
            List<EduQuestionAttachmentReqVO> attachments) {
        questionAttachmentMapper.deleteByQuestionId(questionId);
        List<EduQuestionAttachmentReqVO> safe = Optional.ofNullable(attachments).orElse(Collections.emptyList());
        if (safe.isEmpty()) return;
        questionAttachmentMapper.insertBatch(safe.stream().map(item -> new EduQuestionAttachmentDO()
                .setSchoolId(schoolId).setQuestionId(questionId).setName(item.getName()).setUrl(item.getUrl())
                .setType(item.getType()).setSize(item.getSize())).toList());
    }

    private void copyQuestionAttachments(Long sourceQuestionId, Long targetQuestionId, Long schoolId) {
        List<EduQuestionAttachmentDO> attachments = questionAttachmentMapper.selectListByQuestionIds(List.of(sourceQuestionId));
        if (attachments.isEmpty()) return;
        questionAttachmentMapper.insertBatch(attachments.stream().map(item -> new EduQuestionAttachmentDO()
                .setSchoolId(schoolId).setQuestionId(targetQuestionId).setName(item.getName()).setUrl(item.getUrl())
                .setType(item.getType()).setSize(item.getSize())).toList());
    }

    private void insertQuestionVersion(EduQuestionDO question, String summary) {
        Integer maxVersion = questionVersionMapper.selectMaxVersionNo(question.getId());
        questionVersionMapper.insert(new EduQuestionVersionDO().setSchoolId(question.getSchoolId())
                .setQuestionId(question.getId()).setVersionNo((maxVersion == null ? 0 : maxVersion) + 1)
                .setSnapshotJson(JsonUtils.toJsonString(question)).setOperatorUserId(SecurityFrameworkUtils.getLoginUserId())
                .setChangeSummary(summary));
    }

    private boolean isDescendant(Long nodeId, Long candidateParentId) {
        Long cursor = candidateParentId;
        Set<Long> visited = new HashSet<>();
        while (cursor != null && cursor != 0 && visited.add(cursor)) {
            if (Objects.equals(cursor, nodeId)) return true;
            EduKnowledgePointDO parent = knowledgePointMapper.selectById(cursor);
            cursor = parent == null ? 0L : parent.getParentId();
        }
        return false;
    }

    private void syncDescendantLevelsAndStatus(Long parentId, Integer parentLevel, Integer parentStatus) {
        for (EduKnowledgePointDO child : knowledgePointMapper.selectListByParentId(parentId)) {
            child.setLevel(parentLevel + 1);
            // 父节点停用时子节点必须停用；重新启用父节点时保留子节点原状态。
            if (Objects.equals(parentStatus, 1)) child.setStatus(1);
            knowledgePointMapper.updateById(child);
            syncDescendantLevelsAndStatus(child.getId(), child.getLevel(), child.getStatus());
        }
    }

    private void enrichKnowledgePoints(List<EduKnowledgePointDO> list) {
        if (list.isEmpty()) return;
        Set<Long> subjectIds = list.stream().map(EduKnowledgePointDO::getSubjectId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> gradeIds = list.stream().map(EduKnowledgePointDO::getGradeId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, EduSubjectDO> subjects = subjectIds.isEmpty() ? Map.of() : subjectMapper.selectBatchIds(subjectIds)
                .stream().collect(Collectors.toMap(EduSubjectDO::getId, Function.identity()));
        Map<Long, EduGradeDO> grades = gradeIds.isEmpty() ? Map.of() : gradeMapper.selectBatchIds(gradeIds)
                .stream().collect(Collectors.toMap(EduGradeDO::getId, Function.identity()));
        List<Long> ids = list.stream().map(EduKnowledgePointDO::getId).filter(Objects::nonNull).distinct().toList();
        Map<Long, EduKnowledgePointStats> catalog = new HashMap<>();
        Map<Long, EduKnowledgePointStats> evidence = new HashMap<>();
        // Bound SQL size for a large tree; query count grows per batch, never per point.
        for (int start = 0; start < ids.size(); start += 500) {
            List<Long> batch = ids.subList(start, Math.min(ids.size(), start + 500));
            relationMapper.selectQuestionCountsByKnowledgePointIds(batch).forEach(row -> catalog.put(row.getKnowledgePointId(), row));
            relationMapper.selectSnapshotStatsByKnowledgePointIds(batch).forEach(row -> evidence.put(row.getKnowledgePointId(), row));
        }
        boolean editable = canMaintainPublicContent();
        for (EduKnowledgePointDO item : list) {
            var subject = subjects.get(item.getSubjectId());
            var grade = grades.get(item.getGradeId());
            var count = catalog.get(item.getId());
            var stats = evidence.get(item.getId());
            item.setSubjectName(subject == null ? "" : subject.getName());
            item.setGradeName(grade == null ? "" : grade.getName());
            item.setQuestionCount(count == null ? 0L : count.getQuestionCount());
            item.setAnswerCount(stats == null ? 0L : stats.getAnswerCount());
            item.setWrongCount(stats == null ? 0L : stats.getWrongCount());
            item.setAccuracyRate(stats == null ? null : stats.getAccuracyRate());
            setStatsBasis(item);
            item.setEditable(editable);
        }
    }

    private void setStatsBasis(EduKnowledgePointDO item) {
        item.setStatsBasis("VERIFIED_EXAM_SNAPSHOTS");
        item.setStatsCoverageNote("仅统计核验通过试卷快照中的已复核逐题记录；缺失或损坏历史快照不参与知识点归因。错题次数为逐题错分次数，无样本正确率为空，不代表0%。");
    }

    private EduKnowledgePointDO enrichKnowledgePoint(EduKnowledgePointDO item) {
        EduSubjectDO subject = subjectMapper.selectById(item.getSubjectId());
        EduGradeDO grade = gradeMapper.selectById(item.getGradeId());
        item.setSubjectName(subject == null ? "" : subject.getName());
        item.setGradeName(grade == null ? "" : grade.getName());
        item.setQuestionCount((long) relationMapper.selectListByKnowledgePointId(item.getId()).size());
        item.setAnswerCount(Optional.ofNullable(relationMapper.selectAnswerCountByKnowledgePointId(item.getId())).orElse(0L));
        item.setWrongCount(Optional.ofNullable(relationMapper.selectWrongCountByKnowledgePointId(item.getId())).orElse(0L));
        item.setAccuracyRate(relationMapper.selectAccuracyRateByKnowledgePointId(item.getId()));
        setStatsBasis(item);
        item.setEditable(canMaintainPublicContent());
        return item;
    }

    private EduQuestionBankDO enrichBank(EduQuestionBankDO item) {
        EduSubjectDO subject = subjectMapper.selectById(item.getSubjectId());
        EduGradeDO grade = gradeMapper.selectById(item.getGradeId());
        item.setSubjectName(subject == null ? "" : subject.getName());
        item.setGradeName(grade == null ? "" : grade.getName());
        item.setQuestionCount(questionMapper.selectCountByBankId(item.getId()));
        item.setEditable(isBankWritable(item));
        return item;
    }

    private void enrichQuestions(List<EduQuestionDO> questions) {
        if (questions.isEmpty()) return;
        Map<Long, EduQuestionBankDO> banks = questionBankMapper.selectBatchIds(questions.stream().map(EduQuestionDO::getBankId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(EduQuestionBankDO::getId, Function.identity()));
        Map<Long, EduSubjectDO> subjects = subjectMapper.selectBatchIds(questions.stream().map(EduQuestionDO::getSubjectId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(EduSubjectDO::getId, Function.identity()));
        Map<Long, EduGradeDO> grades = gradeMapper.selectBatchIds(questions.stream().map(EduQuestionDO::getGradeId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(EduGradeDO::getId, Function.identity()));
        List<EduQuestionKnowledgeRelDO> relations = relationMapper.selectListByQuestionIds(questions.stream().map(EduQuestionDO::getId).toList());
        List<EduQuestionAttachmentDO> attachments = questionAttachmentMapper.selectListByQuestionIds(
                questions.stream().map(EduQuestionDO::getId).toList());
        Set<Long> pointIds = relations.stream().map(EduQuestionKnowledgeRelDO::getKnowledgePointId).collect(Collectors.toSet());
        Map<Long, EduKnowledgePointDO> points = pointIds.isEmpty() ? Collections.emptyMap()
                : knowledgePointMapper.selectBatchIds(pointIds).stream().collect(Collectors.toMap(EduKnowledgePointDO::getId, Function.identity()));
        Map<Long, List<EduQuestionKnowledgeRelDO>> relationMap = relations.stream()
                .collect(Collectors.groupingBy(EduQuestionKnowledgeRelDO::getQuestionId));
        Map<Long, List<EduQuestionAttachmentDO>> attachmentMap = attachments.stream()
                .collect(Collectors.groupingBy(EduQuestionAttachmentDO::getQuestionId));
        for (EduQuestionDO item : questions) {
            EduQuestionBankDO bank = banks.get(item.getBankId());
            EduSubjectDO subject = subjects.get(item.getSubjectId());
            EduGradeDO grade = grades.get(item.getGradeId());
            item.setBankName(bank == null ? "" : bank.getName());
            item.setSubjectName(subject == null ? "" : subject.getName());
            item.setGradeName(grade == null ? "" : grade.getName());
            List<EduQuestionKnowledgeRelDO> itemRelations = relationMap.getOrDefault(item.getId(), Collections.emptyList());
            item.setKnowledgePointIds(itemRelations.stream().map(EduQuestionKnowledgeRelDO::getKnowledgePointId).toList());
            item.setKnowledgePointNames(itemRelations.stream().map(rel -> points.get(rel.getKnowledgePointId()))
                    .filter(Objects::nonNull).map(EduKnowledgePointDO::getName).toList());
            item.setKnowledgeRelations(itemRelations);
            item.setAttachments(attachmentMap.getOrDefault(item.getId(), Collections.emptyList()));
            item.setEditable(bank != null && isBankWritable(bank));
        }
    }

    private AccessFilter resolveFilter() {
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isContentManagementAllowed()) throw exception(DATA_SCOPE_DENIED);
        boolean accessible = scope.isAllSchool() || scope.isBroadTeachingContent()
                || CollUtil.isNotEmpty(scope.getManagedSubjectIds())
                || CollUtil.isNotEmpty(scope.getTeachingSubjectGradePairs());
        return new AccessFilter(accessible, scope);
    }

    private boolean canReadBank(EduQuestionBankDO bank, EduDataScope scope) {
        if (!scope.isContentManagementAllowed()) return false;
        if (scope.isAllSchool()) return true;
        return Objects.equals(bank.getBankType(), 2)
                ? Objects.equals(bank.getOwnerUserId(), SecurityFrameworkUtils.getLoginUserId())
                : scope.permitsTeachingContent(bank.getSubjectId(), bank.getGradeId());
    }

    private boolean canMaintainPublicContent() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduDataScope scope = dataScopeService.resolveCurrent();
        return scope.isAllSchool() || userId != null
                && permissionApi.hasAnyPermissions(userId, PUBLIC_BANK_MAINTAIN_PERMISSION);
    }

    private void checkPublicContentWritable() {
        if (!canMaintainPublicContent()) throw exception(DATA_SCOPE_DENIED);
    }

    private boolean isBankWritable(EduQuestionBankDO bank) {
        if (Objects.equals(bank.getBankType(), 2)) {
            return Objects.equals(bank.getOwnerUserId(), SecurityFrameworkUtils.getLoginUserId());
        }
        return canMaintainPublicContent();
    }

    private void checkBankWritable(EduQuestionBankDO bank) {
        if (!isBankWritable(bank)) throw exception(DATA_SCOPE_DENIED);
    }

    private record AccessFilter(boolean accessible, EduDataScope scope) {}
}
