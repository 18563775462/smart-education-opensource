package cn.iocoder.yudao.module.hrm.framework.datapermission;

import cn.iocoder.yudao.framework.datapermission.core.rule.dept.DeptDataPermissionRuleCustomizer;
import cn.iocoder.yudao.module.hrm.dal.dataobject.employee.info.HrmEmployeeDO;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 教职工档案沿用系统角色的部门/本人数据范围。 */
@Configuration(proxyBeanMethods = false)
public class HrmDataPermissionConfiguration {

    @Bean
    public DeptDataPermissionRuleCustomizer hrmEmployeeDataPermissionRuleCustomizer() {
        return rule -> {
            rule.addDeptColumn(HrmEmployeeDO.class, "dept_id");
            rule.addUserColumn(HrmEmployeeDO.class, "user_id");
        };
    }
}
