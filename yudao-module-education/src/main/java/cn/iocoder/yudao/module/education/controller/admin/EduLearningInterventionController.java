package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningPlanSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningPlanStudentRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduLearningPlanDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectBiasReportDO;
import cn.iocoder.yudao.module.education.service.EduLearningInterventionService;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@RestController
@RequestMapping("/education/learning-intervention")
@Validated
public class EduLearningInterventionController {
    @Resource private EduLearningInterventionService service;

    @GetMapping("/bias/page")
    @PreAuthorize("@ss.hasPermission('edu:analysis:subject-bias-report:query')")
    public CommonResult<PageResult<EduSubjectBiasReportDO>> biasPage(@Valid EduPageReqVO reqVO) {
        return success(service.getBiasPage(reqVO));
    }

    @PostMapping("/bias/refresh")
    @PreAuthorize("@ss.hasPermission('edu:analysis:subject-bias-report:refresh')")
    public CommonResult<Long> refreshBias(@RequestParam Long studentId,
            @RequestParam(required = false) String period) {
        return success(service.refreshBias(studentId, period));
    }

    @GetMapping("/plan/page")
    @PreAuthorize("@ss.hasPermission('edu:analysis:learning-plan:query')")
    public CommonResult<PageResult<EduLearningPlanDO>> planPage(@Valid EduPageReqVO reqVO) {
        return success(service.getPlanPage(reqVO));
    }

    @GetMapping("/plan/get")
    @PreAuthorize("@ss.hasPermission('edu:analysis:learning-plan:query')")
    public CommonResult<EduLearningPlanDO> getPlan(@RequestParam Long id) { return success(service.getPlan(id)); }

    @GetMapping("/plan/students")
    @PreAuthorize("@ss.hasAnyPermissions('edu:analysis:learning-plan:query', 'edu:analysis:learning-plan:create', 'edu:analysis:learning-plan:update')")
    public CommonResult<PageResult<EduLearningPlanStudentRespVO>> planStudents(@Valid EduPageReqVO reqVO) {
        return success(service.getPlanStudentPage(reqVO));
    }

    @PostMapping("/plan/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:analysis:learning-plan:create' : 'edu:analysis:learning-plan:update')")
    public CommonResult<Long> savePlan(@Valid @RequestBody EduLearningPlanSaveReqVO reqVO) {
        return success(service.savePlan(reqVO));
    }

    @PutMapping("/plan/item-progress")
    @PreAuthorize("@ss.hasPermission('edu:analysis:learning-plan:progress')")
    public CommonResult<Boolean> updateItemProgress(@RequestParam Long itemId, @RequestParam Integer completedCount) {
        service.updateItemProgress(itemId, completedCount); return success(true);
    }

    @DeleteMapping("/plan/delete")
    @PreAuthorize("@ss.hasPermission('edu:analysis:learning-plan:delete')")
    public CommonResult<Boolean> deletePlan(@RequestParam Long id) {
        service.deletePlan(id); return success(true);
    }
}
