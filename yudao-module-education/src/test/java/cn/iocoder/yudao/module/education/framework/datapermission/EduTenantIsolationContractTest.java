package cn.iocoder.yudao.module.education.framework.datapermission;

import cn.iocoder.yudao.framework.tenant.config.TenantProperties;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.db.TenantDatabaseInterceptor;
import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.hrm.dal.dataobject.config.HrmConfigDO;
import cn.iocoder.yudao.module.hrm.dal.dataobject.employee.employment.HrmEmployeeChangeRecordDO;
import cn.iocoder.yudao.module.hrm.dal.dataobject.employee.employment.HrmEmployeeContractDO;
import cn.iocoder.yudao.module.hrm.dal.dataobject.employee.employment.HrmEmployeeQuitInfoDO;
import cn.iocoder.yudao.module.hrm.dal.dataobject.employee.employment.HrmEmployeeSalaryCardDO;
import cn.iocoder.yudao.module.hrm.dal.dataobject.employee.info.HrmEmployeeDO;
import cn.iocoder.yudao.module.hrm.dal.dataobject.insurance.employee.HrmInsuranceEmployeeInfoDO;
import cn.iocoder.yudao.module.hrm.dal.dataobject.recruit.config.HrmRecruitChannelDO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 防止后续新增或重构时意外绕过学校 tenant_id 隔离。 */
class EduTenantIsolationContractTest {

    @Test
    void everyPersonalAndTeachingTableMustBeTenantScoped() {
        Arrays.asList(EduCampusDO.class, EduAcademicYearDO.class, EduGradeDO.class, EduClassDO.class,
                EduSubjectDO.class, EduTeacherDO.class, EduStudentDO.class, EduGuardianDO.class,
                EduStudentGuardianDO.class, EduTeachingAssignmentDO.class, EduRoleDataScopeDO.class,
                EduWhiteboardDO.class, EduWhiteboardPageDO.class, EduWhiteboardVersionDO.class,
                EduWhiteboardSessionDO.class, EduWhiteboardParticipantDO.class,
                EduWhiteboardInteractionDO.class, EduWhiteboardOperationLogDO.class,
                EduWhiteboardIntelligenceLogDO.class, EduWhiteboardAssetDO.class,
                EduWhiteboardAssetKnowledgeRelDO.class,
                HrmEmployeeDO.class, HrmConfigDO.class, HrmEmployeeChangeRecordDO.class,
                HrmEmployeeContractDO.class, HrmEmployeeQuitInfoDO.class, HrmEmployeeSalaryCardDO.class,
                HrmInsuranceEmployeeInfoDO.class, HrmRecruitChannelDO.class)
                .forEach(type -> assertTrue(TenantBaseDO.class.isAssignableFrom(type),
                type.getSimpleName() + " 必须继承 TenantBaseDO"));
    }

    @Test
    void crossTenantQueriesCannotIgnoreSchoolBoundary() {
        TenantDatabaseInterceptor interceptor = new TenantDatabaseInterceptor(new TenantProperties());
        // 先初始化实体到表名的 MyBatis 元数据映射，模拟应用启动后的状态。
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), EduStudentDO.class);
        assertFalse(interceptor.ignoreTable("edu_student_profile"));
        TenantContextHolder.setTenantId(41L);
        try {
            assertEquals("41", interceptor.getTenantId().toString());
        } finally {
            TenantContextHolder.clear();
        }
    }
}
