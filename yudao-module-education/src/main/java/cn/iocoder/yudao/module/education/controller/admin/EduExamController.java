package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamTeachingScopeRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.service.EduManagementService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import jakarta.validation.Valid;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 考试管理")
@RestController
@RequestMapping("/education/exam")
@Validated
public class EduExamController {
    @Resource private EduManagementService service;

    @PostMapping("/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:exam:exam:create' : 'edu:exam:exam:update')")
    public CommonResult<Long> save(@Valid @RequestBody EduExamSaveReqVO reqVO) { return success(service.saveExam(reqVO)); }

    @GetMapping("/get")
    @PreAuthorize("@ss.hasPermission('edu:exam:exam:query')")
    public CommonResult<EduExamDO> get(@RequestParam Long id) { return success(service.getExam(id)); }

    @GetMapping("/page")
    @PreAuthorize("@ss.hasPermission('edu:exam:exam:query')")
    public CommonResult<PageResult<EduExamDO>> page(@Valid EduPageReqVO reqVO) { return success(service.getExamPage(reqVO)); }

    @GetMapping("/teaching-scope")
    @PreAuthorize("@ss.hasPermission('edu:exam:exam:query')")
    public CommonResult<EduExamTeachingScopeRespVO> teachingScope() {
        return success(service.getExamTeachingScope());
    }

    @DeleteMapping("/delete")
    @PreAuthorize("@ss.hasPermission('edu:exam:exam:delete')")
    public CommonResult<Boolean> delete(@RequestParam Long id) { service.deleteExam(id); return success(true); }
}
