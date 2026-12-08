package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentIdentityService;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionViewPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionViewRespVO;
import cn.iocoder.yudao.module.education.service.EduWrongQuestionViewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.beans.BeanUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

import static cn.iocoder.yudao.framework.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST;
import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception0;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/** V2-only staff adapter. The original portal tool and its audience remain unchanged. */
@Tag(name = "管理后台 - 智慧教育 Agent V2 教师错题只读工具")
@RestController
@RequestMapping("/ai/education-agent-v2/read-tool")
@PreAuthorize("@ss.hasPermission('edu:agent:use') and @ss.hasPermission('edu:analysis:wrong-question:query')")
public class EducationAgentV2WrongQuestionController {
    private static final Set<String> PARAMETERS = Set.of("pageNo", "pageSize", "studentId", "subjectId",
            "gradeId", "classId", "semesterId", "examId");

    @Resource private EduWrongQuestionViewService wrongQuestionViewService;
    @Resource private EducationAgentIdentityService identityService;
    @Resource private SecurityFrameworkService securityFrameworkService;

    @GetMapping("/staff-wrong-questions")
    @Operation(summary = "查询教师授权考试失分记录或全校管理累计",
            description = "只读；服务端决定统计口径，分页结果不能冒充全量历史或掌握情况")
    public CommonResult<EducationAgentV2WrongQuestionPageRespVO> getPage(
            @Valid EduWrongQuestionViewPageReqVO request,
            @RequestParam MultiValueMap<String, String> parameters) {
        // Also checked inside the method so direct adapter invocation cannot omit Agent use permission.
        if (!securityFrameworkService.hasPermission("edu:agent:use")
                || !securityFrameworkService.hasPermission("edu:analysis:wrong-question:query")) {
            throw new AccessDeniedException("无权使用教师错题查询工具");
        }
        var identity = identityService.resolveCurrent();
        if (identity == null || identity.audience() != EducationAgentIdentityService.Audience.STAFF) {
            throw new AccessDeniedException("该工具仅供已授权教职工使用");
        }
        if (request == null || request.getMasterStatus() != null || parameters == null
                || parameters.entrySet().stream().anyMatch(entry -> !PARAMETERS.contains(entry.getKey())
                || entry.getValue() == null || entry.getValue().size() != 1
                || entry.getValue().getFirst() == null || entry.getValue().getFirst().isBlank())) {
            // No echoed input values: tool error text is later visible to the model and audit layer.
            throw exception0(BAD_REQUEST.getCode(), "错题查询含未支持、重复或空参数，请使用声明的分页与范围条件");
        }
        // This service revalidates real teacher/portal bindings, tenant/school identity,
        // menu permission and precise exam scope on every call; there is no ignore scope here.
        var result = wrongQuestionViewService.getPage(request);
        var list = result.list().stream().map(row -> {
            var copy = new EduWrongQuestionViewRespVO();
            BeanUtils.copyProperties(row, copy);
            // PC capabilities do not grant write tools to the model; do not mutate the domain result.
            return copy.setCanEditReview(false).setCanRecordAttempt(false);
        }).toList();
        return success(new EducationAgentV2WrongQuestionPageRespVO(list, result.total(),
                request.getPageNo(), request.getPageSize(), list.size(),
                (long) request.getPageNo() * request.getPageSize() < result.total(),
                result.dataScope(), result.counterBasis(), result.scopeNote()
                + " 本工具只读；本页条数不等于全部记录，不能据此计算全量学生掌握率。", false, false));
    }
}
