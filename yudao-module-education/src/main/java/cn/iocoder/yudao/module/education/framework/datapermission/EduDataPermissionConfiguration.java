package cn.iocoder.yudao.module.education.framework.datapermission;

import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class EduDataPermissionConfiguration {

    @Bean
    public EduDataPermissionRule eduDataPermissionRule(EduDataScopeService scopeService) {
        return new EduDataPermissionRule(scopeService);
    }
}
