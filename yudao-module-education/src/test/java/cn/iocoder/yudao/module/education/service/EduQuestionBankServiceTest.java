package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduKnowledgePointListReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduContentStatusReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionAuditReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionBatchAuditReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionKnowledgeReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;

import java.util.List;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EduQuestionBankServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduQuestionBankService service;
    @Mock private EduKnowledgePointMapper knowledgePointMapper;
    @Mock private EduQuestionBankMapper questionBankMapper;
    @Mock private EduQuestionMapper questionMapper;
    @Mock private EduQuestionKnowledgeRelMapper relationMapper;
    @Mock private EduQuestionAuditLogMapper questionAuditLogMapper;
    @Mock private EduQuestionVersionMapper questionVersionMapper;
    @Mock private EduSubjectMapper subjectMapper;
    @Mock private EduGradeMapper gradeMapper;
    @Mock private EduManagementService managementService;
    @Mock private EduDataScopeService dataScopeService;
    @Mock private PermissionApi permissionApi;
    @Mock private cn.iocoder.yudao.module.system.api.user.AdminUserApi adminUserApi;

    @Test
    void knowledgePointListUsesAssignedSubjectAndGradeScope() {
        EduDataScope scope = new EduDataScope();
        scope.getSubjectIds().add(4L);
        scope.getReferenceGradeIds().add(2L);
        scope.getTeachingSubjectGradePairs().add(new EduDataScope.SubjectGradePair(4L, 2L));
        scope.setContentManagementAllowed(true);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        EduKnowledgePointListReqVO request = new EduKnowledgePointListReqVO();
        EduKnowledgePointDO point = new EduKnowledgePointDO().setId(8L).setSubjectId(4L).setGradeId(2L).setName("有理数");
        when(knowledgePointMapper.selectList(eq(request), eq(scope)))
                .thenReturn(List.of(point));
        when(subjectMapper.selectBatchIds(java.util.Set.of(4L))).thenReturn(List.of(new EduSubjectDO().setId(4L).setName("数学")));
        when(gradeMapper.selectBatchIds(java.util.Set.of(2L))).thenReturn(List.of(new EduGradeDO().setId(2L).setName("七年级")));

        List<EduKnowledgePointDO> result = service.getKnowledgePointList(request);

        assertThat(result).singleElement().satisfies(item -> {
            assertThat(item.getSubjectName()).isEqualTo("数学");
            assertThat(item.getGradeName()).isEqualTo("七年级");
            assertThat(item.getQuestionCount()).isZero();
        });
        verify(knowledgePointMapper).selectList(eq(request), eq(scope));
    }

    @Test
    void portalAccountCannotEnterQuestionBankManagement() {
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope().setContentManagementAllowed(false));
        assertThrows(ServiceException.class,
                () -> service.getQuestionBankPage(new cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionBankPageReqVO()));
    }

    @Test
    void teacherCanModifyOwnPersonalBankButNotPublicBank() {
        EduDataScope scope = new EduDataScope().setContentManagementAllowed(true);
        scope.getTeachingSubjectGradePairs().add(new EduDataScope.SubjectGradePair(4L, 2L));
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        when(managementService.getCurrentSchoolId()).thenReturn(1L);
        EduQuestionBankDO own = new EduQuestionBankDO().setId(10L).setSchoolId(1L).setBankType(2)
                .setOwnerUserId(7L).setSubjectId(4L).setGradeId(2L);
        EduQuestionBankDO publicBank = new EduQuestionBankDO().setId(11L).setSchoolId(1L).setBankType(1)
                .setOwnerUserId(0L).setSubjectId(4L).setGradeId(2L);
        when(questionBankMapper.selectById(10L)).thenReturn(own);
        when(questionBankMapper.selectById(11L)).thenReturn(publicBank);
        when(permissionApi.hasAnyPermissions(7L, "edu:analysis:question-bank:public-maintain")).thenReturn(false);
        EduContentStatusReqVO ownStatus = new EduContentStatusReqVO();
        ownStatus.setId(10L); ownStatus.setStatus(1);
        EduContentStatusReqVO publicStatus = new EduContentStatusReqVO();
        publicStatus.setId(11L); publicStatus.setStatus(1);

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(7L);
            service.updateQuestionBankStatus(ownStatus);
            assertThrows(ServiceException.class,
                    () -> service.updateQuestionBankStatus(publicStatus));
        }
        verify(questionBankMapper).updateById((EduQuestionBankDO) org.mockito.ArgumentMatchers.<EduQuestionBankDO>argThat(
                item -> item.getId().equals(10L) && item.getStatus().equals(1)));
    }

    @Test
    void pendingPublicQuestionCannotBeEnabledBeforeApproval() {
        EduDataScope scope = new EduDataScope().setContentManagementAllowed(true).setAllSchool(true);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        when(managementService.getCurrentSchoolId()).thenReturn(1L);
        when(questionMapper.selectById(20L)).thenReturn(new EduQuestionDO().setId(20L).setSchoolId(1L)
                .setBankId(11L).setAuditStatus(1).setStatus(1));
        when(questionBankMapper.selectById(11L)).thenReturn(new EduQuestionBankDO().setId(11L).setSchoolId(1L)
                .setBankType(1).setSubjectId(4L).setGradeId(2L));
        EduContentStatusReqVO request = new EduContentStatusReqVO();
        request.setId(20L); request.setStatus(0);

        assertThrows(ServiceException.class, () -> service.updateQuestionStatus(request));
    }

    @Test
    void publicMaintainerCanApprovePendingQuestion() {
        EduDataScope scope = new EduDataScope().setContentManagementAllowed(true).setAllSchool(true);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        when(managementService.getCurrentSchoolId()).thenReturn(1L);
        when(questionMapper.selectById(20L)).thenReturn(new EduQuestionDO().setId(20L).setSchoolId(1L)
                .setBankId(11L).setAuditStatus(1).setStatus(1));
        when(questionBankMapper.selectById(11L)).thenReturn(new EduQuestionBankDO().setId(11L).setSchoolId(1L)
                .setBankType(1).setSubjectId(4L).setGradeId(2L));
        EduQuestionAuditReqVO request = new EduQuestionAuditReqVO();
        request.setId(20L); request.setAuditStatus(2); request.setAuditRemark("内容正确");

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(7L);
            service.auditQuestion(request);
        }

        verify(questionMapper).updateById((EduQuestionDO) org.mockito.ArgumentMatchers.<EduQuestionDO>argThat(item -> item.getId().equals(20L)
                && item.getAuditStatus().equals(2) && item.getStatus().equals(0)
                && item.getAuditorUserId().equals(7L) && item.getAuditTime() != null));
        verify(questionAuditLogMapper).insert((EduQuestionAuditLogDO) org.mockito.ArgumentMatchers.<EduQuestionAuditLogDO>argThat(
                item -> item.getQuestionId().equals(20L) && item.getActionType().equals(2)
                        && item.getBeforeStatus().equals(1) && item.getAfterStatus().equals(2)
                        && item.getOperatorUserId().equals(7L) && "内容正确".equals(item.getRemark())));
    }

    @Test
    void submittingPublicQuestionCreatesAuditTrail() {
        EduDataScope scope = new EduDataScope().setContentManagementAllowed(true).setAllSchool(true);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        when(managementService.getCurrentSchoolId()).thenReturn(1L);
        when(questionMapper.selectById(20L)).thenReturn(new EduQuestionDO().setId(20L).setSchoolId(1L)
                .setBankId(11L).setAuditStatus(0).setStatus(1));
        when(questionBankMapper.selectById(11L)).thenReturn(new EduQuestionBankDO().setId(11L).setSchoolId(1L)
                .setBankType(1).setSubjectId(4L).setGradeId(2L));

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(7L);
            service.submitQuestionAudit(20L);
        }

        verify(questionAuditLogMapper).insert((EduQuestionAuditLogDO) org.mockito.ArgumentMatchers.<EduQuestionAuditLogDO>argThat(
                item -> item.getQuestionId().equals(20L) && item.getActionType().equals(1)
                        && item.getBeforeStatus().equals(0) && item.getAfterStatus().equals(1)
                        && item.getOperatorUserId().equals(7L)));
    }

    @Test
    void publicMaintainerCanBatchRejectPendingQuestions() {
        EduDataScope scope = new EduDataScope().setContentManagementAllowed(true).setAllSchool(true);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        when(managementService.getCurrentSchoolId()).thenReturn(1L);
        when(questionMapper.selectById(20L)).thenReturn(new EduQuestionDO().setId(20L).setSchoolId(1L)
                .setBankId(11L).setAuditStatus(1).setStatus(1));
        when(questionMapper.selectById(21L)).thenReturn(new EduQuestionDO().setId(21L).setSchoolId(1L)
                .setBankId(11L).setAuditStatus(1).setStatus(1));
        when(questionBankMapper.selectById(11L)).thenReturn(new EduQuestionBankDO().setId(11L).setSchoolId(1L)
                .setBankType(1).setSubjectId(4L).setGradeId(2L));
        EduQuestionBatchAuditReqVO request = new EduQuestionBatchAuditReqVO();
        request.setQuestionIds(List.of(20L, 21L)); request.setAuditStatus(3); request.setAuditRemark("批量驳回");

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(7L);
            assertThat(service.batchAuditQuestions(request)).isEqualTo(2);
        }

        verify(questionMapper, times(2)).updateById((EduQuestionDO) org.mockito.ArgumentMatchers.<EduQuestionDO>argThat(
                item -> item.getAuditStatus().equals(3) && item.getStatus().equals(1)
                        && item.getAuditorUserId().equals(7L) && item.getAuditTime() != null));
    }

    @Test
    void knowledgeWeightsRequireExactlyOnePrimaryAndOneHundredPercent() {
        EduDataScope scope = new EduDataScope().setContentManagementAllowed(true).setAllSchool(true);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        when(managementService.getCurrentSchoolId()).thenReturn(1L);
        when(knowledgePointMapper.selectById(1L)).thenReturn(new EduKnowledgePointDO().setId(1L)
                .setSchoolId(1L).setSubjectId(4L).setGradeId(2L));
        when(knowledgePointMapper.selectById(2L)).thenReturn(new EduKnowledgePointDO().setId(2L)
                .setSchoolId(1L).setSubjectId(4L).setGradeId(2L));
        EduQuestionBankDO bank = new EduQuestionBankDO().setSchoolId(1L).setSubjectId(4L).setGradeId(2L);
        EduQuestionSaveReqVO request = new EduQuestionSaveReqVO();
        request.setKnowledgePoints(List.of(knowledgeSpec(1L, "0.70", true), knowledgeSpec(2L, "0.30", false)));

        List<EduQuestionKnowledgeReqVO> result = ReflectionTestUtils.invokeMethod(service,
                "normalizeKnowledgeSpecs", request, bank);
        assertThat(result).hasSize(2);

        request.setKnowledgePoints(List.of(knowledgeSpec(1L, "0.60", true), knowledgeSpec(2L, "0.30", false)));
        assertThrows(ServiceException.class, () -> ReflectionTestUtils.invokeMethod(service,
                "normalizeKnowledgeSpecs", request, bank));
    }

    private EduQuestionKnowledgeReqVO knowledgeSpec(Long id, String weight, boolean primary) {
        EduQuestionKnowledgeReqVO item = new EduQuestionKnowledgeReqVO();
        item.setKnowledgePointId(id); item.setWeight(new BigDecimal(weight)); item.setPrimary(primary);
        return item;
    }
}
