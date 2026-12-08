package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.dal.dataobject.EduClassNoticeDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduClassNoticeTargetDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduGuardianDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentGuardianDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduClassMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduClassNoticeAttachmentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduClassNoticeMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduClassNoticeTargetMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduGuardianMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentGuardianMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduClassNoticeServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduClassNoticeService service;
    @Mock private EduClassNoticeMapper classNoticeMapper;
    @Mock private EduClassNoticeTargetMapper targetMapper;
    @Mock private EduClassNoticeAttachmentMapper attachmentMapper;
    @Mock private EduClassMapper classMapper;
    @Mock private EduStudentMapper studentMapper;
    @Mock private EduStudentGuardianMapper relationMapper;
    @Mock private EduGuardianMapper guardianMapper;
    @Mock private EduMobileIdentityService identityService;
    @Mock private EduMobileMessageService messageService;
    @Mock private EduManagementService managementService;

    @Test
    void publishOnlyNotifiesBoundGuardians() {
        EduClassNoticeDO notice = new EduClassNoticeDO().setId(10L).setOwnerUserId(900L)
                .setTitle("周五家长会").setContent("请准时参加").setStatus(0);
        EduStudentDO student = new EduStudentDO().setId(20L).setUserId(200L).setClassId(30L);
        EduStudentGuardianDO active = new EduStudentGuardianDO().setStudentId(20L)
                .setGuardianId(40L).setBindStatus(1);
        EduStudentGuardianDO unbound = new EduStudentGuardianDO().setStudentId(20L)
                .setGuardianId(41L).setBindStatus(0);
        when(identityService.currentUserId()).thenReturn(900L);
        when(classNoticeMapper.selectById(10L)).thenReturn(notice);
        when(targetMapper.selectByNoticeId(10L)).thenReturn(List.of(
                new EduClassNoticeTargetDO().setNoticeId(10L).setClassId(30L)));
        when(studentMapper.selectListByClassIds(List.of(30L))).thenReturn(List.of(student));
        when(relationMapper.selectListByStudentIds(List.of(20L))).thenReturn(List.of(active, unbound));
        when(guardianMapper.selectBatchIds(List.of(40L))).thenReturn(List.of(
                new EduGuardianDO().setId(40L).setUserId(400L)));

        service.publish(10L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> recipients = ArgumentCaptor.forClass(Collection.class);
        verify(messageService).send(recipients.capture(), eq("CLASS_NOTICE"), eq("CLASS_NOTICE"),
                eq(10L), eq("周五家长会"), eq("请准时参加"));
        assertThat(recipients.getValue()).containsExactlyInAnyOrder(200L, 400L);
        verify(guardianMapper).selectBatchIds(List.of(40L));
    }
}
