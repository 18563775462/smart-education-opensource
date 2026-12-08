package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScalePageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScaleRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScaleSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentSubmitReqVO;
import cn.iocoder.yudao.module.education.service.EduPsychAssessmentService;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychWarningHandleReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychWarningPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychWarningRespVO;
import cn.iocoder.yudao.module.education.service.EduPsychWarningService;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTreeholeCommentCreateReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTreeholeCommentPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTreeholeCommentRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTreeholeCreateReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTreeholePageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTreeholeRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTreeholeUploadRespVO;
import cn.iocoder.yudao.module.education.service.EduTreeholeService;
import cn.iocoder.yudao.module.education.service.EduPsychologyService;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychGuidanceAuditReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychGuidancePageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychGuidanceRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychGuidanceSaveReqVO;
import cn.iocoder.yudao.module.education.service.EduPsychGuidanceService;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationCompleteReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationCreateReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationRespVO;
import cn.iocoder.yudao.module.education.service.EduPsychConsultationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 心理服务")
@RestController
@RequestMapping("/education/psychology")
@Validated
public class EduPsychologyController {

    @Resource private EduPsychologyService service;
    @Resource private EduPsychAssessmentService assessmentService;
    @Resource private EduPsychWarningService warningService;
    @Resource private EduTreeholeService treeholeService;
    @Resource private EduPsychGuidanceService guidanceService;
    @Resource private EduPsychConsultationService consultationService;

    @GetMapping("/scale/page")
    @Operation(summary = "获得当前学校的心理量表分页")
    @PreAuthorize("@ss.hasPermission('edu:psych:scale:query')")
    public CommonResult<PageResult<EduPsychScaleRespVO>> getScalePage(@Valid EduPsychScalePageReqVO reqVO) {
        return success(service.getScalePage(reqVO));
    }

    @GetMapping("/scale/get")
    @Operation(summary = "获得心理量表及题目、选项和结果规则")
    @PreAuthorize("@ss.hasPermission('edu:psych:scale:query')")
    public CommonResult<EduPsychScaleRespVO> getScale(@RequestParam Long id) {
        return success(service.getScale(id));
    }

    @GetMapping("/scale/options")
    @Operation(summary = "获得当前学校已启用的心理量表选项")
    @PreAuthorize("@ss.hasPermission('edu:psych:assessment:query') or @ss.hasPermission('edu:psych:scale:query')")
    public CommonResult<List<EduPsychScaleRespVO>> getScaleOptions() {
        return success(service.getEnabledScaleOptions());
    }

    @PostMapping("/scale/save")
    @Operation(summary = "创建或修改心理量表")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:psych:scale:create' : 'edu:psych:scale:update')")
    public CommonResult<Long> saveScale(@Valid @RequestBody EduPsychScaleSaveReqVO reqVO) {
        return success(service.saveScale(reqVO));
    }

    @PutMapping("/scale/status")
    @Operation(summary = "启用或停用心理量表")
    @PreAuthorize("@ss.hasPermission('edu:psych:scale:update')")
    public CommonResult<Boolean> updateScaleStatus(@RequestParam @NotNull Long id,
                                                   @RequestParam @NotNull @Min(0) @Max(1) Integer status) {
        service.updateScaleStatus(id, status);
        return success(true);
    }

    @DeleteMapping("/scale/delete")
    @Operation(summary = "删除未使用的心理量表")
    @PreAuthorize("@ss.hasPermission('edu:psych:scale:delete')")
    public CommonResult<Boolean> deleteScale(@RequestParam Long id) {
        service.deleteScale(id);
        return success(true);
    }

    @GetMapping("/assessment/page")
    @Operation(summary = "获得授权学生范围内的心理测评分页")
    @PreAuthorize("@ss.hasPermission('edu:psych:assessment:query')")
    public CommonResult<PageResult<EduPsychAssessmentRespVO>> getAssessmentPage(
            @Valid EduPsychAssessmentPageReqVO reqVO) {
        return success(assessmentService.getPage(reqVO));
    }

