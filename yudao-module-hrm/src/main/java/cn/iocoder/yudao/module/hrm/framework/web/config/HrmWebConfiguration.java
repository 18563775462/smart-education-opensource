package cn.iocoder.yudao.module.hrm.framework.web.config;

import cn.iocoder.yudao.framework.swagger.config.YudaoSwaggerAutoConfiguration;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * hrm 模块的 web 组件的 Configuration
 *
 * @author 芋道源码
 */
@Configuration(proxyBeanMethods = false)
public class HrmWebConfiguration implements WebMvcConfigurer {

    /**
     * 仅保留教职工主档和账号生命周期接口。这里必须使用显式白名单，避免
     * /hrm/employee/contract、/certificate 等被 employee 前缀意外放行。
     */
    private static final Set<String> ADMIN_EMPLOYEE_ACTIONS = new HashSet<>(Arrays.asList(
            "open-account", "create", "create-list", "bound-user-id-list", "send-profile-fill-message",
            "update", "delete", "delete-list", "get", "confirm-entry", "rehire", "regular", "transfer",
            "promote", "demote", "convert-to-full-time", "quit", "cancel-quit", "page", "list",
            "simple-page", "simple-list", "export-excel", "get-import-template", "import", "status-count",
            "dept-statistics"));
    private static final Set<String> PORTAL_EMPLOYEE_ACTIONS = new HashSet<>(Arrays.asList(
            "get-bind-status", "get", "update"));

    @Value("${yudao.hrm.education-core-only:true}")
    private boolean educationCoreOnly;

    /**
     * hrm 模块的 API 分组
     */
    @Bean
    public GroupedOpenApi hrmGroupedOpenApi() {
        return YudaoSwaggerAutoConfiguration.buildGroupedOpenApi("hrm");
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        if (!educationCoreOnly) {
            return;
        }
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                    throws Exception {
                String uri = request.getRequestURI();
                if (isEducationCorePath(uri)) {
                    return true;
                }
                response.sendError(HttpServletResponse.SC_NOT_FOUND);
                return false;
            }
        }).addPathPatterns("/**/hrm/**");
    }

    static boolean isEducationCorePath(String uri) {
        String path = extractHrmPath(uri);
        if (path == null) {
            return false;
        }
        if ("/hrm/employee/config".equals(path) || path.startsWith("/hrm/employee/config/")) {
            return true;
        }
        if ("/hrm/portal/employee/field-config".equals(path)
                || path.startsWith("/hrm/portal/employee/field-config/")) {
            return true;
        }
        return isAllowedAction(path, "/hrm/employee", ADMIN_EMPLOYEE_ACTIONS)
                || isAllowedAction(path, "/hrm/portal/employee", PORTAL_EMPLOYEE_ACTIONS);
    }

    private static boolean isAllowedAction(String path, String root, Set<String> actions) {
        if (root.equals(path)) {
            return true;
        }
        if (!path.startsWith(root + "/")) {
            return false;
        }
        String action = path.substring(root.length() + 1);
        return !action.contains("/") && actions.contains(action);
    }

    private static String extractHrmPath(String uri) {
        int index = uri.indexOf("/hrm/");
        return index < 0 ? null : uri.substring(index);
    }

}
