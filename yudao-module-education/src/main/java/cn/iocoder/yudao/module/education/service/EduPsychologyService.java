package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScalePageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScaleRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScaleSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychScaleDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychScaleOptionDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychScaleQuestionDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychScaleMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychScaleOptionMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychScaleQuestionMapper;
import jakarta.annotation.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_SCALE_CODE_DUPLICATE;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_SCALE_INVALID;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_SCALE_IN_USE;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_SCALE_NOT_EXISTS;

/**
 * 心理服务领域服务。
 *
 * <p>第一阶段先提供量表定义。计分区间和预警阈值是服务端确定性配置，后续 Agent V2
 * 只能解释结果或生成待确认建议，不能替代这里的计分和风险判定。</p>
 */
@Service
public class EduPsychologyService {

    @Resource private EduPsychScaleMapper scaleMapper;
    @Resource private EduPsychScaleQuestionMapper questionMapper;
    @Resource private EduPsychScaleOptionMapper optionMapper;
    @Resource private EduManagementService managementService;
    @Resource private JdbcTemplate jdbcTemplate;

    public PageResult<EduPsychScaleRespVO> getScalePage(EduPsychScalePageReqVO reqVO) {
        PageResult<EduPsychScaleDO> page = scaleMapper.selectPage(reqVO, managementService.getCurrentSchoolId());
        List<EduPsychScaleRespVO> list = page.getList().stream().map(this::toBaseResp).toList();
        return new PageResult<>(list, page.getTotal());
    }

    public EduPsychScaleRespVO getScale(Long id) {
        EduPsychScaleDO scale = validateScale(id);
        EduPsychScaleRespVO response = toBaseResp(scale);
        List<EduPsychScaleQuestionDO> questions = questionMapper.selectByScaleId(scale.getId());
        Map<Long, List<EduPsychScaleOptionDO>> optionMap = optionMapper.selectByQuestionIds(
                        questions.stream().map(EduPsychScaleQuestionDO::getId).toList()).stream()
                .collect(Collectors.groupingBy(EduPsychScaleOptionDO::getQuestionId,
                        LinkedHashMap::new, Collectors.toList()));
        response.setQuestions(questions.stream().map(question -> toQuestionResp(question,
                optionMap.getOrDefault(question.getId(), List.of()))).toList());
        response.setResultRules(parseRules(scale.getResultRuleJson()));
        return response;
    }

    /**
     * 移动端学生只能打开已启用的量表。后台详情仍使用 {@link #getScale(Long)}，
     * 这样停用量表仍可被管理员编辑，但不会被学生通过猜测 ID 访问。
     */
    public EduPsychScaleRespVO getEnabledScale(Long id) {
        EduPsychScaleDO scale = validateScale(id);
        if (!Objects.equals(scale.getStatus(), 0)) {
            throw exception(PSYCH_SCALE_INVALID, "该量表当前未启用");
        }
        return getScale(id);
    }

