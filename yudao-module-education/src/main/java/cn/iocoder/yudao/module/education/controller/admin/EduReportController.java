package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.service.EduReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 教育报表")
@RestController
@RequestMapping("/education/report")
public class EduReportController {
    @Resource private EduReportService reportService;

    @GetMapping("/operation")
    @Operation(summary = "取得学校运行报表")
    @PreAuthorize("@ss.hasPermission('edu:report:operation:query')")
    public CommonResult<EduReportSummaryRespVO> operation(@Valid EduReportQueryReqVO reqVO) {
        return success(reportService.operation(reqVO));
    }

    @GetMapping("/score")
    @Operation(summary = "取得成绩分析报表")
    @PreAuthorize("@ss.hasPermission('edu:report:score:query')")
    public CommonResult<EduLearningAnalysisRespVO> score(@Valid EduLearningAnalysisReqVO reqVO) {
        return success(reportService.score(reqVO));
    }

    @GetMapping("/psychology")
    @Operation(summary = "取得心理风险报表")
    @PreAuthorize("@ss.hasPermission('edu:report:psych-risk:query')")
    public CommonResult<EduReportSummaryRespVO> psychology(@Valid EduReportQueryReqVO reqVO) {
        return success(reportService.psychology(reqVO));
    }
}
