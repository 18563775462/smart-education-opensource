package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScaleSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychScaleDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychScaleOptionDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychScaleQuestionDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychScaleMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychScaleOptionMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychScaleQuestionMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduPsychologyServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduPsychologyService service;
    @Mock private EduPsychScaleMapper scaleMapper;
    @Mock private EduPsychScaleQuestionMapper questionMapper;
    @Mock private EduPsychScaleOptionMapper optionMapper;
    @Mock private EduManagementService managementService;
    @Mock private JdbcTemplate jdbcTemplate;

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    @Test
    void saveScalePersistsNormalizedNestedDefinition() {
        TenantContextHolder.setTenantId(9L);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        doAnswer(invocation -> {
            invocation.<EduPsychScaleDO>getArgument(0).setId(100L);
            return 1;
        }).when(scaleMapper).insert(any(EduPsychScaleDO.class));
        AtomicLong questionId = new AtomicLong(200L);
        doAnswer(invocation -> {
            invocation.<EduPsychScaleQuestionDO>getArgument(0).setId(questionId.getAndIncrement());
            return 1;
        }).when(questionMapper).insert(any(EduPsychScaleQuestionDO.class));

        Long id = service.saveScale(validRequest());

        assertEquals(100L, id);
        ArgumentCaptor<EduPsychScaleDO> scaleCaptor = ArgumentCaptor.forClass(EduPsychScaleDO.class);
        verify(scaleMapper).insert(scaleCaptor.capture());
        assertEquals("EDU-MOOD-01", scaleCaptor.getValue().getCode());
        assertEquals(1, scaleCaptor.getValue().getQuestionCount());
        verify(questionMapper).insert(any(EduPsychScaleQuestionDO.class));
        verify(optionMapper, org.mockito.Mockito.times(4)).insert(any(EduPsychScaleOptionDO.class));
    }

    @Test
    void saveScaleRejectsDuplicateSchoolCode() {
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        EduPsychScaleDO duplicate = new EduPsychScaleDO();
        duplicate.setId(88L);
        when(scaleMapper.selectByCode(7L, "EDU-MOOD-01")).thenReturn(duplicate);

        assertThrows(ServiceException.class, () -> service.saveScale(validRequest()));
        verify(scaleMapper, never()).insert(any(EduPsychScaleDO.class));
    }

    @Test
    void saveScaleRejectsOverlappingScoreRules() {
        EduPsychScaleSaveReqVO request = validRequest();
        request.setResultRules(List.of(rule(0, 5, 0, false), rule(5, 10, 2, true)));

        assertThrows(ServiceException.class, () -> service.saveScale(request));
        verify(managementService, never()).getCurrentSchoolId();
    }

    @Test
    void deleteScaleRejectsScaleWithAssessments() {
        TenantContextHolder.setTenantId(9L);
        EduPsychScaleDO scale = new EduPsychScaleDO();
        scale.setId(100L);
        scale.setSchoolId(7L);
        when(scaleMapper.selectById(100L)).thenReturn(scale);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), eq(9L), eq(7L), eq(100L)))
                .thenReturn(1L);

        assertThrows(ServiceException.class, () -> service.deleteScale(100L));
        verify(scaleMapper, never()).deleteById(100L);
    }

    @Test
    void getEnabledScaleRejectsDisabledScale() {
        EduPsychScaleDO scale = new EduPsychScaleDO();
        scale.setId(100L);
        scale.setSchoolId(7L);
        scale.setStatus(1);
        when(scaleMapper.selectById(100L)).thenReturn(scale);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);

        assertThrows(ServiceException.class, () -> service.getEnabledScale(100L));
        verify(questionMapper, never()).selectByScaleId(100L);
    }

    private EduPsychScaleSaveReqVO validRequest() {
        EduPsychScaleSaveReqVO request = new EduPsychScaleSaveReqVO();
        request.setName("学生情绪状态筛查");
        request.setCode(" edu-mood-01 ");
        request.setScaleType(2);
        request.setApplicableStage(2);
        request.setDescription("校内非诊断性筛查");
        request.setEstimatedMinutes(5);
        request.setStatus(1);
        request.setQuestions(List.of(question()));
        request.setResultRules(List.of(rule(0, 3, 0, false), rule(4, 12, 2, true)));
        return request;
    }

    private EduPsychScaleSaveReqVO.Question question() {
        EduPsychScaleSaveReqVO.Question question = new EduPsychScaleSaveReqVO.Question();
        question.setTitle("最近一周，我能保持平稳的情绪");
        question.setType(1);
        question.setDimensionCode("mood");
        question.setRequired(true);
        question.setOptions(List.of(option("A", "从不", 0), option("B", "偶尔", 1),
                option("C", "经常", 2), option("D", "总是", 3)));
        return question;
    }

    private EduPsychScaleSaveReqVO.Option option(String label, String content, int score) {
        EduPsychScaleSaveReqVO.Option option = new EduPsychScaleSaveReqVO.Option();
        option.setLabel(label);
        option.setContent(content);
        option.setScore(BigDecimal.valueOf(score));
        return option;
    }

    private EduPsychScaleSaveReqVO.ResultRule rule(int min, int max, int riskLevel, boolean warning) {
        EduPsychScaleSaveReqVO.ResultRule rule = new EduPsychScaleSaveReqVO.ResultRule();
        rule.setMinScore(BigDecimal.valueOf(min));
        rule.setMaxScore(BigDecimal.valueOf(max));
        rule.setRiskLevel(riskLevel);
        rule.setResultSummary("结果说明");
        rule.setWarning(warning);
        return rule;
    }
}
