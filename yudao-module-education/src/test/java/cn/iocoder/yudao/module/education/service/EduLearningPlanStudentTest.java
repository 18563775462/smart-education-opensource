package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningPlanSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduLearningPlanDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduLearningPlanItemDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduLearningPlanItemMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduLearningPlanMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduSubjectMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduSubjectBiasReportMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduLearningPlanStudentTest {

    @Test
    void studentCanCreatePlanForOwnSchoolSubject() {
        EduLearningInterventionService service = new EduLearningInterventionService();
        EduSubjectMapper subjectMapper = mock(EduSubjectMapper.class);
        EduLearningPlanMapper planMapper = mock(EduLearningPlanMapper.class);
        EduLearningPlanItemMapper itemMapper = mock(EduLearningPlanItemMapper.class);
        ReflectionTestUtils.setField(service, "subjectMapper", subjectMapper);
        ReflectionTestUtils.setField(service, "planMapper", planMapper);
        ReflectionTestUtils.setField(service, "planItemMapper", itemMapper);
        when(subjectMapper.selectById(300L)).thenReturn(
                new EduSubjectDO().setId(300L).setSchoolId(7L).setStatus(0).setName("数学"));
        when(planMapper.insert(any(EduLearningPlanDO.class))).thenAnswer(invocation -> {
            EduLearningPlanDO plan = invocation.getArgument(0);
            plan.setId(88L);
            return 1;
        });

        Long id = service.saveStudentPlan(student(), request());

        assertThat(id).isEqualTo(88L);
        ArgumentCaptor<EduLearningPlanDO> planCaptor =
                ArgumentCaptor.forClass(EduLearningPlanDO.class);
        verify(planMapper).insert(planCaptor.capture());
        assertThat(planCaptor.getValue().getStudentId()).isEqualTo(1L);
        assertThat(planCaptor.getValue().getSchoolId()).isEqualTo(7L);
        assertThat(planCaptor.getValue().getTargetSubjectId()).isEqualTo(300L);
        ArgumentCaptor<EduLearningPlanItemDO> itemCaptor =
                ArgumentCaptor.forClass(EduLearningPlanItemDO.class);
        verify(itemMapper).insert(itemCaptor.capture());
        assertThat(itemCaptor.getValue().getPlanId()).isEqualTo(88L);
        assertThat(itemCaptor.getValue().getSchoolId()).isEqualTo(7L);
        assertThat(itemCaptor.getValue().getItemTitle()).isEqualTo("每天练习 5 题");
    }

    @Test
    void studentCannotCreatePlanForAnotherSchoolSubject() {
        EduLearningInterventionService service = new EduLearningInterventionService();
        EduSubjectMapper subjectMapper = mock(EduSubjectMapper.class);
        ReflectionTestUtils.setField(service, "subjectMapper", subjectMapper);
        when(subjectMapper.selectById(300L)).thenReturn(
                new EduSubjectDO().setId(300L).setSchoolId(8L).setStatus(0).setName("数学"));

        assertThatThrownBy(() -> service.saveStudentPlan(student(), request()))
                .hasMessageContaining("无权访问");
    }

    private static EduStudentDO student() {
        return new EduStudentDO().setId(1L).setSchoolId(7L).setGradeId(20L).setClassId(30L);
    }

    private static EduLearningPlanSaveReqVO request() {
        EduLearningPlanSaveReqVO request = new EduLearningPlanSaveReqVO();
        request.setTargetSubjectId(300L);
        request.setPlanTitle("两周计划");
        request.setPlanType(1);
        EduLearningPlanSaveReqVO.Item item = new EduLearningPlanSaveReqVO.Item();
        item.setItemType(1);
        item.setItemTitle("每天练习 5 题");
        item.setExpectedCount(5);
        item.setCompletedCount(0);
        request.setItems(List.of(item));
        return request;
    }
}
