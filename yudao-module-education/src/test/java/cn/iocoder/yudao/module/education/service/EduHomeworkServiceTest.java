package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.infra.dal.dataobject.file.FileDO;
import cn.iocoder.yudao.module.infra.service.file.FileService;
import cn.iocoder.yudao.module.education.dal.dataobject.EduHomeworkTargetDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduHomeworkSubmissionAttachmentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTeachingAssignmentDO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileHomeworkGradeReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduGuardianDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduHomeworkDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduHomeworkSubmissionDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentGuardianDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduGuardianMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduHomeworkAttachmentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduHomeworkMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduHomeworkQuestionRecordMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduHomeworkSubmissionAttachmentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduHomeworkSubmissionMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduHomeworkTargetMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentGuardianMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.DATA_SCOPE_DENIED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduHomeworkServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduHomeworkService service;
    @Mock private EduHomeworkMapper homeworkMapper;
    @Mock private EduHomeworkTargetMapper targetMapper;
    @Mock private EduHomeworkAttachmentMapper attachmentMapper;
    @Mock private EduHomeworkSubmissionMapper submissionMapper;
    @Mock private EduHomeworkQuestionRecordMapper questionRecordMapper;
    @Mock private EduHomeworkSubmissionAttachmentMapper submissionAttachmentMapper;
    @Mock private EduStudentMapper studentMapper;
    @Mock private EduStudentGuardianMapper studentGuardianMapper;
    @Mock private EduGuardianMapper guardianMapper;
    @Mock private EduMobileIdentityService identityService;
    @Mock private EduManagementService managementService;
    @Mock private EduDataScopeService dataScopeService;
    @Mock private EduMobileMessageService messageService;
    @Mock private FileService fileService;

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    private void allowCurrentTeachingScope() {
        when(targetMapper.selectByHomeworkId(10L)).thenReturn(List.of(
                new EduHomeworkTargetDO().setHomeworkId(10L).setClassId(30L)));
        when(identityService.getActiveTeacherAssignments()).thenReturn(List.of(
                new EduTeachingAssignmentDO().setClassId(30L).setSubjectId(50L)));
    }

    private void mockCurrentSchoolAndTeacher() {
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope().setSchoolId(7L));
        when(identityService.currentUserId()).thenReturn(900L);
    }

    @Test
    void gradeOnlyNotifiesStudentAndBoundGuardians() {
        EduHomeworkSubmissionDO submission = new EduHomeworkSubmissionDO().setId(11L)
                .setHomeworkId(10L).setStudentId(20L).setStatus(1);
        EduHomeworkDO homework = new EduHomeworkDO().setId(10L).setSchoolId(7L).setOwnerUserId(900L)
                .setTitle("二次函数练习").setStatus(1).setSubjectId(50L).setSemesterId(60L);
        allowCurrentTeachingScope();
        EduStudentDO student = new EduStudentDO().setId(20L).setUserId(200L);
        EduStudentGuardianDO active = new EduStudentGuardianDO().setStudentId(20L)
                .setGuardianId(40L).setBindStatus(1);
        EduStudentGuardianDO unbound = new EduStudentGuardianDO().setStudentId(20L)
                .setGuardianId(41L).setBindStatus(0);
        when(submissionMapper.selectById(11L)).thenReturn(submission);
        when(homeworkMapper.selectById(10L)).thenReturn(homework);
        mockCurrentSchoolAndTeacher();
        when(studentMapper.selectById(20L)).thenReturn(student);
        when(studentGuardianMapper.selectListByStudentId(20L)).thenReturn(List.of(active, unbound));
        when(guardianMapper.selectBatchIds(List.of(40L))).thenReturn(List.of(
                new EduGuardianDO().setId(40L).setUserId(400L)));

        EduMobileHomeworkGradeReqVO request = new EduMobileHomeworkGradeReqVO();
        request.setSubmissionId(11L);
        request.setScore(new BigDecimal("95"));
        request.setComment("思路清晰");
        service.grade(request);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> recipients = ArgumentCaptor.forClass(Collection.class);
        verify(messageService).send(recipients.capture(), eq("HOMEWORK_GRADED"), eq("HOMEWORK"),
                eq(10L), eq("作业已批改：二次函数练习"), eq("思路清晰"));
        assertThat(recipients.getValue()).containsExactlyInAnyOrder(200L, 400L);
        verify(guardianMapper).selectBatchIds(List.of(40L));
    }

    private FileDO prepareSubmissionFile() {
        TenantContextHolder.setTenantId(1L);
        FileDO file = new FileDO().setId(70L).setAccessScope(1).setTenantId(1L);
        when(fileService.getFile(70L)).thenReturn(file);
        when(submissionAttachmentMapper.selectByFileId(70L)).thenReturn(
                new EduHomeworkSubmissionAttachmentDO().setFileId(70L).setSubmissionId(11L));
        when(submissionMapper.selectById(11L)).thenReturn(new EduHomeworkSubmissionDO()
                .setId(11L).setHomeworkId(10L).setStudentId(20L));
        when(homeworkMapper.selectById(10L)).thenReturn(new EduHomeworkDO()
                .setId(10L).setOwnerUserId(900L).setSubjectId(50L).setSemesterId(60L).setStatus(1));
        when(studentMapper.selectById(20L)).thenReturn(new EduStudentDO()
                .setId(20L).setUserId(200L).setClassId(30L));
        return file;
    }

    @Test
    void studentCannotDownloadClassmatesSubmissionAttachment() {
        prepareSubmissionFile();
        when(identityService.currentUserId()).thenReturn(201L);
        ServiceException error = assertThrows(ServiceException.class,
                () -> service.requireAttachmentReadable(70L));
        assertThat(error.getCode()).isEqualTo(1_060_000_104);
    }

    @Test
    void submissionOwnerCanDownloadOwnAttachment() {
        FileDO file = prepareSubmissionFile();
        when(identityService.currentUserId()).thenReturn(200L);
        assertThat(service.requireAttachmentReadable(70L)).isSameAs(file);
    }

    @Test
    void boundParentCanDownloadButUnboundParentCannot() {
        FileDO file = prepareSubmissionFile();
        when(identityService.currentUserId()).thenReturn(400L);
        when(guardianMapper.selectByUserId(400L)).thenReturn(new EduGuardianDO().setId(40L));
        when(identityService.getGuardianChildren()).thenReturn(List.of(new EduStudentDO().setId(20L)));
        assertThat(service.requireAttachmentReadable(70L)).isSameAs(file);
        when(identityService.getGuardianChildren()).thenReturn(List.of());
        assertThrows(ServiceException.class, () -> service.requireAttachmentReadable(70L));
    }

    @Test
    void teacherLosesAttachmentAccessWhenAssignmentEnds() {
        FileDO file = prepareSubmissionFile();
        when(identityService.currentUserId()).thenReturn(900L);
        allowCurrentTeachingScope();
        assertThat(service.requireAttachmentReadable(70L)).isSameAs(file);
        when(identityService.getActiveTeacherAssignments()).thenReturn(List.of());
        assertThrows(ServiceException.class, () -> service.requireAttachmentReadable(70L));
    }

    @Test
    void teacherCannotPublishHomeworkAfterSubjectOrSemesterChanges() {
        EduHomeworkDO homework = new EduHomeworkDO().setId(10L).setSchoolId(7L).setOwnerUserId(900L)
                .setSubjectId(50L).setSemesterId(60L).setStatus(0);
        when(homeworkMapper.selectById(10L)).thenReturn(homework);
        mockCurrentSchoolAndTeacher();
        when(targetMapper.selectByHomeworkId(10L)).thenReturn(List.of(
                new EduHomeworkTargetDO().setClassId(30L)));
        when(identityService.getActiveTeacherAssignments()).thenReturn(List.of(
                new EduTeachingAssignmentDO().setClassId(30L).setSubjectId(51L)));
        ServiceException error = assertThrows(ServiceException.class, () -> service.publish(10L));
        assertThat(error.getCode()).isEqualTo(DATA_SCOPE_DENIED.getCode());
        verify(homeworkMapper, never()).updateById(any(EduHomeworkDO.class));
    }
}
