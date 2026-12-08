package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.service.EduStudentDevelopmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.module.education.service.EduStudentDevelopmentService.*;

@Tag(name = "管理后台 - 学生发展")
@RestController
@RequestMapping("/education/student-development")
public class EduStudentDevelopmentController {

    @Resource private EduStudentDevelopmentService studentDevelopmentService;

    @GetMapping("/growth/page")
    @Operation(summary = "获得成长档案分页")
    @PreAuthorize("@ss.hasPermission('edu:student-development:growth:query')")
    public CommonResult<PageResult<EduStudentGrowthRespVO>> getGrowthPage(@Valid EduStudentGrowthPageReqVO reqVO) {
        return success(studentDevelopmentService.getGrowthPage(reqVO, GROWTH_TYPES));
    }

    @GetMapping("/growth/get")
    @PreAuthorize("@ss.hasPermission('edu:student-development:growth:query')")
    public CommonResult<EduStudentGrowthRespVO> getGrowth(@RequestParam Long id) {
        return success(studentDevelopmentService.getGrowth(id, GROWTH_TYPES));
    }

    @PostMapping("/growth/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:student-development:growth:create' : 'edu:student-development:growth:update')")
    public CommonResult<Long> saveGrowth(@Valid @RequestBody EduStudentGrowthSaveReqVO reqVO) {
        return success(studentDevelopmentService.saveGrowth(reqVO, GROWTH_TYPES, null));
    }

    @PutMapping("/growth/submit")
    @PreAuthorize("@ss.hasPermission('edu:student-development:growth:update')")
    public CommonResult<Boolean> submitGrowth(@RequestParam Long id) {
        studentDevelopmentService.submitGrowth(id, GROWTH_TYPES); return success(true);
    }

    @PutMapping("/growth/review")
    @PreAuthorize("@ss.hasPermission('edu:student-development:growth:review')")
    public CommonResult<Boolean> reviewGrowth(@Valid @RequestBody EduStudentGrowthReviewReqVO reqVO) {
        studentDevelopmentService.reviewGrowth(reqVO, GROWTH_TYPES); return success(true);
    }

    @DeleteMapping("/growth/delete")
    @PreAuthorize("@ss.hasPermission('edu:student-development:growth:delete')")
    public CommonResult<Boolean> deleteGrowth(@RequestParam Long id) {
        studentDevelopmentService.deleteGrowth(id, GROWTH_TYPES); return success(true);
    }

    @GetMapping("/honor/page")
    @Operation(summary = "获得荣誉记录分页")
    @PreAuthorize("@ss.hasPermission('edu:student-development:honor:query')")
    public CommonResult<PageResult<EduStudentGrowthRespVO>> getHonorPage(@Valid EduStudentGrowthPageReqVO reqVO) {
        return success(studentDevelopmentService.getGrowthPage(reqVO, HONOR_TYPES));
    }

    @GetMapping("/honor/get")
    @PreAuthorize("@ss.hasPermission('edu:student-development:honor:query')")
    public CommonResult<EduStudentGrowthRespVO> getHonor(@RequestParam Long id) {
        return success(studentDevelopmentService.getGrowth(id, HONOR_TYPES));
    }

    @PostMapping("/honor/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:student-development:honor:create' : 'edu:student-development:honor:update')")
    public CommonResult<Long> saveHonor(@Valid @RequestBody EduStudentGrowthSaveReqVO reqVO) {
        return success(studentDevelopmentService.saveGrowth(reqVO, HONOR_TYPES, 2));
    }

    @PutMapping("/honor/submit")
    @PreAuthorize("@ss.hasPermission('edu:student-development:honor:update')")
    public CommonResult<Boolean> submitHonor(@RequestParam Long id) {
        studentDevelopmentService.submitGrowth(id, HONOR_TYPES); return success(true);
    }

    @PutMapping("/honor/review")
    @PreAuthorize("@ss.hasPermission('edu:student-development:honor:review')")
    public CommonResult<Boolean> reviewHonor(@Valid @RequestBody EduStudentGrowthReviewReqVO reqVO) {
        studentDevelopmentService.reviewGrowth(reqVO, HONOR_TYPES); return success(true);
    }

