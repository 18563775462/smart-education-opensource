package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardSessionDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardInteractionDO;
import cn.iocoder.yudao.module.education.service.EduWhiteboardService;
import cn.iocoder.yudao.module.education.service.EduWhiteboardSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 教学白板")
@RestController
@RequestMapping("/education/whiteboard")
@Validated
public class EduWhiteboardController {

    @Resource private EduWhiteboardService service;
    @Resource private EduWhiteboardSessionService sessionService;
    @Resource private cn.iocoder.yudao.module.education.service.EduWhiteboardAssetService assetService;
    @Resource private cn.iocoder.yudao.module.education.service.EduWhiteboardIntelligenceService intelligenceService;
    @Resource private cn.iocoder.yudao.module.education.service.EduWhiteboardQuestionService questionService;
    @Resource private cn.iocoder.yudao.module.education.service.EduWhiteboardChatService chatService;

    @GetMapping("/page")
    @Operation(summary = "获得授权范围内的教学白板分页")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:query')")
    public CommonResult<PageResult<EduWhiteboardDO>> page(@Valid EduWhiteboardPageReqVO reqVO) {
        return success(service.getPage(reqVO));
    }

    @GetMapping("/get")
    @Operation(summary = "获得白板及全部页面")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:query')")
    public CommonResult<EduWhiteboardDetailRespVO> get(@RequestParam Long id) {
        return success(service.getDetail(id));
    }

    @PostMapping("/save")
    @Operation(summary = "创建或修改白板元数据")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:whiteboard:create' : 'edu:whiteboard:update')")
    public CommonResult<Long> save(@Valid @RequestBody EduWhiteboardSaveReqVO reqVO) {
        return success(service.save(reqVO));
    }

    @PutMapping("/content")
    @Operation(summary = "保存多页白板内容")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:update')")
    public CommonResult<Boolean> saveContent(@Valid @RequestBody EduWhiteboardContentSaveReqVO reqVO) {
        service.saveContent(reqVO);
        return success(true);
    }

    @PostMapping("/intelligence/execute")
    @Operation(summary = "执行白板确定性知识工具")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:update')")
    public CommonResult<EduWhiteboardIntelligenceRespVO> executeIntelligence(
            @Valid @RequestBody EduWhiteboardIntelligenceReqVO reqVO) {
        return success(intelligenceService.execute(reqVO));
    }

    @PostMapping("/intelligence/prepare")
    @Operation(summary = "为 Agent V2 准备经重新鉴权的白板选区上下文")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:update') and @ss.hasPermission('edu:agent:use')")
    public CommonResult<EduWhiteboardIntelligenceRespVO> prepareIntelligence(
            @Valid @RequestBody EduWhiteboardIntelligenceReqVO reqVO) {
        return success(intelligenceService.prepare(reqVO));
    }

    @PostMapping("/intelligence/complete")
    @Operation(summary = "记录 Agent V2 白板知识联动结果")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:update') and @ss.hasPermission('edu:agent:use')")
    public CommonResult<EduWhiteboardIntelligenceRespVO> completeIntelligence(
            @Valid @RequestBody EduWhiteboardIntelligenceCompleteReqVO reqVO) {
        return success(intelligenceService.complete(reqVO));
    }

    @PostMapping("/questions/prepare")
    @Operation(summary = "为白板出题重新鉴权选区并读取授权题库")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:update') and @ss.hasPermission('edu:agent:use')")
    public CommonResult<EduWhiteboardQuestionRespVO> prepareQuestions(
            @Valid @RequestBody EduWhiteboardQuestionReqVO reqVO) {
        return success(questionService.prepare(reqVO));
    }

    @PostMapping("/questions/save")
    @Operation(summary = "把 Agent 生成的题目自动加入白板系统题库")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:update') and @ss.hasPermission('edu:agent:use')")
    public CommonResult<List<Long>> saveQuestions(
            @Valid @RequestBody EduWhiteboardQuestionSaveReqVO reqVO) {
        return success(questionService.save(reqVO));
    }

