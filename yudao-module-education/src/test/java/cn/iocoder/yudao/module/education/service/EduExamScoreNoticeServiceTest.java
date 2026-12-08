package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamScoreDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduGuardianDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentGuardianDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduExamMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduExamScoreMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduGuardianMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduMobileMessageMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentGuardianMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduExamScoreNoticeServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduExamScoreNoticeService service;
    @Mock private EduManagementService managementService;
    @Mock private EduDataScopeService dataScopeService;
    @Mock private EduAssessmentService assessmentService;
    @Mock private EduExamMapper examMapper;
    @Mock private EduExamScoreMapper scoreMapper;
    @Mock private EduStudentGuardianMapper relationMapper;
    @Mock private EduGuardianMapper guardianMapper;
    @Mock private EduMobileMessageMapper messageMapper;
    @Mock private EduMobileMessageService messageService;

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    @Test
    void publishSendsOnePrivateMessageToStudentAndBoundGuardian() {
        TenantContextHolder.setTenantId(1L);
        EduExamDO exam = new EduExamDO().setId(10L).setSchoolId(7L).setSubjectId(30L)
                .setName("九月数学月考").setStatus(1);
        EduStudentDO student = new EduStudentDO().setId(20L).setUserId(200L).setName("学生甲");
        EduExamScoreDO score = new EduExamScoreDO().setStudentId(20L).setScore(new BigDecimal("92"));
        EduStudentGuardianDO relation = new EduStudentGuardianDO().setStudentId(20L)
                .setGuardianId(40L).setBindStatus(1);
        EduGuardianDO guardian = new EduGuardianDO().setId(40L).setUserId(400L);
        when(managementService.getExam(10L)).thenReturn(exam);
        when(examMapper.lockForScoreNotice(10L, 7L, 1L)).thenReturn(10L);
        when(messageMapper.hasScorePublishedNotice(10L)).thenReturn(false);
        when(assessmentService.getScoreEntryStudents(10L)).thenReturn(List.of(student));
        when(scoreMapper.selectList(10L, 30L)).thenReturn(List.of(score));
        when(relationMapper.selectListByStudentIds(List.of(20L))).thenReturn(List.of(relation));
        when(guardianMapper.selectBatchIds(Set.of(40L))).thenReturn(List.of(guardian));

        assertThat(service.publish(10L)).isTrue();

        verify(dataScopeService).checkSchoolWide();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> recipients = ArgumentCaptor.forClass(Collection.class);
        verify(messageService).send(recipients.capture(),
                org.mockito.ArgumentMatchers.eq("SCORE_PUBLISHED"),
                org.mockito.ArgumentMatchers.eq("EXAM"),
                org.mockito.ArgumentMatchers.eq(10L),
                org.mockito.ArgumentMatchers.eq("考试成绩已发布"),
                org.mockito.ArgumentMatchers.contains("学生甲"));
        assertThat(recipients.getValue()).containsExactlyInAnyOrder(200L, 400L);
    }

    @Test
    void publishRejectsIncompleteScoresBeforeAnyMessageIsSent() {
        TenantContextHolder.setTenantId(1L);
        EduExamDO exam = new EduExamDO().setId(10L).setSchoolId(7L).setSubjectId(30L)
                .setName("九月数学月考").setStatus(1);
        EduStudentDO student = new EduStudentDO().setId(20L).setUserId(200L).setName("学生甲");
        when(managementService.getExam(10L)).thenReturn(exam);
        when(examMapper.lockForScoreNotice(10L, 7L, 1L)).thenReturn(10L);
        when(messageMapper.hasScorePublishedNotice(10L)).thenReturn(false);
        when(assessmentService.getScoreEntryStudents(10L)).thenReturn(List.of(student));
        when(scoreMapper.selectList(10L, 30L)).thenReturn(List.of());

        assertThrows(ServiceException.class, () -> service.publish(10L));

        verify(messageService, never()).send(anyCollection(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString());
    }
}
