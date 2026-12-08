package cn.iocoder.yudao.framework.apilog.core.interceptor;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import cn.iocoder.yudao.framework.common.util.spring.SpringUtils;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

class ApiAccessLogInterceptorTest {
    @Test void consoleLogKeepsTimingWithoutBodyQueryOrAuthorization() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(ApiAccessLogInterceptor.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try (var spring = mockStatic(SpringUtils.class)) {
            spring.when(SpringUtils::isProd).thenReturn(false);
            var request = new MockHttpServletRequest("POST", "/admin-api/system/auth/login");
            request.setContentType("application/json");
            request.setContent("{\"password\":\"secret-fixture\",\"studentAnswer\":\"private-fixture\"}".getBytes());
            request.setParameter("token", "query-fixture");
            request.addHeader("Authorization", "Bearer header-fixture");
            var response = new MockHttpServletResponse();
            var interceptor = new ApiAccessLogInterceptor();
            assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
            interceptor.afterCompletion(request, response, new Object(), null);
            String logs = String.join("\n", appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
            assertThat(logs).contains("POST", "/admin-api/system/auth/login", "耗时")
                    .doesNotContain("secret-fixture", "private-fixture", "query-fixture", "header-fixture");
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}
