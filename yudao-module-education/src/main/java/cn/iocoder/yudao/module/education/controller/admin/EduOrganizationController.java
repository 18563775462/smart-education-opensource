package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduCatalogSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduClassPromotionPreviewRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduSchoolSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduSemesterSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.service.EduManagementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import jakarta.validation.Valid;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 智慧教育组织与基础资料")
@RestController
@RequestMapping("/education/organization")
@Validated
public class EduOrganizationController {
    @Resource private EduManagementService service;

    @PostMapping("/school/save") @Operation(summary = "保存学校")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:base:school:create' : 'edu:base:school:update')")
    public CommonResult<Long> saveSchool(@Valid @RequestBody EduSchoolSaveReqVO reqVO) { return success(service.saveSchool(reqVO)); }
    @GetMapping("/school/get") @PreAuthorize("@ss.hasPermission('edu:base:school:query')")
    public CommonResult<EduSchoolDO> getSchool(@RequestParam Long id) { return success(service.getSchool(id)); }
    @GetMapping("/school/page") @PreAuthorize("@ss.hasPermission('edu:base:school:query')")
    public CommonResult<PageResult<EduSchoolDO>> schoolPage(@Valid EduPageReqVO reqVO) { return success(service.getSchoolPage(reqVO)); }
    @DeleteMapping("/school/delete") @PreAuthorize("@ss.hasPermission('edu:base:school:delete')")
    public CommonResult<Boolean> deleteSchool(@RequestParam Long id) { service.deleteSchool(id); return success(true); }

    @PostMapping("/semester/save") @Operation(summary = "保存学期")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:base:semester:create' : 'edu:base:semester:update')")
    public CommonResult<Long> saveSemester(@Valid @RequestBody EduSemesterSaveReqVO reqVO) { return success(service.saveSemester(reqVO)); }
    @GetMapping("/semester/get") @PreAuthorize("@ss.hasPermission('edu:base:semester:query')")
    public CommonResult<EduSemesterDO> getSemester(@RequestParam Long id) { return success(service.getSemester(id)); }
    @GetMapping("/semester/page") @PreAuthorize("@ss.hasPermission('edu:base:semester:query')")
    public CommonResult<PageResult<EduSemesterDO>> semesterPage(@Valid EduPageReqVO reqVO) { return success(service.getSemesterPage(reqVO)); }
    @DeleteMapping("/semester/delete") @PreAuthorize("@ss.hasPermission('edu:base:semester:delete')")
    public CommonResult<Boolean> deleteSemester(@RequestParam Long id) { service.deleteSemester(id); return success(true); }

    @PostMapping("/campus/save") @Operation(summary = "保存校区")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:base:campus:create' : 'edu:base:campus:update')")
    public CommonResult<Long> saveCampus(@Valid @RequestBody EduCatalogSaveReqVO reqVO) { return success(service.saveCampus(reqVO)); }
    @GetMapping("/campus/get") @PreAuthorize("@ss.hasPermission('edu:base:campus:query')")
    public CommonResult<EduCampusDO> getCampus(@RequestParam Long id) { return success(service.getCampus(id)); }
    @GetMapping("/campus/page") @PreAuthorize("@ss.hasPermission('edu:base:campus:query')")
    public CommonResult<PageResult<EduCampusDO>> campusPage(@Valid EduPageReqVO reqVO) { return success(service.getCampusPage(reqVO)); }
    @DeleteMapping("/campus/delete") @PreAuthorize("@ss.hasPermission('edu:base:campus:delete')")
    public CommonResult<Boolean> deleteCampus(@RequestParam Long id) { service.deleteCampus(id); return success(true); }

    @PostMapping("/academic-year/save") @Operation(summary = "保存学年")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:base:school-year:create' : 'edu:base:school-year:update')")
    public CommonResult<Long> saveAcademicYear(@Valid @RequestBody EduCatalogSaveReqVO reqVO) { return success(service.saveAcademicYear(reqVO)); }
    @GetMapping("/academic-year/get") @PreAuthorize("@ss.hasPermission('edu:base:school-year:query')")
    public CommonResult<EduAcademicYearDO> getAcademicYear(@RequestParam Long id) { return success(service.getAcademicYear(id)); }
    @GetMapping("/academic-year/page") @PreAuthorize("@ss.hasPermission('edu:base:school-year:query')")
    public CommonResult<PageResult<EduAcademicYearDO>> academicYearPage(@Valid EduPageReqVO reqVO) { return success(service.getAcademicYearPage(reqVO)); }
    @DeleteMapping("/academic-year/delete") @PreAuthorize("@ss.hasPermission('edu:base:school-year:delete')")
    public CommonResult<Boolean> deleteAcademicYear(@RequestParam Long id) { service.deleteAcademicYear(id); return success(true); }