    public List<EduPsychScaleRespVO> getEnabledScaleOptions() {
        return scaleMapper.selectEnabled(managementService.getCurrentSchoolId()).stream()
                .map(this::toBaseResp).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveScale(EduPsychScaleSaveReqVO reqVO) {
        validateDefinition(reqVO);
        Long schoolId = managementService.getCurrentSchoolId();
        String code = reqVO.getCode().trim().toUpperCase();
        EduPsychScaleDO duplicate = scaleMapper.selectByCode(schoolId, code);
        if (duplicate != null && !Objects.equals(duplicate.getId(), reqVO.getId())) {
            throw exception(PSYCH_SCALE_CODE_DUPLICATE);
        }

        EduPsychScaleDO scale;
        if (reqVO.getId() == null) {
            scale = new EduPsychScaleDO();
            scale.setSchoolId(schoolId);
            scale.setVersionNo(1);
        } else {
            scale = validateScale(reqVO.getId());
            scale.setVersionNo((scale.getVersionNo() == null ? 1 : scale.getVersionNo()) + 1);
            removeQuestions(scale.getId());
        }
        copyScale(reqVO, scale, code);
        if (reqVO.getId() == null) scaleMapper.insert(scale); else scaleMapper.updateById(scale);
        insertQuestions(scale, reqVO.getQuestions());
        return scale.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateScaleStatus(Long id, Integer status) {
        if (status == null || status < 0 || status > 1) {
            throw exception(PSYCH_SCALE_INVALID, "状态只能为启用或停用");
        }
        EduPsychScaleDO scale = validateScale(id);
        if (status == 0 && (questionMapper.selectByScaleId(id).isEmpty()
                || parseRules(scale.getResultRuleJson()).isEmpty())) {
            throw exception(PSYCH_SCALE_INVALID, "未配置题目和结果规则的量表不能启用");
        }
        EduPsychScaleDO update = new EduPsychScaleDO();
        update.setId(id);
        update.setStatus(status);
        scaleMapper.updateById(update);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteScale(Long id) {
        EduPsychScaleDO scale = validateScale(id);
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM edu_psych_assessment WHERE tenant_id = ? AND school_id = ? AND scale_id = ? AND deleted = 0",
                Long.class, TenantContextHolder.getRequiredTenantId(), scale.getSchoolId(), scale.getId());
        if (count != null && count > 0) throw exception(PSYCH_SCALE_IN_USE);
        removeQuestions(id);
        scaleMapper.deleteById(id);
    }

    private EduPsychScaleDO validateScale(Long id) {
        EduPsychScaleDO scale = id == null ? null : scaleMapper.selectById(id);
        if (scale == null || !Objects.equals(scale.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(PSYCH_SCALE_NOT_EXISTS);
        }
        return scale;
    }

    private void validateDefinition(EduPsychScaleSaveReqVO reqVO) {
        Set<String> questionKeys = new HashSet<>();
        for (int index = 0; index < reqVO.getQuestions().size(); index++) {
            EduPsychScaleSaveReqVO.Question question = reqVO.getQuestions().get(index);
            String key = question.getTitle().trim() + "|" + question.getDimensionCode().trim().toUpperCase();
            if (!questionKeys.add(key)) throw exception(PSYCH_SCALE_INVALID, "存在重复题目");
            Set<String> optionLabels = new HashSet<>();
            for (EduPsychScaleSaveReqVO.Option option : question.getOptions()) {
                if (!optionLabels.add(option.getLabel().trim().toUpperCase())) {
                    throw exception(PSYCH_SCALE_INVALID, "第 " + (index + 1) + " 题存在重复选项标识");
                }
            }
        }
        List<EduPsychScaleSaveReqVO.ResultRule> rules = new ArrayList<>(reqVO.getResultRules());
        rules.sort((left, right) -> left.getMinScore().compareTo(right.getMinScore()));
        BigDecimal previousMax = null;
        for (EduPsychScaleSaveReqVO.ResultRule rule : rules) {
            if (rule.getMinScore().compareTo(rule.getMaxScore()) > 0) {
                throw exception(PSYCH_SCALE_INVALID, "结果规则最低分不能高于最高分");
            }
            if (previousMax != null && rule.getMinScore().compareTo(previousMax) <= 0) {
                throw exception(PSYCH_SCALE_INVALID, "结果规则分数区间不能重叠");
            }
            previousMax = rule.getMaxScore();
        }
    }

    private void copyScale(EduPsychScaleSaveReqVO source, EduPsychScaleDO target, String code) {
        target.setName(source.getName().trim());
        target.setCode(code);
        target.setScaleType(source.getScaleType());
        target.setApplicableStage(source.getApplicableStage());
        target.setDescription(StrUtil.trim(source.getDescription()));
        target.setEstimatedMinutes(source.getEstimatedMinutes());
        target.setQuestionCount(source.getQuestions().size());
        target.setResultRuleJson(JsonUtils.toJsonString(source.getResultRules()));
        target.setStatus(source.getStatus());
        target.setRemark(StrUtil.trim(source.getRemark()));
    }

    private void insertQuestions(EduPsychScaleDO scale, List<EduPsychScaleSaveReqVO.Question> definitions) {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        for (int questionIndex = 0; questionIndex < definitions.size(); questionIndex++) {
            EduPsychScaleSaveReqVO.Question definition = definitions.get(questionIndex);
            EduPsychScaleQuestionDO question = new EduPsychScaleQuestionDO();
            question.setTenantId(tenantId);
            question.setSchoolId(scale.getSchoolId());
            question.setScaleId(scale.getId());
            question.setQuestionNo(questionIndex + 1);
            question.setQuestionTitle(definition.getTitle().trim());
            question.setQuestionType(definition.getType());
            question.setDimensionCode(definition.getDimensionCode().trim().toUpperCase());
            question.setRequiredFlag(definition.getRequired());
            question.setSort(questionIndex + 1);
            questionMapper.insert(question);
            for (int optionIndex = 0; optionIndex < definition.getOptions().size(); optionIndex++) {
                EduPsychScaleSaveReqVO.Option definitionOption = definition.getOptions().get(optionIndex);
                EduPsychScaleOptionDO option = new EduPsychScaleOptionDO();
                option.setTenantId(tenantId);
                option.setSchoolId(scale.getSchoolId());
                option.setQuestionId(question.getId());
                option.setOptionLabel(definitionOption.getLabel().trim().toUpperCase());
                option.setOptionContent(definitionOption.getContent().trim());
                option.setScoreValue(definitionOption.getScore());
                option.setSort(optionIndex + 1);
                optionMapper.insert(option);
            }
        }
    }

    private void removeQuestions(Long scaleId) {
        List<Long> questionIds = questionMapper.selectByScaleId(scaleId).stream()
                .map(EduPsychScaleQuestionDO::getId).toList();
        optionMapper.deleteByQuestionIds(questionIds);
        questionMapper.deleteByScaleId(scaleId);
    }

    private EduPsychScaleRespVO toBaseResp(EduPsychScaleDO source) {
        EduPsychScaleRespVO target = new EduPsychScaleRespVO();
        target.setId(source.getId());
        target.setName(source.getName());
        target.setCode(source.getCode());
        target.setScaleType(source.getScaleType());
        target.setApplicableStage(source.getApplicableStage());
        target.setDescription(source.getDescription());
        target.setEstimatedMinutes(source.getEstimatedMinutes());
        target.setQuestionCount(source.getQuestionCount());
        target.setVersionNo(source.getVersionNo());
        target.setStatus(source.getStatus());
        target.setRemark(source.getRemark());
        target.setCreateTime(source.getCreateTime());
        return target;
    }

    private EduPsychScaleRespVO.Question toQuestionResp(EduPsychScaleQuestionDO source,
                                                        List<EduPsychScaleOptionDO> options) {
        EduPsychScaleRespVO.Question target = new EduPsychScaleRespVO.Question();
        target.setId(source.getId());
        target.setQuestionNo(source.getQuestionNo());
        target.setTitle(source.getQuestionTitle());
        target.setType(source.getQuestionType());
        target.setDimensionCode(source.getDimensionCode());
        target.setRequired(source.getRequiredFlag());
        target.setOptions(options.stream().map(option -> {
            EduPsychScaleRespVO.Option item = new EduPsychScaleRespVO.Option();
            item.setId(option.getId());
            item.setLabel(option.getOptionLabel());
            item.setContent(option.getOptionContent());
            item.setScore(option.getScoreValue());
            return item;
        }).toList());
        return target;
    }

    private List<EduPsychScaleSaveReqVO.ResultRule> parseRules(String json) {
        if (StrUtil.isBlank(json)) return List.of();
        try {
            List<EduPsychScaleSaveReqVO.ResultRule> rules = JsonUtils.parseArray(json,
                    EduPsychScaleSaveReqVO.ResultRule.class);
            return rules == null ? List.of() : rules;
        } catch (RuntimeException ignored) {
            throw exception(PSYCH_SCALE_INVALID, "结果规则 JSON 无法解析");
        }
    }
}
