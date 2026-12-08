package cn.iocoder.yudao.module.infra.framework.monitor.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class AdminServerConfigurationTest {

    @Test
    void disabledServerDoesNotRegisterItsSecurityOrDefaultUser() {
        // No database, network, servlet server, password encoder or default user
        // should be needed when the container explicitly disables monitoring.
        new ApplicationContextRunner()
                .withUserConfiguration(AdminServerConfiguration.class)
                .withPropertyValues("spring.boot.admin.server.enabled=false")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(AdminServerConfiguration.class);
                    assertThat(context).doesNotHaveBean("adminUserDetailsManager");
                    assertThat(context).doesNotHaveBean("adminServerSecurityFilterChain");
                });
    }

    @Test
    void disableConditionKeepsExistingLocalDefaultBehavior() {
        ConditionalOnProperty condition = AdminServerConfiguration.class
                .getAnnotation(ConditionalOnProperty.class);
        assertThat(condition).isNotNull();
        assertThat(condition.prefix()).isEqualTo("spring.boot.admin.server");
        assertThat(condition.name()).containsExactly("enabled");
        assertThat(condition.havingValue()).isEqualTo("true");
        assertThat(condition.matchIfMissing()).isTrue();
    }
}
