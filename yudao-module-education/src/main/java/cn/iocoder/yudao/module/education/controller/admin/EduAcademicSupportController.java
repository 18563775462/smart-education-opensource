package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.service.EduAcademicSupportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 教育局、调课、作息、座位与升学档案")
@RestController
@Validated
public class EduAcademicSupportController {

    @Resource private EduAcademicSupportService service;

    // ==================== 教育局 ====================

    @GetMapping("/education/bureau/page")
    @Operation(summary = "教育局分页")
    @PreAuthorize("@ss.hasPermission('edu:base:bureau:query')")
    public CommonResult<PageResult<EduBureauDO>> bureauPage(@Valid EduPageReqVO reqVO) {
        return success(service.getBureauPage(reqVO));
    }

    @GetMapping("/education/bureau/get")
    @PreAuthorize("@ss.hasPermission('edu:base:bureau:query')")
    public CommonResult<EduBureauDO> getBureau(@RequestParam Long id) {
        return success(service.getBureau(id));
    }

    @PostMapping("/education/bureau/save")
    @Operation(summary = "保存教育局")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:base:bureau:create' : 'edu:base:bureau:update')")
    public CommonResult<Long> saveBureau(@Valid @RequestBody EduBureauSaveReqVO reqVO) {
        return success(service.saveBureau(reqVO));
    }

    @DeleteMapping("/education/bureau/delete")
    @PreAuthorize("@ss.hasPermission('edu:base:bureau:delete')")
    public CommonResult<Boolean> deleteBureau(@RequestParam Long id) {
        service.deleteBureau(id);
        return success(true);
    }

    // ==================== 调课管理 ====================

    @GetMapping("/education/timetable-adjust/page")
    @Operation(summary = "调课申请分页")
    @PreAuthorize("@ss.hasPermission('edu:schedule:adjust:query')")
    public CommonResult<PageResult<EduTimetableAdjustDO>> adjustPage(@Valid EduPageReqVO reqVO) {
        return success(service.getTimetableAdjustPage(reqVO));
    }

    @GetMapping("/education/timetable-adjust/get")
    @PreAuthorize("@ss.hasPermission('edu:schedule:adjust:query')")
    public CommonResult<EduTimetableAdjustDO> getAdjust(@RequestParam Long id) {
        return success(service.getTimetableAdjust(id));
    }

    @PostMapping("/education/timetable-adjust/save")
    @Operation(summary = "保存调课申请")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:schedule:adjust:create' : 'edu:schedule:adjust:update')")
    public CommonResult<Long> saveAdjust(@Valid @RequestBody EduTimetableAdjustSaveReqVO reqVO) {
        return success(service.saveTimetableAdjust(reqVO));
    }

    @PostMapping("/education/timetable-adjust/approve")
    @Operation(summary = "审批调课申请")
    @PreAuthorize("@ss.hasPermission('edu:schedule:adjust:approve')")
    public CommonResult<Boolean> approveAdjust(@RequestParam Long id,
                                               @RequestParam Integer approveStatus,
                                               @RequestParam(required = false) String remark) {
        service.approveTimetableAdjust(id, approveStatus, remark);
        return success(true);
    }

    @PostMapping("/education/timetable-adjust/cancel")
    @Operation(summary = "取消调课申请")
    @PreAuthorize("@ss.hasPermission('edu:schedule:adjust:update')")
    public CommonResult<Boolean> cancelAdjust(@RequestParam Long id) {
        service.cancelTimetableAdjust(id);
        return success(true);
    }

    @DeleteMapping("/education/timetable-adjust/delete")
    @PreAuthorize("@ss.hasPermission('edu:schedule:adjust:delete')")
    public CommonResult<Boolean> deleteAdjust(@RequestParam Long id) {
        service.deleteTimetableAdjust(id);
        return success(true);
    }

    // ==================== 作息管理 ====================

    @GetMapping("/education/rest-schedule/page")
    @Operation(summary = "作息方案分页")
    @PreAuthorize("@ss.hasPermission('edu:schedule:rest:query')")
    public CommonResult<PageResult<EduRestScheduleDO>> restSchedulePage(@Valid EduPageReqVO reqVO) {
        return success(service.getRestSchedulePage(reqVO));
    }

    @GetMapping("/education/rest-schedule/get")
    @PreAuthorize("@ss.hasPermission('edu:schedule:rest:query')")
    public CommonResult<EduRestScheduleDO> getRestSchedule(@RequestParam Long id) {
        return success(service.getRestSchedule(id));
    }

    @GetMapping("/education/rest-schedule/items")
    @PreAuthorize("@ss.hasPermission('edu:schedule:rest:query')")
    public CommonResult<List<EduRestScheduleItemDO>> getRestScheduleItems(@RequestParam Long id) {
        return success(service.getRestScheduleItems(id));
    }

