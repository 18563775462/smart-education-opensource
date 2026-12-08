package cn.iocoder.yudao.module.hrm.framework.web.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HrmWebConfigurationTest {

    @Test
    void allowsOnlyEducationEmployeeCore() {
        assertTrue(HrmWebConfiguration.isEducationCorePath("/admin-api/hrm/employee/page"));
        assertTrue(HrmWebConfiguration.isEducationCorePath("/admin-api/hrm/employee/open-account"));
        assertTrue(HrmWebConfiguration.isEducationCorePath("/admin-api/hrm/employee/config/archive-field/list"));
        assertTrue(HrmWebConfiguration.isEducationCorePath("/admin-api/hrm/portal/employee/get"));
        assertTrue(HrmWebConfiguration.isEducationCorePath("/admin-api/hrm/portal/employee/field-config/list"));

        assertFalse(HrmWebConfiguration.isEducationCorePath("/admin-api/hrm/employee/contract/page"));
        assertFalse(HrmWebConfiguration.isEducationCorePath("/admin-api/hrm/employee/certificate/list"));
        assertFalse(HrmWebConfiguration.isEducationCorePath("/admin-api/hrm/recruit/candidate/page"));
        assertFalse(HrmWebConfiguration.isEducationCorePath("/admin-api/hrm/portal/employee/contact/list"));
    }
}
