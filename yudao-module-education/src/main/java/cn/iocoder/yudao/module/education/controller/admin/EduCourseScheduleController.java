package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduCourseScheduleListReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduCourseScheduleSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduCourseScheduleDO;
import cn.iocoder.yudao.module.education.service.EduManagementService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 教师排课")
@RestController
@RequestMapping("/education/course-schedule")
@Validated
public class EduCourseScheduleController {
    @Resource private EduManagementService service;

    @PostMapping("/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:schedule:timetable:create' : 'edu:schedule:timetable:update')")
    public CommonResult<Long> save(@Valid @RequestBody EduCourseScheduleSaveReqVO reqVO) {
        return success(service.saveCourseSchedule(reqVO));
    }

    @GetMapping("/get")
    @PreAuthorize("@ss.hasPermission('edu:schedule:timetable:query')")
    public CommonResult<EduCourseScheduleDO> get(@RequestParam Long id) {
        return success(service.getCourseSchedule(id));
    }

    @GetMapping("/list")
    @PreAuthorize("@ss.hasPermission('edu:schedule:timetable:query')")
    public CommonResult<List<EduCourseScheduleDO>> list(@Valid EduCourseScheduleListReqVO reqVO) {
        return success(service.getCourseScheduleList(reqVO));
    }

    @DeleteMapping("/delete")
    @PreAuthorize("@ss.hasPermission('edu:schedule:timetable:delete')")
    public CommonResult<Boolean> delete(@RequestParam Long id) {
        service.deleteCourseSchedule(id);
        return success(true);
    }
}