    @PostMapping("/grade/save") @Operation(summary = "保存年级")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:base:grade:create' : 'edu:base:grade:update')")
    public CommonResult<Long> saveGrade(@Valid @RequestBody EduCatalogSaveReqVO reqVO) { return success(service.saveGrade(reqVO)); }
    @GetMapping("/grade/get") @PreAuthorize("@ss.hasPermission('edu:base:grade:query')")
    public CommonResult<EduGradeDO> getGrade(@RequestParam Long id) { return success(service.getGrade(id)); }
    @GetMapping("/grade/page") @PreAuthorize("@ss.hasPermission('edu:base:grade:query')")
    public CommonResult<PageResult<EduGradeDO>> gradePage(@Valid EduPageReqVO reqVO) { return success(service.getGradePage(reqVO)); }
    @DeleteMapping("/grade/delete") @PreAuthorize("@ss.hasPermission('edu:base:grade:delete')")
    public CommonResult<Boolean> deleteGrade(@RequestParam Long id) { service.deleteGrade(id); return success(true); }

    @PostMapping("/class/save") @Operation(summary = "保存班级")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:base:class:create' : 'edu:base:class:update')")
    public CommonResult<Long> saveClass(@Valid @RequestBody EduCatalogSaveReqVO reqVO) { return success(service.saveClass(reqVO)); }
    @GetMapping("/class/get") @PreAuthorize("@ss.hasPermission('edu:base:class:query')")
    public CommonResult<EduClassDO> getClassInfo(@RequestParam Long id) { return success(service.getClass(id)); }
    @GetMapping("/class/page") @PreAuthorize("@ss.hasPermission('edu:base:class:query')")
    public CommonResult<PageResult<EduClassDO>> classPage(@Valid EduPageReqVO reqVO) { return success(service.getClassPage(reqVO)); }
    @DeleteMapping("/class/delete") @PreAuthorize("@ss.hasPermission('edu:base:class:delete')")
    public CommonResult<Boolean> deleteClass(@RequestParam Long id) { service.deleteClass(id); return success(true); }

    @GetMapping("/class/promotion/preview") @Operation(summary = "预览学年升年级")
    @PreAuthorize("@ss.hasPermission('edu:base:class:promote')")
    public CommonResult<EduClassPromotionPreviewRespVO> previewClassPromotion(@RequestParam Long academicYearId) {
        return success(service.previewClassPromotion(academicYearId));
    }
    @PostMapping("/class/promotion/apply") @Operation(summary = "确认执行学年升年级")
    @PreAuthorize("@ss.hasPermission('edu:base:class:promote')")
    public CommonResult<EduManagementService.PromotionResult> applyClassPromotion(@RequestParam Long academicYearId) {
        return success(service.applyClassPromotion(academicYearId));
    }

    @PostMapping("/subject/save") @Operation(summary = "保存学科")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:base:subject:create' : 'edu:base:subject:update')")
    public CommonResult<Long> saveSubject(@Valid @RequestBody EduCatalogSaveReqVO reqVO) { return success(service.saveSubject(reqVO)); }
    @GetMapping("/subject/get") @PreAuthorize("@ss.hasPermission('edu:base:subject:query')")
    public CommonResult<EduSubjectDO> getSubject(@RequestParam Long id) { return success(service.getSubject(id)); }
    @GetMapping("/subject/page") @PreAuthorize("@ss.hasPermission('edu:base:subject:query')")
    public CommonResult<PageResult<EduSubjectDO>> subjectPage(@Valid EduPageReqVO reqVO) { return success(service.getSubjectPage(reqVO)); }
    @DeleteMapping("/subject/delete") @PreAuthorize("@ss.hasPermission('edu:base:subject:delete')")
    public CommonResult<Boolean> deleteSubject(@RequestParam Long id) { service.deleteSubject(id); return success(true); }
}