    @GetMapping("/version-list")
    @Operation(summary = "获得白板最近版本")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:query')")
    public CommonResult<List<EduWhiteboardVersionRespVO>> versionList(@RequestParam Long whiteboardId) {
        return success(service.getVersionList(whiteboardId));
    }

    @PutMapping("/version-restore")
    @Operation(summary = "恢复白板历史版本")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:update')")
    public CommonResult<Boolean> restoreVersion(@RequestParam Long whiteboardId,
                                                @RequestParam Long versionId) {
        service.restoreVersion(whiteboardId, versionId);
        return success(true);
    }

    @PostMapping("/session/start")
    @Operation(summary = "开始课堂白板会话")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:present')")
    public CommonResult<EduWhiteboardSessionDO> startSession(
            @Valid @RequestBody EduWhiteboardSessionStartReqVO reqVO) {
        return success(sessionService.start(reqVO));
    }

    @GetMapping("/session/live")
    @Operation(summary = "获得当前学生所在班级的实时课堂白板")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<EduWhiteboardLiveRespVO> getCurrentStudentLive() {
        return success(sessionService.getCurrentStudentLive());
    }

    @GetMapping("/session/page")
    @Operation(summary = "获得数据范围内的课堂白板会话分页")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:query')")
    public CommonResult<PageResult<EduWhiteboardSessionDO>> sessionPage(
            @Valid EduWhiteboardSessionPageReqVO reqVO) {
        return success(sessionService.getPage(reqVO));
    }

    @PostMapping("/session/event")
    @Operation(summary = "教师发布课堂同步事件")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:present')")
    public CommonResult<Boolean> publishSessionEvent(
            @Valid @RequestBody EduWhiteboardSessionEventReqVO reqVO) {
        sessionService.publish(reqVO);
        return success(true);
    }

    @PostMapping("/session/student-event")
    @Operation(summary = "当前学生提交课堂书写、举手或答题")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<EduWhiteboardInteractionDO> submitStudentEvent(
            @Valid @RequestBody EduWhiteboardStudentEventReqVO reqVO) {
        return success(sessionService.submitStudentEvent(reqVO));
    }

    // ==================== 课堂聊天（IM） ====================

    @PostMapping("/session/chat/send")
    @Operation(summary = "课堂聊天发送消息（师生通用）")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<EduWhiteboardChatRespVO> sendChatMessage(
            @Valid @RequestBody EduWhiteboardChatSendReqVO reqVO) {
        return success(chatService.send(reqVO));
    }

    @GetMapping("/session/chat/list")
    @Operation(summary = "拉取课堂聊天记录（按游标向前翻页）")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<List<EduWhiteboardChatRespVO>> listChatMessages(
            @RequestParam Long sessionId,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(required = false) Integer pageSize) {
        return success(chatService.list(sessionId, beforeId, pageSize));
    }

    @PostMapping("/session/chat/recall")
    @Operation(summary = "撤回课堂聊天消息")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<Boolean> recallChatMessage(@RequestParam Long messageId) {
        chatService.recall(messageId);
        return success(true);
    }

    @GetMapping("/session/chat/setting")
    @Operation(summary = "获得课堂聊天设置与当前用户发言权限")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<EduWhiteboardChatSettingRespVO> getChatSetting(@RequestParam Long sessionId) {
        return success(chatService.getSetting(sessionId));
    }

    @PostMapping("/session/chat/setting")
    @Operation(summary = "教师更新课堂聊天设置（关闭学生发言、禁言指定学生）")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:present')")
    public CommonResult<EduWhiteboardChatSettingRespVO> updateChatSetting(
            @Valid @RequestBody EduWhiteboardChatSettingUpdateReqVO reqVO) {
        return success(chatService.updateSetting(reqVO));
    }

    @GetMapping("/session/interaction-list")
    @Operation(summary = "获得当前授课课堂的学生互动明细")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:present')")
    public CommonResult<List<EduWhiteboardInteractionDO>> getSessionInteractions(@RequestParam Long sessionId) {
        return success(sessionService.getInteractions(sessionId));
    }

