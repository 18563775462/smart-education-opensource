package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.apilog.core.annotation.ApiAccessLog;
import cn.iocoder.yudao.framework.apilog.core.enums.OperateTypeEnum;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.framework.excel.core.util.ExcelUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.service.EduManagementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 智慧教育人员")
@RestController
@RequestMapping("/education/people")
@Validated
public class EduPeopleController {
    @Resource private EduManagementService service;

    @PostMapping("/teacher/save") @Operation(summary = "保存教师扩展档案")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:base:teacher-profile:create' : 'edu:base:teacher-profile:update')")
    public CommonResult<Long> saveTeacher(@Valid @RequestBody EduTeacherSaveReqVO reqVO) { return success(service.saveTeacher(reqVO)); }
    @GetMapping("/teacher/get") @PreAuthorize("@ss.hasPermission('edu:base:teacher-profile:query')")
    public CommonResult<EduTeacherDO> getTeacher(@RequestParam Long id) { return success(service.getTeacher(id)); }
    @GetMapping("/teacher/page") @PreAuthorize("@ss.hasPermission('edu:base:teacher-profile:query')")
    public CommonResult<PageResult<EduTeacherDO>> teacherPage(@Valid EduPageReqVO reqVO) { return success(service.getTeacherPage(reqVO)); }
    @DeleteMapping("/teacher/delete") @PreAuthorize("@ss.hasPermission('edu:base:teacher-profile:delete')")
    public CommonResult<Boolean> deleteTeacher(@RequestParam Long id) { service.deleteTeacher(id); return success(true); }

    @PostMapping("/student/save") @Operation(summary = "保存学生档案")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:base:student-profile:create' : 'edu:base:student-profile:update')")
    public CommonResult<Long> saveStudent(@Valid @RequestBody EduStudentSaveReqVO reqVO) { return success(service.saveStudent(reqVO)); }
    @GetMapping("/student/get") @PreAuthorize("@ss.hasPermission('edu:base:student-profile:query')")
    public CommonResult<EduStudentDO> getStudent(@RequestParam Long id) { return success(service.getStudent(id)); }
    @GetMapping("/student/page") @PreAuthorize("@ss.hasPermission('edu:base:student-profile:query')")
    public CommonResult<PageResult<EduStudentDO>> studentPage(@Valid EduPageReqVO reqVO) { return success(service.getStudentPage(reqVO)); }
    @DeleteMapping("/student/delete") @PreAuthorize("@ss.hasPermission('edu:base:student-profile:delete')")
    public CommonResult<Boolean> deleteStudent(@RequestParam Long id) { service.deleteStudent(id); return success(true); }
    @GetMapping("/student/export-excel") @PreAuthorize("@ss.hasPermission('edu:base:student-profile:query')")
    @ApiAccessLog(operateType = OperateTypeEnum.EXPORT)
    public void exportStudent(@Validated EduPageReqVO reqVO, HttpServletResponse response) throws IOException {
        reqVO.setPageSize(PageParam.PAGE_SIZE_NONE);
        List<EduStudentExportRespVO> rows = BeanUtils.toBean(service.getStudentList(reqVO), EduStudentExportRespVO.class);
        ExcelUtils.write(response, "学生数据.xls", "学生", EduStudentExportRespVO.class, rows);
    }

    @PostMapping("/guardian/save") @Operation(summary = "保存家长档案")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:base:parent-profile:create' : 'edu:base:parent-profile:update')")
    public CommonResult<Long> saveGuardian(@Valid @RequestBody EduGuardianSaveReqVO reqVO) { return success(service.saveGuardian(reqVO)); }
    @GetMapping("/guardian/get") @PreAuthorize("@ss.hasPermission('edu:base:parent-profile:query')")
    public CommonResult<EduGuardianDO> getGuardian(@RequestParam Long id) { return success(service.getGuardian(id)); }
    @GetMapping("/guardian/page") @PreAuthorize("@ss.hasPermission('edu:base:parent-profile:query')")
    public CommonResult<PageResult<EduGuardianDO>> guardianPage(@Valid EduPageReqVO reqVO) { return success(service.getGuardianPage(reqVO)); }
    @DeleteMapping("/guardian/delete") @PreAuthorize("@ss.hasPermission('edu:base:parent-profile:delete')")
    public CommonResult<Boolean> deleteGuardian(@RequestParam Long id) { service.deleteGuardian(id); return success(true); }

    @PostMapping("/student-guardian/bind") @PreAuthorize("@ss.hasPermission('edu:base:guardian:update')")
    public CommonResult<Long> bindStudentGuardian(@Valid @RequestBody EduStudentGuardianSaveReqVO reqVO) { return success(service.bindStudentGuardian(reqVO)); }
    @GetMapping("/student-guardian/list") @PreAuthorize("@ss.hasPermission('edu:base:guardian:query')")
    public CommonResult<List<EduStudentGuardianDO>> studentGuardianList(@RequestParam Long studentId) { return success(service.getStudentGuardians(studentId)); }
    @DeleteMapping("/student-guardian/unbind") @PreAuthorize("@ss.hasPermission('edu:base:guardian:update')")
    public CommonResult<Boolean> unbindStudentGuardian(@RequestParam Long id) { service.unbindStudentGuardian(id); return success(true); }
}
