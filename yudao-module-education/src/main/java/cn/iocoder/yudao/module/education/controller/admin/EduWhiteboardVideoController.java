package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.apilog.core.annotation.ApiAccessLog;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.tenant.core.aop.TenantIgnore;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardVideoVO.*;
import cn.iocoder.yudao.module.education.service.EduWhiteboardVideoService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.core.io.FileSystemResource;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 教学白板视频")
@RestController
@RequestMapping("/education/whiteboard-video")
@Validated
public class EduWhiteboardVideoController {

    private static final MediaType WEBM = MediaType.parseMediaType("video/webm");
    private static final MediaType MP4 = MediaType.parseMediaType("video/mp4");

    @Resource private EduWhiteboardVideoService service;

    @GetMapping("/desktop-challenge")
    @PreAuthorize("(#purpose == 'start' and @ss.hasPermission('edu:whiteboard:present'))"
            + " or (#purpose == 'playback' and isAuthenticated())")
    @ApiAccessLog(enable = false)
    public CommonResult<DesktopChallenge> desktopChallenge(@RequestParam String purpose,
                                                            @RequestParam @Positive long resourceId) {
        return success(service.desktopChallenge(purpose, resourceId));
    }

    @PostMapping("/start")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:present')")
    @ApiAccessLog(sanitizeKeys = {"nonce", "signature"})
    public CommonResult<Summary> start(@Valid @RequestBody Start request) {
        return success(service.start(request));
    }

    @PostMapping(value = "/chunk", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:present')")
    @ApiAccessLog(enable = false)
    public CommonResult<Boolean> upload(@RequestParam @Positive long recordingId,
                                         @RequestParam @PositiveOrZero int index,
                                         @RequestParam MultipartFile file) throws IOException {
        service.upload(recordingId, index, file);
        return success(true);
    }

    @PostMapping("/finish")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:present')")
    public CommonResult<Summary> finish(@Valid @RequestBody Finish request) {
        return success(service.finish(request));
    }

    @GetMapping("/status")
    @PreAuthorize("isAuthenticated()")
    @ApiAccessLog(enable = false)
    public CommonResult<Summary> status(@RequestParam @Positive long sessionId) {
        return success(service.status(sessionId));
    }

    @GetMapping("/live-init")
    @PreAuthorize("isAuthenticated()")
    @ApiAccessLog(enable = false)
    public ResponseEntity<byte[]> liveInit(@RequestParam @Positive long recordingId) throws IOException {
        try {
            return webm(service.liveInit(recordingId));
        } catch (ServiceException | NoSuchFileException ex) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/chunk")
    @PreAuthorize("isAuthenticated()")
    @ApiAccessLog(enable = false)
    public ResponseEntity<byte[]> liveChunk(@RequestParam @Positive long recordingId,
                                             @RequestParam @PositiveOrZero int index) throws IOException {
        try {
            return webm(service.liveChunk(recordingId, index));
        } catch (ServiceException | NoSuchFileException ex) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/replays")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:query')")
    public CommonResult<List<Summary>> replays(@RequestParam @Positive long whiteboardId) {
        return success(service.replays(whiteboardId));
    }

    @GetMapping("/student-replays")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<List<StudentReplay>> studentReplays() {
        return success(service.studentReplays());
    }

    @PostMapping("/replay-availability")
    @PreAuthorize("@ss.hasPermission('edu:whiteboard:query')")
    @ApiAccessLog(enable = false)
    public CommonResult<Map<Long, Long>> replayAvailability(@Valid @RequestBody ReplayAvailability request) {
        return success(service.replayAvailability(request.whiteboardIds()));
    }

    @PostMapping("/playback-ticket")
    @PreAuthorize("isAuthenticated()")
    @ApiAccessLog(enable = false)
    public CommonResult<PlaybackTicket> playbackTicket(@Valid @RequestBody PlaybackTicketRequest request) {
        return success(service.issuePlaybackTicket(request));
    }

    @RequestMapping(value = "/playback", method = {RequestMethod.GET, RequestMethod.HEAD})
    @PermitAll
    @TenantIgnore
    @ApiAccessLog(enable = false)
    public ResponseEntity<FileSystemResource> playback(@RequestParam @Positive long recordingId,
                                                        @RequestParam @Positive int quality,
                                                        @RequestParam String ticket,
                                                        @RequestHeader(value = "X-Whiteboard-Desktop-Media-Proof",
                                                                required = false) String mediaProof) {
        Path file;
        try {
            file = service.playback(recordingId, quality, ticket, mediaProof);
        } catch (DataAccessException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        if (file == null) {
            return ResponseEntity.notFound().build();
        }
        // MVC streams this Resource and handles standard HTTP byte ranges for media seeking.
        return ResponseEntity.ok().contentType(MP4).cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer").body(new FileSystemResource(file));
    }

    private static ResponseEntity<byte[]> webm(byte[] bytes) {
        return bytes == null ? ResponseEntity.notFound().build()
                : ResponseEntity.ok().contentType(WEBM).cacheControl(CacheControl.noStore()).body(bytes);
    }
}
