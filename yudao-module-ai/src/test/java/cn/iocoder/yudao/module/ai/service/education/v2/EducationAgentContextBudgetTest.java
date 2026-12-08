package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatReqVO;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class EducationAgentContextBudgetTest {
    @Test void boundsChineseBytesAndLeavesOutputRoom() {
        var message=new EducationAgentV2ModelChatReqVO.Message();message.setRole("user");
        var request=new EducationAgentV2ModelChatReqVO(); request.setMessages(List.of(message));
        message.setContent("数学".repeat(10000));
        assertThatCode(()->EducationAgentV2ModelProxyService.validateContextSize(request)).doesNotThrowAnyException();
        message.setContent("中".repeat(90000));
        assertThatThrownBy(()->EducationAgentV2ModelProxyService.validateContextSize(request)).isInstanceOf(IllegalArgumentException.class);
    }
}
