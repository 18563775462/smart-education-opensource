package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.module.ai.service.education.EducationAgentIdentityService;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2HybridRagService;
import cn.iocoder.yudao.module.ai.tool.education.EducationAgentTools;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EducationAgentV2ReadToolControllerTest {

    @Mock
    private EducationAgentTools tools;
    @Mock
    private EducationAgentIdentityService identityService;
    @Mock
    private EducationAgentV2HybridRagService hybridRagService;
    private EducationAgentV2ReadToolController controller;

    @BeforeEach
    void setUp() {
        controller = new EducationAgentV2ReadToolController();
        ReflectionTestUtils.setField(controller, "tools", tools);
        ReflectionTestUtils.setField(controller, "identityService", identityService);
        ReflectionTestUtils.setField(controller, "hybridRagService", hybridRagService);
    }

    @Test
    void portalProfileDelegatesToIdentityBoundTool() {
        var profile = new EducationAgentTools.PortalProfileView(
                "STUDENT", 11L, "测试学生", "S001", 1L, 2L, 3L, "138****0000");
        when(tools.getMyPortalProfile()).thenReturn(profile);

        var result = controller.getPortalProfile();

        assertThat(result.getData()).isSameAs(profile);
    }

    @Test
    void parentChildrenOnlyComeFromCurrentGuardianBinding() {
        when(identityService.getCurrentGuardianChildren()).thenReturn(List.of(
                new EduStudentDO().setId(11L).setName("测试学生").setStudentNo("S001")
                        .setCampusId(1L).setGradeId(2L).setClassId(3L)));

        var result = controller.getPortalChildren();

        assertThat(result.getData()).containsExactly(
                new EducationAgentTools.PortalStudentView(11L, "测试学生", "S001", 1L, 2L, 3L));
    }

}
