package cn.iocoder.yudao.module.ai.service.education;

import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatMessageDO;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.extension.handlers.Jackson3TypeHandler;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class EducationAgentAttachmentJsonTest {
    @Test
    void attachmentUrlsUseJsonArrayAndPreserveCommasAndUnicode() throws Exception {
        var field = AiChatMessageDO.class.getDeclaredField("attachmentUrls");
        assertThat(field.getAnnotation(TableField.class).typeHandler()).isEqualTo(Jackson3TypeHandler.class);
        var handler = new Jackson3TypeHandler(List.class, field);
        var urls = List.of("http://localhost/成绩,复核.xlsx", "http://localhost/a?name=\"test\"");
        String json = handler.toJson(urls);
        assertThat(json).startsWith("[").endsWith("]");
        assertThat(handler.parse(json)).isEqualTo(urls);
    }
}