    @GetMapping("/session/interaction-stats")
    @Operation(summary = "获得授权范围内的课堂互动统计")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:present')")
    public CommonResult<EduWhiteboardInteractionStatsRespVO> getSessionInteractionStats(
            @RequestParam Long sessionId) {
        return success(sessionService.getInteractionStats(sessionId));
    }

    @GetMapping("/session/review")
    @Operation(summary = "获得授权范围内的课堂 Agent V2 复盘")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:present')")
    public CommonResult<EduWhiteboardSessionReviewRespVO> getSessionReview(@RequestParam Long sessionId) {
        return success(sessionService.getReview(sessionId));
    }

    @PostMapping("/session/review")
    @Operation(summary = "保存 Agent V2 课堂复盘并由服务端重新生成统计快照")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:present') and @ss.hasPermission('edu:agent:use')")
    public CommonResult<EduWhiteboardSessionReviewRespVO> saveSessionReview(
            @Valid @RequestBody EduWhiteboardSessionReviewSaveReqVO reqVO) {
        return success(sessionService.saveReview(reqVO));
    }

    @GetMapping("/session/replay")
    @Operation(summary = "获得授权范围内的课堂白板快照与师生回放时间线")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:present')")
    public CommonResult<EduWhiteboardReplayRespVO> getSessionReplay(@RequestParam Long sessionId) {
        return success(sessionService.getReplay(sessionId));
    }

    @PutMapping("/session/end")
    @Operation(summary = "结束课堂白板会话")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:present')")
    public CommonResult<Boolean> endSession(@RequestParam Long sessionId) {
        sessionService.end(sessionId);
        return success(true);
    }

    @PutMapping("/status")
    @Operation(summary = "发布或归档白板")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:publish')")
    public CommonResult<Boolean> updateStatus(@Valid @RequestBody EduWhiteboardStatusReqVO reqVO) {
        service.updateStatus(reqVO);
        return success(true);
    }

    @PutMapping("/type")
    @Operation(summary = "共享到公共模板库或取消共享")
    @PreAuthorize("@ss.hasAnyPermissions('edu:whiteboard:update', 'edu:whiteboard:template-manage')")
    public CommonResult<Boolean> updateType(@Valid @RequestBody EduWhiteboardTypeReqVO reqVO) {
        service.updateType(reqVO);
        return success(true);
    }

    @PostMapping("/copy")
    @Operation(summary = "复制授权范围内的白板为个人草稿")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:copy')")
    public CommonResult<Long> copy(@RequestParam Long id) {
        return success(service.copy(id));
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除白板")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:delete')")
    public CommonResult<Boolean> delete(@RequestParam Long id) {
        service.delete(id);
        return success(true);
    }

    @GetMapping("/asset/page")
    @Operation(summary = "获得授权范围内的白板组件素材")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:query')")
    public CommonResult<PageResult<cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardAssetDO>> assetPage(
            @Valid EduWhiteboardAssetPageReqVO reqVO) {
        return success(assetService.getPage(reqVO));
    }

    @GetMapping("/asset/get")
    @Operation(summary = "获得白板组件素材")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:query')")
    public CommonResult<cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardAssetDO> assetGet(
            @RequestParam Long id) {
        return success(assetService.get(id));
    }

    @PostMapping("/asset/save")
    @Operation(summary = "保存个人或学校公共白板组件素材")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:update')")
    public CommonResult<Long> assetSave(@Valid @RequestBody EduWhiteboardAssetSaveReqVO reqVO) {
        return success(assetService.save(reqVO));
    }

    @PostMapping("/asset/use")
    @Operation(summary = "读取素材并记录使用次数")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:update')")
    public CommonResult<cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardAssetDO> assetUse(
            @RequestParam Long id) {
        return success(assetService.use(id));
    }

    @DeleteMapping("/asset/delete")
    @Operation(summary = "删除白板组件素材")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:update')")
    public CommonResult<Boolean> assetDelete(@RequestParam Long id) {
        assetService.delete(id);
        return success(true);
    }
}
