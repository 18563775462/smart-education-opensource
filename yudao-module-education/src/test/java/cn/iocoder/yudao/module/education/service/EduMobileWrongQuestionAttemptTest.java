package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionAttemptSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionAttemptDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduWrongQuestionAttemptMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWrongQuestionMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduMobileWrongQuestionAttemptTest {

    @Test
    void studentCannotReadAnotherStudentsWrongQuestion() {
        EduLearningInterventionService service = new EduLearningInterventionService();
        EduWrongQuestionMapper wrongMapper = mock(EduWrongQuestionMapper.class);
        EduManagementService managementService = mock(EduManagementService.class);
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", wrongMapper);
        ReflectionTestUtils.setField(service, "managementService", managementService);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(wrongMapper.selectById(50L)).thenReturn(
                new EduWrongQuestionDO().setId(50L).setSchoolId(7L).setStudentId(2L));

        assertThatThrownBy(() -> service.getStudentAttempts(1L, 50L))
                .hasMessageContaining("无权访问");
    }

    @Test
    void studentAttemptUsesCurrentStudentAndServerSchool() {
        EduLearningInterventionService service = new EduLearningInterventionService();
        EduWrongQuestionMapper wrongMapper = mock(EduWrongQuestionMapper.class);
        EduWrongQuestionAttemptMapper attemptMapper = mock(EduWrongQuestionAttemptMapper.class);
        EduManagementService managementService = mock(EduManagementService.class);
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", wrongMapper);
        ReflectionTestUtils.setField(service, "attemptMapper", attemptMapper);
        ReflectionTestUtils.setField(service, "managementService", managementService);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(wrongMapper.selectById(50L)).thenReturn(
                new EduWrongQuestionDO().setId(50L).setSchoolId(7L).setStudentId(1L)
                        .setSourceId(900L));
        when(attemptMapper.insert(any(EduWrongQuestionAttemptDO.class))).thenAnswer(invocation -> {
            EduWrongQuestionAttemptDO row = invocation.getArgument(0);
            row.setId(100L);
            return 1;
        });
        EduWrongQuestionAttemptSaveReqVO req = new EduWrongQuestionAttemptSaveReqVO();
        req.setWrongQuestionId(50L);
        req.setAnswerResult("x = 3");
        req.setCorrectFlag(true);
        req.setDurationSeconds(30);

        Long id = service.saveStudentAttempt(1L, req);

        ArgumentCaptor<EduWrongQuestionAttemptDO> captor =
                ArgumentCaptor.forClass(EduWrongQuestionAttemptDO.class);
        verify(attemptMapper).insert(captor.capture());
        EduWrongQuestionAttemptDO saved = captor.getValue();
        assertThat(id).isEqualTo(100L);
        assertThat(saved.getStudentId()).isEqualTo(1L);
        assertThat(saved.getSchoolId()).isEqualTo(7L);
        assertThat(saved.getWrongQuestionId()).isEqualTo(50L);
        assertThat(saved.getSourceId()).isEqualTo(900L);
        assertThat(saved.getCorrectFlag()).isTrue();
        assertThat(saved.getDurationSeconds()).isEqualTo(30);
    }

    @Test
    void studentMasterStatusOnlyUpdatesOwnWrongQuestion() {
        EduLearningInterventionService service = new EduLearningInterventionService();
        EduWrongQuestionMapper wrongMapper = mock(EduWrongQuestionMapper.class);
        EduManagementService managementService = mock(EduManagementService.class);
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", wrongMapper);
        ReflectionTestUtils.setField(service, "managementService", managementService);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(wrongMapper.selectById(50L)).thenReturn(
                new EduWrongQuestionDO().setId(50L).setSchoolId(7L).setStudentId(1L));

        service.updateStudentWrongQuestionMasterStatus(1L, 50L, 1);

        ArgumentCaptor<EduWrongQuestionDO> captor =
                ArgumentCaptor.forClass(EduWrongQuestionDO.class);
        verify(wrongMapper).updateById(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo(50L);
        assertThat(captor.getValue().getMasterStatus()).isEqualTo(1);
    }

    @Test
    void studentCannotMarkAnotherStudentsWrongQuestion() {
        EduLearningInterventionService service = new EduLearningInterventionService();
        EduWrongQuestionMapper wrongMapper = mock(EduWrongQuestionMapper.class);
        EduManagementService managementService = mock(EduManagementService.class);
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", wrongMapper);
        ReflectionTestUtils.setField(service, "managementService", managementService);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(wrongMapper.selectById(50L)).thenReturn(
                new EduWrongQuestionDO().setId(50L).setSchoolId(7L).setStudentId(2L));

        assertThatThrownBy(() ->
                service.updateStudentWrongQuestionMasterStatus(1L, 50L, 1))
                .hasMessageContaining("无权访问");
        verify(wrongMapper, never()).updateById(any(EduWrongQuestionDO.class));
    }
}
