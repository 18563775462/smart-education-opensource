package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTeachingWorkbenchContextRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTeachingWorkbenchExamRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.service.EduTeachingWorkbenchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 教师考试复核工作台")
@RestController
@RequestMapping("/education/teaching-workbench")
@PreAuthorize("@ss.hasPermission('edu:exam:exam:query') && @ss.hasPermission('edu:exam:score:query')")
@Validated
public class EduTeachingWorkbenchController {

    @Resource private EduTeachingWorkbenchService service;

    @GetMapping("/context")
    @Operation(summary = "读取工作台身份与当前授权范围，不授予额外权限")
    public CommonResult<EduTeachingWorkbenchContextRespVO> context() {
        return success(service.getContext());
    }

    @GetMapping("/exams")
    @Operation(summary = "分页读取当前授权考试")
    public CommonResult<PageResult<EduExamDO>> exams(@Valid EduPageReqVO request) {
        return success(service.getExams(request));
    }

    @GetMapping("/exam")
    @Operation(summary = "在同一只读快照内读取考试与授权学生复核依据")
    public CommonResult<EduTeachingWorkbenchExamRespVO> exam(@RequestParam Long examId) {
        return success(service.getExam(examId));
    }
}
