package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningPlanSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningPlanStudentRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class EduLearningPlanDraftTest {
    private final EduLearningInterventionService service = new EduLearningInterventionService();
    private final EduDataScope scope = new EduDataScope();
    private final EduStudentMapper students = mock(EduStudentMapper.class);
    private final EduSubjectMapper subjects = mock(EduSubjectMapper.class);
    private final EduLearningPlanMapper plans = mock(EduLearningPlanMapper.class);
    private final EduSubjectBiasReportMapper reports = mock(EduSubjectBiasReportMapper.class);
    private final EduLearningPlanSaveReqVO request = new EduLearningPlanSaveReqVO();

    @BeforeEach
    void setup() {
        var management = mock(EduManagementService.class);
        var permissions = mock(EduDataScopeService.class);
        ReflectionTestUtils.setField(service, "managementService", management);
        ReflectionTestUtils.setField(service, "dataScopeService", permissions);
        ReflectionTestUtils.setField(service, "studentMapper", students);
        ReflectionTestUtils.setField(service, "subjectMapper", subjects);
        ReflectionTestUtils.setField(service, "planMapper", plans);
        ReflectionTestUtils.setField(service, "biasMapper", reports);
        when(management.getCurrentSchoolId()).thenReturn(7L);
        when(permissions.resolveCurrent()).thenReturn(scope);
        when(students.selectById(10L)).thenReturn(new EduStudentDO().setId(10L).setSchoolId(7L).setClassId(20L));
        when(subjects.selectById(30L)).thenReturn(new EduSubjectDO().setId(30L).setSchoolId(7L));
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(30L, 20L));
        request.setStudentId(10L); request.setTargetSubjectId(30L); request.setPlanTitle("数学巩固"); request.setPlanType(1);
    }

    @Test void ownTeachingPairCanValidateWithoutWriting() {
        assertThat(service.validatePlanDraft(request).getId()).isEqualTo(10L);
        verifyNoInteractions(plans, reports);
    }
    @Test void subjectAndClassCannotBeCombinedAcrossDifferentAssignments() {
        scope.getTeachingSubjectClassPairs().clear();
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(30L, 21L));
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(31L, 20L));
        assertThatThrownBy(() -> service.validatePlanDraft(request)).isInstanceOf(ServiceException.class);
    }
    @Test void selfStudentScopeDoesNotAuthorizeCreation() {
        scope.getTeachingSubjectClassPairs().clear(); scope.getSelfStudentIds().add(10L);
        assertThatThrownBy(() -> service.validatePlanDraft(request)).isInstanceOf(ServiceException.class);
    }
    @Test void anotherStudentsReportCannotBeAttached() {
        request.setSourceReportId(40L);
        when(reports.selectById(40L)).thenReturn(new EduSubjectBiasReportDO().setSchoolId(7L).setStudentId(11L));
        assertThatThrownBy(() -> service.validatePlanDraft(request)).isInstanceOf(ServiceException.class);
    }
    @Test void cannotTakeOverAnotherSubjectsExistingPlan() {
        request.setId(50L);
        when(plans.selectById(50L)).thenReturn(new EduLearningPlanDO().setId(50L).setStudentId(10L).setSchoolId(7L).setTargetSubjectId(31L));
        assertThatThrownBy(() -> service.validatePlanDraft(request)).isInstanceOf(ServiceException.class);
    }
    @Test void progressCannotExceedExpectedCount() {
        var item = new EduLearningPlanSaveReqVO.Item();
        item.setItemTitle("练习"); item.setItemType(1); item.setExpectedCount(1); item.setCompletedCount(2);
        request.setItems(List.of(item));
        assertThatThrownBy(() -> service.validatePlanDraft(request)).isInstanceOf(ServiceException.class);
    }

    @Test void subjectManagerCanCreateForManagedSubjectWithoutGenericStudentPermission() {
        scope.getTeachingSubjectClassPairs().clear(); scope.getManagedSubjectIds().add(30L);
        assertThat(service.validatePlanDraft(request).getId()).isEqualTo(10L);
        scope.getManagedSubjectIds().clear(); scope.getManagedSubjectIds().add(31L);
        assertThatThrownBy(() -> service.validatePlanDraft(request)).isInstanceOf(ServiceException.class);
    }

    @Test void subjectManagerCannotCrossSchoolEvenWhenSubjectMatches() {
        scope.getManagedSubjectIds().add(30L);
        when(students.selectById(10L)).thenReturn(new EduStudentDO().setId(10L).setSchoolId(8L).setClassId(20L));
        assertThatThrownBy(() -> service.validatePlanDraft(request)).isInstanceOf(ServiceException.class);
    }

    @Test void candidateEndpointRequiresStaffAndTargetSubjectScope() {
        var query = new EduPageReqVO(); query.setSubjectId(30L);
        assertThatThrownBy(() -> service.getPlanStudentPage(query)).isInstanceOf(ServiceException.class);
        scope.setContentManagementAllowed(true); scope.getTeachingSubjectClassPairs().clear();
        assertThatThrownBy(() -> service.getPlanStudentPage(query)).isInstanceOf(ServiceException.class);
        query.setSubjectId(null);
        assertThatThrownBy(() -> service.getPlanStudentPage(query)).isInstanceOf(ServiceException.class);
    }

    @Test void candidateContractDoesNotContainSensitiveProfileFields() {
        assertThat(java.util.Arrays.stream(EduLearningPlanStudentRespVO.class.getRecordComponents()).map(c -> c.getName()))
                .containsExactly("id", "name", "studentNo", "classId", "gradeId");
    }
}
