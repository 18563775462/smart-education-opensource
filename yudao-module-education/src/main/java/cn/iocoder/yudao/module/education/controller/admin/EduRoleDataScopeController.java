package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduRoleDataScopeSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduRoleDataScopeDO;
import cn.iocoder.yudao.module.education.service.EduManagementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 角色教育数据范围")
@RestController
@RequestMapping("/education/role-data-scope")
@Validated
public class EduRoleDataScopeController {
    @Resource private EduManagementService service;

    @PutMapping("/save") @Operation(summary = "配置角色的校区/年级/班级数据范围")
    @PreAuthorize("@ss.hasPermission('system:role:update')")
    public CommonResult<Boolean> save(@Valid @RequestBody EduRoleDataScopeSaveReqVO reqVO) {
        service.saveRoleDataScope(reqVO);
        return success(true);
    }

    @GetMapping("/get") @PreAuthorize("@ss.hasPermission('system:role:query')")
    public CommonResult<List<EduRoleDataScopeDO>> get(@RequestParam Long roleId) {
        return success(service.getRoleDataScope(roleId));
    }
}
