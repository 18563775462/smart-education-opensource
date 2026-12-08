package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisRespVO;
import cn.iocoder.yudao.module.education.service.EduLearningAnalysisService;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 学情分析")
@RestController
@RequestMapping("/education/learning-analysis")
@Validated
public class EduLearningAnalysisController {

    @Resource private EduLearningAnalysisService service;
    @Resource private EduDataScopeService dataScopeService;

    public record ScopeAccess(boolean allSchool, List<Long> campusIds, List<Long> gradeIds, List<Long> classIds,
                              List<Long> studentIds) {}

    @GetMapping("/scope")
    @Operation(summary = "取得当前账号可用的学情分析范围")
    @PreAuthorize("@ss.hasPermission('edu:analysis:performance:query')")
    public CommonResult<ScopeAccess> scope() {
        var scope = dataScopeService.resolveCurrent();
        return success(new ScopeAccess(scope.isAllSchool(), List.copyOf(scope.getCampusIds()), List.copyOf(scope.getGradeIds()),
                List.copyOf(scope.getClassIds()), List.copyOf(scope.getStudentIds())));
    }

    @GetMapping("/performance")
    @Operation(summary = "按个人、班级、年级或学校聚合各科成绩")
    @PreAuthorize("@ss.hasPermission('edu:analysis:performance:query')")
    public CommonResult<EduLearningAnalysisRespVO> performance(@Valid EduLearningAnalysisReqVO reqVO) {
        return success(service.analyze(reqVO));
    }
}