    @GetMapping("/assessment/get")
    @Operation(summary = "获得授权范围内的心理测评详情")
    @PreAuthorize("@ss.hasPermission('edu:psych:assessment:query')")
    public CommonResult<EduPsychAssessmentRespVO> getAssessment(@RequestParam Long id) {
        return success(assessmentService.get(id));
    }

    @PostMapping("/assessment/submit")
    @Operation(summary = "提交心理测评并执行确定性计分、分级和预警")
    @PreAuthorize("@ss.hasPermission('edu:psych:assessment:submit')")
    public CommonResult<Long> submitAssessment(@Valid @RequestBody EduPsychAssessmentSubmitReqVO reqVO) {
        return success(assessmentService.submit(reqVO));
    }

    @GetMapping("/warning/page")
    @Operation(summary = "获得授权学生范围内的心理预警分页")
    @PreAuthorize("@ss.hasPermission('edu:psych:warning:query')")
    public CommonResult<PageResult<EduPsychWarningRespVO>> getWarningPage(@Valid EduPsychWarningPageReqVO reqVO) {
        return success(warningService.getPage(reqVO));
    }

    @GetMapping("/warning/get")
    @Operation(summary = "获得心理预警及处置轨迹")
    @PreAuthorize("@ss.hasPermission('edu:psych:warning:query')")
    public CommonResult<EduPsychWarningRespVO> getWarning(@RequestParam Long id) {
        return success(warningService.get(id));
    }

    @PutMapping("/warning/handle")
    @Operation(summary = "认领、跟进或关闭心理预警")
    @PreAuthorize("@ss.hasPermission('edu:psych:warning:handle')")
    public CommonResult<Boolean> handleWarning(@Valid @RequestBody EduPsychWarningHandleReqVO reqVO) {
        warningService.handle(reqVO);
        return success(true);
    }

    @GetMapping("/treehole/page")
    @Operation(summary = "学生匿名树洞广场或我的发布", description = "仅已绑定学生账号可用，响应永不包含真实身份")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<PageResult<EduTreeholeRespVO>> getTreeholePage(@Valid EduTreeholePageReqVO reqVO) {
        return success(treeholeService.getPage(reqVO));
    }

    @GetMapping("/treehole/get")
    @Operation(summary = "学生查看匿名树洞详情")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<EduTreeholeRespVO> getTreehole(@RequestParam Long id) {
        return success(treeholeService.get(id));
    }

    @PostMapping("/treehole/create")
    @Operation(summary = "当前学生发布加密匿名树洞内容")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<Long> createTreehole(@Valid @RequestBody EduTreeholeCreateReqVO reqVO) {
        return success(treeholeService.create(reqVO));
    }

    @DeleteMapping("/treehole/delete")
    @Operation(summary = "当前学生删除自己的树洞")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<Boolean> deleteTreehole(@RequestParam Long id) {
        treeholeService.delete(id);
        return success(true);
    }

    @GetMapping("/treehole/comment/page")
    @Operation(summary = "学生查看树洞匿名评论")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<PageResult<EduTreeholeCommentRespVO>> getTreeholeCommentPage(
            @Valid EduTreeholeCommentPageReqVO reqVO) {
        return success(treeholeService.getCommentPage(reqVO));
    }

    @PostMapping("/treehole/comment/create")
    @Operation(summary = "当前学生匿名评论树洞")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<Long> createTreeholeComment(@Valid @RequestBody EduTreeholeCommentCreateReqVO reqVO) {
        return success(treeholeService.createComment(reqVO));
    }

    @DeleteMapping("/treehole/comment/delete")
    @Operation(summary = "当前学生删除自己的树洞评论")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<Boolean> deleteTreeholeComment(@RequestParam Long id) {
        treeholeService.deleteComment(id);
        return success(true);
    }

    @PostMapping("/treehole/media/upload")
    @Operation(summary = "学生上传树洞图片或视频", description = "图片最大10MB、视频最大100MB")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<EduTreeholeUploadRespVO> uploadTreeholeMedia(@RequestPart("file") MultipartFile file)
            throws Exception {
        return success(treeholeService.uploadMedia(file));
    }

    @GetMapping("/treehole/media/content")
    @Operation(summary = "学生鉴权读取树洞图片或视频")
    @PreAuthorize("isAuthenticated()")
    public void getTreeholeMedia(@RequestParam Long id, HttpServletRequest request,
                                 HttpServletResponse response) throws Exception {
        EduTreeholeService.MediaContent media = treeholeService.getMediaContent(id);
        writePrivateMedia(request, response, media);
    }