    @PostMapping("/education/rest-schedule/save")
    @Operation(summary = "保存作息方案及节次")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:schedule:rest:create' : 'edu:schedule:rest:update')")
    public CommonResult<Long> saveRestSchedule(@Valid @RequestBody EduRestScheduleSaveReqVO reqVO) {
        return success(service.saveRestSchedule(reqVO));
    }

    @DeleteMapping("/education/rest-schedule/delete")
    @PreAuthorize("@ss.hasPermission('edu:schedule:rest:delete')")
    public CommonResult<Boolean> deleteRestSchedule(@RequestParam Long id) {
        service.deleteRestSchedule(id);
        return success(true);
    }

    // ==================== 座位管理 ====================

    @GetMapping("/education/seat-plan/page")
    @Operation(summary = "座位图分页")
    @PreAuthorize("@ss.hasPermission('edu:schedule:seat:query')")
    public CommonResult<PageResult<EduSeatPlanDO>> seatPlanPage(@Valid EduPageReqVO reqVO) {
        return success(service.getSeatPlanPage(reqVO));
    }

    @GetMapping("/education/seat-plan/get")
    @PreAuthorize("@ss.hasPermission('edu:schedule:seat:query')")
    public CommonResult<EduSeatPlanDO> getSeatPlan(@RequestParam Long id) {
        return success(service.getSeatPlan(id));
    }

    @GetMapping("/education/seat-plan/items")
    @PreAuthorize("@ss.hasPermission('edu:schedule:seat:query')")
    public CommonResult<List<EduSeatPlanItemDO>> getSeatPlanItems(@RequestParam Long id) {
        return success(service.getSeatPlanItems(id));
    }

    @PostMapping("/education/seat-plan/save")
    @Operation(summary = "保存座位图及座位明细")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:schedule:seat:create' : 'edu:schedule:seat:update')")
    public CommonResult<Long> saveSeatPlan(@Valid @RequestBody EduSeatPlanSaveReqVO reqVO) {
        return success(service.saveSeatPlan(reqVO));
    }

    @PostMapping("/education/seat-plan/generate")
    @Operation(summary = "按班级学生生成座位预览")
    @PreAuthorize("@ss.hasPermission('edu:schedule:seat:query')")
    public CommonResult<List<EduSeatPlanItemRespVO>> generateSeatPlan(@RequestParam Long classId,
                                                                      @RequestParam Integer rowCount,
                                                                      @RequestParam Integer colCount) {
        return success(service.generateSeatPlan(classId, rowCount, colCount));
    }

    @DeleteMapping("/education/seat-plan/delete")
    @PreAuthorize("@ss.hasPermission('edu:schedule:seat:delete')")
    public CommonResult<Boolean> deleteSeatPlan(@RequestParam Long id) {
        service.deleteSeatPlan(id);
        return success(true);
    }

    // ==================== 升学档案 ====================

    @GetMapping("/education/enrollment-archive/page")
    @Operation(summary = "升学档案分页")
    @PreAuthorize("@ss.hasPermission('edu:exam:enrollment-archive:query')")
    public CommonResult<PageResult<EduEnrollmentArchiveDO>> archivePage(@Valid EduPageReqVO reqVO) {
        return success(service.getEnrollmentArchivePage(reqVO));
    }

    @GetMapping("/education/enrollment-archive/get")
    @PreAuthorize("@ss.hasPermission('edu:exam:enrollment-archive:query')")
    public CommonResult<EduEnrollmentArchiveDO> getArchive(@RequestParam Long id) {
        return success(service.getEnrollmentArchive(id));
    }

    @GetMapping("/education/enrollment-archive/items")
    @PreAuthorize("@ss.hasPermission('edu:exam:enrollment-archive:query')")
    public CommonResult<List<EduEnrollmentArchiveItemDO>> getArchiveItems(@RequestParam Long id) {
        return success(service.getEnrollmentArchiveItems(id));
    }

    @PostMapping("/education/enrollment-archive/save")
    @Operation(summary = "保存升学档案")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:exam:enrollment-archive:create' : 'edu:exam:enrollment-archive:update')")
    public CommonResult<Long> saveArchive(@Valid @RequestBody EduEnrollmentArchiveSaveReqVO reqVO) {
        return success(service.saveEnrollmentArchive(reqVO));
    }

    @PostMapping("/education/enrollment-archive/refresh")
    @Operation(summary = "按已发布考试刷新升学档案")
    @PreAuthorize("@ss.hasPermission('edu:exam:enrollment-archive:refresh')")
    public CommonResult<EduEnrollmentArchiveDO> refreshArchive(@RequestParam Long id) {
        return success(service.refreshEnrollmentArchive(id));
    }

    @DeleteMapping("/education/enrollment-archive/delete")
    @PreAuthorize("@ss.hasPermission('edu:exam:enrollment-archive:delete')")
    public CommonResult<Boolean> deleteArchive(@RequestParam Long id) {
        service.deleteEnrollmentArchive(id);
        return success(true);
    }
}
