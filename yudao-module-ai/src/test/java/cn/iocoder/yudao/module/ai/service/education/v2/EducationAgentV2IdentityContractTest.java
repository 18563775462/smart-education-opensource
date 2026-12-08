package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2FacadeController;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentIdentityService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.Set;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class EducationAgentV2IdentityContractTest {
    @Test void exposesOnlyAuthenticatedStableUserIdForCheckpointNamespace() {
        var controller = new EducationAgentV2FacadeController();
        var service = mock(EducationAgentIdentityService.class);
        ReflectionTestUtils.setField(controller, "identityService", service);
        var identity = new EducationAgentIdentityService.Identity(EducationAgentIdentityService.Audience.STAFF, 42L, null, null);
        when(service.resolveCurrent()).thenReturn(identity);
        when(service.allowedV2ToolNames(identity)).thenReturn(Set.of("education_search_school_knowledge"));
        var response = controller.getIdentity().getData();
        assertThat(response.getUserId()).isEqualTo(42L);
        assertThat(response.getAudience()).isEqualTo("STAFF");
        assertThat(response.getAllowedTools()).containsExactly("education_search_school_knowledge");
        assertThat(response.getToolAllowlistEnforced()).isTrue();
    }
}