    private void writePrivateMedia(HttpServletRequest request, HttpServletResponse response,
                                   EduTreeholeService.MediaContent media) throws Exception {
        byte[] content = media.content();
        response.setContentType(media.mimeType());
        response.setHeader("Cache-Control", "private, max-age=300");
        response.setHeader("Content-Disposition", "inline");
        response.setHeader("Accept-Ranges", "bytes");
        String range = request.getHeader("Range");
        if (range == null || !range.startsWith("bytes=") || range.contains(",")) {
            response.setContentLengthLong(content.length);
            response.getOutputStream().write(content);
            return;
        }
        String[] bounds = range.substring(6).split("-", 2);
        long start;
        long end;
        try {
            start = bounds[0].isBlank() ? 0 : Long.parseLong(bounds[0]);
            end = bounds.length < 2 || bounds[1].isBlank() ? content.length - 1
                    : Math.min(Long.parseLong(bounds[1]), content.length - 1);
        } catch (NumberFormatException ignored) {
            response.setStatus(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
            response.setHeader("Content-Range", "bytes */" + content.length);
            return;
        }
        if (start < 0 || start > end || start >= content.length) {
            response.setStatus(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
            response.setHeader("Content-Range", "bytes */" + content.length);
            return;
        }
        int length = Math.toIntExact(end - start + 1);
        response.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
        response.setHeader("Content-Range", "bytes " + start + "-" + end + "/" + content.length);
        response.setContentLength(length);
        response.getOutputStream().write(content, Math.toIntExact(start), length);
    }

    @GetMapping("/guidance/page")
    @Operation(summary = "获得心理指导内容分页")
    @PreAuthorize("@ss.hasPermission('edu:psych:guidance-content:query')")
    public CommonResult<PageResult<EduPsychGuidanceRespVO>> getGuidancePage(
            @Valid EduPsychGuidancePageReqVO reqVO) {
        return success(guidanceService.getPage(reqVO));
    }

    @GetMapping("/guidance/get")
    @Operation(summary = "获得心理指导内容及审核轨迹")
    @PreAuthorize("@ss.hasPermission('edu:psych:guidance-content:query')")
    public CommonResult<EduPsychGuidanceRespVO> getGuidance(@RequestParam Long id) {
        return success(guidanceService.get(id));
    }

    @GetMapping("/guidance/published")
    @Operation(summary = "获得可供 Agent V2 RAG 检索的已审核发布内容")
    @PreAuthorize("@ss.hasPermission('edu:psych:guidance-content:query')")
    public CommonResult<List<EduPsychGuidanceRespVO>> getPublishedGuidance(
            @RequestParam(required = false) Integer targetStage,
            @RequestParam(required = false) String topicCategory,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false, defaultValue = "20") @Min(1) @Max(100) Integer limit) {
        return success(guidanceService.getPublished(targetStage, topicCategory, keyword, limit));
    }

    @PostMapping("/guidance/save")
    @Operation(summary = "创建或修改心理指导内容草稿")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:psych:guidance-content:create' : 'edu:psych:guidance-content:update')")
    public CommonResult<Long> saveGuidance(@Valid @RequestBody EduPsychGuidanceSaveReqVO reqVO) {
        return success(guidanceService.save(reqVO));
    }

    @PutMapping("/guidance/submit-audit")
    @Operation(summary = "提交心理指导内容审核")
    @PreAuthorize("@ss.hasPermission('edu:psych:guidance-content:update')")
    public CommonResult<Boolean> submitGuidanceAudit(@RequestParam Long id) {
        guidanceService.submitAudit(id);
        return success(true);
    }

    @PutMapping("/guidance/audit")
    @Operation(summary = "审核心理指导内容")
    @PreAuthorize("@ss.hasPermission('edu:psych:guidance-content:audit')")
    public CommonResult<Boolean> auditGuidance(@Valid @RequestBody EduPsychGuidanceAuditReqVO reqVO) {
        guidanceService.audit(reqVO);
        return success(true);
    }

    @PutMapping("/guidance/publish")
    @Operation(summary = "发布内容并标记等待 Agent V2 RAG 同步")
    @PreAuthorize("@ss.hasPermission('edu:psych:guidance-content:publish')")
    public CommonResult<Boolean> publishGuidance(@RequestParam Long id) {
        guidanceService.publish(id);
        return success(true);
    }

    @PutMapping("/guidance/offline")
    @Operation(summary = "下线内容并标记等待从 Agent V2 RAG 移除")
    @PreAuthorize("@ss.hasPermission('edu:psych:guidance-content:publish')")
    public CommonResult<Boolean> offlineGuidance(@RequestParam Long id) {
        guidanceService.offline(id);
        return success(true);
    }

    @DeleteMapping("/guidance/delete")
    @Operation(summary = "删除未发布且不在审核中的心理指导内容")
    @PreAuthorize("@ss.hasPermission('edu:psych:guidance-content:delete')")
    public CommonResult<Boolean> deleteGuidance(@RequestParam Long id) {
        guidanceService.delete(id);
        return success(true);
    }

    @GetMapping("/consultation/page")
    @Operation(summary = "获得隐私隔离后的心理咨询个案分页")
    @PreAuthorize("@ss.hasPermission('edu:psych:ai-consultation:query')")
    public CommonResult<PageResult<EduPsychConsultationRespVO>> getConsultationPage(
            @Valid EduPsychConsultationPageReqVO reqVO) {
        return success(consultationService.getPage(reqVO));
    }

    @GetMapping("/consultation/get")
    @Operation(summary = "获得心理咨询个案详情；学生端自动隐藏咨询师私密记录")
    @PreAuthorize("@ss.hasPermission('edu:psych:ai-consultation:query')")
    public CommonResult<EduPsychConsultationRespVO> getConsultation(@RequestParam Long id) {
        return success(consultationService.get(id));
    }

    @PostMapping("/consultation/create")
    @Operation(summary = "学生发起或心理老师建立咨询请求")
    @PreAuthorize("@ss.hasPermission('edu:psych:ai-consultation:create')")
    public CommonResult<Long> createConsultation(@Valid @RequestBody EduPsychConsultationCreateReqVO reqVO) {
        return success(consultationService.create(reqVO));
    }

    @PutMapping("/consultation/assign")
    @Operation(summary = "学校心理管理员分派咨询师")
    @PreAuthorize("@ss.hasPermission('edu:psych:ai-consultation:update')")
    public CommonResult<Boolean> assignConsultation(@RequestParam Long id, @RequestParam Long counselorUserId,
                                                     @RequestParam(required = false) String remark) {
        consultationService.assign(id, counselorUserId, remark);
        return success(true);
    }

    @PutMapping("/consultation/start")
    @Operation(summary = "开始人工心理咨询")
    @PreAuthorize("@ss.hasPermission('edu:psych:ai-consultation:update')")
    public CommonResult<Boolean> startConsultation(@RequestParam Long id) {
        consultationService.start(id);
        return success(true);
    }

    @PutMapping("/consultation/complete")
    @Operation(summary = "完成人工咨询并提交确定性风险等级，进入 Agent V2 待分析")
    @PreAuthorize("@ss.hasPermission('edu:psych:ai-consultation:update')")
    public CommonResult<Boolean> completeConsultation(
            @Valid @RequestBody EduPsychConsultationCompleteReqVO reqVO) {
        consultationService.complete(reqVO);
        return success(true);
    }

    @PutMapping("/consultation/archive")
    @Operation(summary = "归档已完成的心理咨询个案")
    @PreAuthorize("@ss.hasPermission('edu:psych:ai-consultation:archive')")
    public CommonResult<Boolean> archiveConsultation(@RequestParam Long id,
                                                      @RequestParam(required = false) String summary) {
        consultationService.archive(id, summary);
        return success(true);
    }

    @PutMapping("/consultation/cancel")
    @Operation(summary = "取消尚未开始的心理咨询请求")
    @PreAuthorize("@ss.hasPermission('edu:psych:ai-consultation:update')")
    public CommonResult<Boolean> cancelConsultation(@RequestParam Long id,
                                                     @RequestParam(required = false) String remark) {
        consultationService.cancel(id, remark);
        return success(true);
    }
}
