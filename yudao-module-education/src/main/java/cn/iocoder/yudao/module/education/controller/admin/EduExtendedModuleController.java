package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExtendedPageReqVO;
import cn.iocoder.yudao.module.education.service.EduExtendedModuleService;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@RestController
@RequestMapping("/education/extended")
public class EduExtendedModuleController {
    @Resource private EduExtendedModuleService extendedModuleService;

    @GetMapping("/{resource}/page")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<PageResult<Map<String, Object>>> getPage(@PathVariable String resource,
                                                                  @Valid EduExtendedPageReqVO reqVO) {
        return success(extendedModuleService.getPage(resource, reqVO));
    }

    @PostMapping("/{resource}/save")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<Long> save(@PathVariable String resource, @RequestBody Map<String, Object> body) {
        Long id = body.get("id") instanceof Number number ? number.longValue() : null;
        Object rawValues = body.get("values");
        if (!(rawValues instanceof Map<?, ?> rawMap)) throw new IllegalArgumentException("values 不能为空");
        @SuppressWarnings("unchecked") Map<String, Object> values = (Map<String, Object>) rawMap;
        return success(extendedModuleService.save(resource, id, values));
    }

    @DeleteMapping("/{resource}/delete")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<Boolean> delete(@PathVariable String resource, @RequestParam Long id) {
        extendedModuleService.delete(resource, id);
        return success(true);
    }

    @GetMapping("/report/summary")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<Map<String, Object>> getReportSummary() {
        return success(extendedModuleService.getReportSummary());
    }
}