    @DeleteMapping("/honor/delete")
    @PreAuthorize("@ss.hasPermission('edu:student-development:honor:delete')")
    public CommonResult<Boolean> deleteHonor(@RequestParam Long id) {
        studentDevelopmentService.deleteGrowth(id, HONOR_TYPES); return success(true);
    }

    @GetMapping("/activity/page")
    @Operation(summary = "获得实践活动分页")
    @PreAuthorize("@ss.hasPermission('edu:student-development:activity:query')")
    public CommonResult<PageResult<EduStudentGrowthRespVO>> getActivityPage(@Valid EduStudentGrowthPageReqVO reqVO) {
        return success(studentDevelopmentService.getGrowthPage(reqVO, ACTIVITY_TYPES));
    }

    @GetMapping("/activity/get")
    @PreAuthorize("@ss.hasPermission('edu:student-development:activity:query')")
    public CommonResult<EduStudentGrowthRespVO> getActivity(@RequestParam Long id) {
        return success(studentDevelopmentService.getGrowth(id, ACTIVITY_TYPES));
    }

    @PostMapping("/activity/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:student-development:activity:create' : 'edu:student-development:activity:update')")
    public CommonResult<Long> saveActivity(@Valid @RequestBody EduStudentGrowthSaveReqVO reqVO) {
        return success(studentDevelopmentService.saveGrowth(reqVO, ACTIVITY_TYPES, 3));
    }

    @PutMapping("/activity/submit")
    @PreAuthorize("@ss.hasPermission('edu:student-development:activity:update')")
    public CommonResult<Boolean> submitActivity(@RequestParam Long id) {
        studentDevelopmentService.submitGrowth(id, ACTIVITY_TYPES); return success(true);
    }

    @PutMapping("/activity/review")
    @PreAuthorize("@ss.hasPermission('edu:student-development:activity:review')")
    public CommonResult<Boolean> reviewActivity(@Valid @RequestBody EduStudentGrowthReviewReqVO reqVO) {
        studentDevelopmentService.reviewGrowth(reqVO, ACTIVITY_TYPES); return success(true);
    }

    @DeleteMapping("/activity/delete")
    @PreAuthorize("@ss.hasPermission('edu:student-development:activity:delete')")
    public CommonResult<Boolean> deleteActivity(@RequestParam Long id) {
        studentDevelopmentService.deleteGrowth(id, ACTIVITY_TYPES); return success(true);
    }

    @GetMapping("/quality/page")
    @Operation(summary = "获得综合素质评价分页")
    @PreAuthorize("@ss.hasPermission('edu:student-development:quality:query')")
    public CommonResult<PageResult<EduStudentQualityRespVO>> getQualityPage(@Valid EduStudentQualityPageReqVO reqVO) {
        return success(studentDevelopmentService.getQualityPage(reqVO));
    }

    @GetMapping("/quality/get")
    @PreAuthorize("@ss.hasPermission('edu:student-development:quality:query')")
    public CommonResult<EduStudentQualityRespVO> getQuality(@RequestParam Long id) {
        return success(studentDevelopmentService.getQuality(id));
    }

    @PostMapping("/quality/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:student-development:quality:create' : 'edu:student-development:quality:update')")
    public CommonResult<Long> saveQuality(@Valid @RequestBody EduStudentQualitySaveReqVO reqVO) {
        return success(studentDevelopmentService.saveQuality(reqVO));
    }

    @PutMapping("/quality/submit")
    @PreAuthorize("@ss.hasPermission('edu:student-development:quality:update')")
    public CommonResult<Boolean> submitQuality(@RequestParam Long id) {
        studentDevelopmentService.submitQuality(id); return success(true);
    }

    @PutMapping("/quality/review")
    @PreAuthorize("@ss.hasPermission('edu:student-development:quality:review')")
    public CommonResult<Boolean> reviewQuality(@Valid @RequestBody EduStudentQualityReviewReqVO reqVO) {
        studentDevelopmentService.reviewQuality(reqVO); return success(true);
    }

    @DeleteMapping("/quality/delete")
    @PreAuthorize("@ss.hasPermission('edu:student-development:quality:delete')")
    public CommonResult<Boolean> deleteQuality(@RequestParam Long id) {
        studentDevelopmentService.deleteQuality(id); return success(true);
    }
}
