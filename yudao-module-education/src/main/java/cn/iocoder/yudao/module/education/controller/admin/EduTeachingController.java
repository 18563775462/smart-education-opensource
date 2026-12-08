package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTeachingAssignmentSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTeachingAssignmentDO;
import cn.iocoder.yudao.module.education.service.EduManagementService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import jakarta.validation.Valid;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 教师任课关系")
@RestController
@RequestMapping("/education/teaching-assignment")
@Validated
public class EduTeachingController {
    @Resource private EduManagementService service;

    @PostMapping("/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:base:class-teacher-rel:create' : 'edu:base:class-teacher-rel:update')")
    public CommonResult<Long> save(@Valid @RequestBody EduTeachingAssignmentSaveReqVO reqVO) { return success(service.saveAssignment(reqVO)); }
    @GetMapping("/get") @PreAuthorize("@ss.hasPermission('edu:base:class-teacher-rel:query')")
    public CommonResult<EduTeachingAssignmentDO> get(@RequestParam Long id) { return success(service.getAssignment(id)); }
    @GetMapping("/page") @PreAuthorize("@ss.hasPermission('edu:base:class-teacher-rel:query')")
    public CommonResult<PageResult<EduTeachingAssignmentDO>> page(@Valid EduPageReqVO reqVO) { return success(service.getAssignmentPage(reqVO)); }
    @DeleteMapping("/delete") @PreAuthorize("@ss.hasPermission('edu:base:class-teacher-rel:delete')")
    public CommonResult<Boolean> delete(@RequestParam Long id) { service.deleteAssignment(id); return success(true); }
}
