package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.service.EduDisciplineService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 学生违纪与整改")
@RestController
@RequestMapping("/education/student-development/discipline")
public class EduDisciplineController {
    @Resource private EduDisciplineService disciplineService;

    @GetMapping("/record/page")
    @PreAuthorize("@ss.hasPermission('edu:discipline:record:query')")
    public CommonResult<PageResult<EduDisciplineRecordRespVO>> getRecordPage(@Valid EduDisciplineRecordPageReqVO reqVO) {
        return success(disciplineService.getRecordPage(reqVO));
    }
    @GetMapping("/record/get")
    @PreAuthorize("@ss.hasPermission('edu:discipline:record:query')")
    public CommonResult<EduDisciplineRecordRespVO> getRecord(@RequestParam Long id) { return success(disciplineService.getRecord(id)); }
    @PostMapping("/record/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:discipline:record:create' : 'edu:discipline:record:update')")
    public CommonResult<Long> saveRecord(@Valid @RequestBody EduDisciplineRecordSaveReqVO reqVO) { return success(disciplineService.saveRecord(reqVO)); }
    @PutMapping("/record/submit")
    @PreAuthorize("@ss.hasPermission('edu:discipline:record:update')")
    public CommonResult<Boolean> submitRecord(@RequestParam Long id) { disciplineService.submitRecord(id); return success(true); }
    @PutMapping("/record/review")
    @PreAuthorize("@ss.hasPermission('edu:discipline:record:review')")
    public CommonResult<Boolean> reviewRecord(@Valid @RequestBody EduDisciplineReviewReqVO reqVO) { disciplineService.reviewRecord(reqVO); return success(true); }
    @PutMapping("/record/archive")
    @PreAuthorize("@ss.hasPermission('edu:discipline:record:archive')")
    public CommonResult<Boolean> archiveRecord(@RequestParam Long id) { disciplineService.archiveRecord(id); return success(true); }
    @DeleteMapping("/record/delete")
    @PreAuthorize("@ss.hasPermission('edu:discipline:record:delete')")
    public CommonResult<Boolean> deleteRecord(@RequestParam Long id) { disciplineService.deleteRecord(id); return success(true); }

    @GetMapping("/rectification/page")
    @PreAuthorize("@ss.hasPermission('edu:discipline:rectification:query')")
    public CommonResult<PageResult<EduDisciplineRectificationRespVO>> getRectificationPage(@Valid EduDisciplineRectificationPageReqVO reqVO) { return success(disciplineService.getRectificationPage(reqVO)); }
    @GetMapping("/rectification/get")
    @PreAuthorize("@ss.hasPermission('edu:discipline:rectification:query')")
    public CommonResult<EduDisciplineRectificationRespVO> getRectification(@RequestParam Long id) { return success(disciplineService.getRectification(id)); }
    @PostMapping("/rectification/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:discipline:rectification:create' : 'edu:discipline:rectification:update')")
    public CommonResult<Long> saveRectification(@Valid @RequestBody EduDisciplineRectificationSaveReqVO reqVO) { return success(disciplineService.saveRectification(reqVO)); }
    @PutMapping("/rectification/submit")
    @PreAuthorize("@ss.hasPermission('edu:discipline:rectification:update')")
    public CommonResult<Boolean> submitRectification(@RequestParam Long id) { disciplineService.submitRectification(id); return success(true); }
    @PutMapping("/rectification/review")
    @PreAuthorize("@ss.hasPermission('edu:discipline:rectification:review')")
    public CommonResult<Boolean> reviewRectification(@Valid @RequestBody EduDisciplineReviewReqVO reqVO) { disciplineService.reviewRectification(reqVO); return success(true); }
    @DeleteMapping("/rectification/delete")
    @PreAuthorize("@ss.hasPermission('edu:discipline:rectification:delete')")
    public CommonResult<Boolean> deleteRectification(@RequestParam Long id) { disciplineService.deleteRectification(id); return success(true); }
}
