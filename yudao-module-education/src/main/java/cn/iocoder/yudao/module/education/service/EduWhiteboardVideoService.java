package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardVideoVO.*;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardParticipantDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardSessionDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardVideoChunkDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardVideoDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardVideoDO.Status;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardParticipantMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardSessionMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardVideoChunkMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardVideoMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.service.tenant.TenantService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

@Service
@Slf4j
public class EduWhiteboardVideoService {

    private static final String START = "start";
    private static final String PLAYBACK = "playback";
    private static final int MAX_CHUNK_BYTES = 16 * 1024 * 1024;
    private static final long MAX_RECORDING_BYTES = 8L * 1024 * 1024 * 1024;
    private static final int MAX_CHUNKS = 20_000;
    private static final Set<Integer> QUALITIES = Set.of(360, 720, 1080, 1440, 2160);
    private static final Pattern WEBM_MIME = Pattern.compile("video/webm(?:;codecs=(?:vp8|vp9|av1|av01)(?:,opus)?)?");

    @Resource private EduWhiteboardVideoMapper videoMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduWhiteboardParticipantMapper participantMapper;
    @Resource private EduWhiteboardVideoChunkMapper chunkMapper;
    @Resource private EduWhiteboardSessionMapper sessionMapper;
    @Resource private EduWhiteboardMapper whiteboardMapper;
    @Resource private EduWhiteboardService whiteboardService;
    @Resource private EduWhiteboardSessionService sessionService;
    @Resource private EduManagementService managementService;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private PermissionApi permissionApi;
    @Resource private TenantService tenantService;
    @Resource private EduWhiteboardVideoCredentials credentials;
    @Resource private EduWhiteboardVideoStorage storage;

    public DesktopChallenge desktopChallenge(String purpose, long resourceId) {
        switch (purpose) {
            case START -> {
                requireOwnerSession(sessionMapper.selectById(resourceId), true);
                requireStorage();
            }
            case PLAYBACK -> {
                EduWhiteboardVideoDO recording = requireRecording(resourceId);
                requireReadableSession(recording.getSessionId());
                if (recording.getStatus() != Status.READY || qualities(recording).size() < 2) {
                    throw exception(WHITEBOARD_VIDEO_NOT_FOUND);
                }
            }
            default -> throw exception(WHITEBOARD_VIDEO_INVALID, "不支持的桌面验证用途");
        }
        return credentials.challenge(purpose, resourceId);
    }

    @Transactional(rollbackFor = Exception.class)
    public Summary start(Start request) {
        EduWhiteboardSessionDO session = sessionMapper.selectForUpdate(request.sessionId());
        requireOwnerSession(session, false);
        String mimeType = request.mimeType().toLowerCase(Locale.ROOT).replace(" ", "").replace("\"", "");
        if (!WEBM_MIME.matcher(mimeType).matches()) {
            throw exception(WHITEBOARD_VIDEO_INVALID, "仅支持 WebM 视频");
        }
        credentials.validateSignature(request.nonce(), request.signature(), START, request.sessionId());
        EduWhiteboardVideoDO previous = videoMapper.selectByStartNonce(session.getId(), request.nonce());
        if (previous != null) {
            if (!previous.getMimeType().equals(mimeType)) {
                throw exception(WHITEBOARD_VIDEO_INVALID, "重试的视频格式不一致");
            }
            return summary(previous);
        }
        if (session.getStatus() != 0) {
            throw exception(WHITEBOARD_SESSION_NOT_ACTIVE);
        }
        EduWhiteboardVideoDO latest = videoMapper.selectLatest(session.getId());
        if (latest != null && latest.getStatus() == Status.LIVE) {
            throw exception(WHITEBOARD_VIDEO_INVALID, "当前课堂已有视频直播");
        }
        requireStorage();
        try {
            storage.ensureWritable();
        } catch (IOException ex) {
            log.error("Whiteboard video storage is not writable", ex);
            throw exception(WHITEBOARD_VIDEO_UNAVAILABLE, "私有视频存储不可写入");
        }
        credentials.consumeChallenge(request.nonce(), START, session.getId());
        LocalDateTime now = utcNow();
        EduWhiteboardVideoDO recording = new EduWhiteboardVideoDO();
        recording.setTenantId(TenantContextHolder.getRequiredTenantId());
        recording.setSessionId(session.getId());
        recording.setWhiteboardId(session.getWhiteboardId());
        recording.setOwnerUserId(session.getTeacherUserId());
        recording.setStartNonce(request.nonce());
        recording.setStatus(Status.LIVE);
        recording.setMimeType(mimeType);
        recording.setChunkCount(0);
        recording.setByteCount(0L);
        recording.setQualities("");
        recording.setStartedAt(now);
        recording.setLastUploadAt(now);
        videoMapper.insert(recording);
        return summary(recording);
    }

    @Transactional(rollbackFor = Exception.class)
    public void upload(long recordingId, int index, MultipartFile file) throws IOException {
        if (file.isEmpty() || file.getSize() > MAX_CHUNK_BYTES || index < 0 || index >= MAX_CHUNKS) {
            throw exception(WHITEBOARD_VIDEO_INVALID, "视频分片编号或大小超出限制");
        }
        byte[] bytes;
        try (InputStream input = file.getInputStream()) {
            bytes = input.readNBytes(MAX_CHUNK_BYTES + 1);
        }
        if (bytes.length != file.getSize() || bytes.length > MAX_CHUNK_BYTES) {
            throw exception(WHITEBOARD_VIDEO_INVALID, "视频分片大小不一致");
        }
        EduWhiteboardVideoDO recording = lockOwnedRecording(recordingId);
        String sha256 = checksum(bytes);
        if (index < recording.getChunkCount()) {
            EduWhiteboardVideoChunkDO existing = chunkMapper.selectByIndex(recordingId, index);
            if (existing != null && existing.getByteLength() == bytes.length && existing.getSha256().equals(sha256)) {
                return;
            }
            throw exception(WHITEBOARD_VIDEO_INVALID, "重试的视频分片内容不一致");
        }
        requireStorage();
        EduWhiteboardSessionDO session = sessionMapper.selectById(recording.getSessionId());
        if (recording.getStatus() != Status.LIVE || session == null || (session.getStatus() != 0
                && (session.getEndedTime() == null || session.getEndedTime().isBefore(LocalDateTime.now().minusSeconds(30))))) {
            throw exception(WHITEBOARD_VIDEO_INVALID, "视频直播已结束");
        }
        if (index != recording.getChunkCount()) {
            throw exception(WHITEBOARD_VIDEO_INVALID, "视频分片必须按序上传");
        }
        LocalDateTime now = utcNow();
        long committedSize = recording.getByteCount() + bytes.length;
        if (committedSize > MAX_RECORDING_BYTES || now.isAfter(recording.getStartedAt().plusHours(4))) {
            throw exception(WHITEBOARD_VIDEO_INVALID, "课堂视频已达到时长或存储上限");
        }
        if (index == 0 && !EduWhiteboardWebmIndex.startsWithHeader(bytes)) {
            throw exception(WHITEBOARD_VIDEO_INVALID, "视频首个分片缺少 WebM 头");
        }
        storage.append(recording, bytes);
        EduWhiteboardVideoChunkDO chunk = new EduWhiteboardVideoChunkDO();
        chunk.setTenantId(recording.getTenantId());
        chunk.setRecordingId(recordingId);
        chunk.setChunkIndex(index);
        chunk.setByteOffset(recording.getByteCount());
        chunk.setByteLength(bytes.length);
        chunk.setSha256(sha256);
        chunkMapper.insert(chunk);
        indexLiveStream(recording, committedSize);
        recording.setChunkCount(index + 1);
        recording.setByteCount(committedSize);
        recording.setLastUploadAt(now);
        videoMapper.updateById(recording);
    }

    @Transactional(rollbackFor = Exception.class)
    public Summary finish(Finish request) {
        EduWhiteboardVideoDO recording = lockOwnedRecording(request.recordingId());
        if (!recording.getChunkCount().equals(request.chunkCount())) {
            throw exception(WHITEBOARD_VIDEO_INVALID, "已接收的视频分片数量与结束请求不一致");
        }
        if (recording.getStatus() == Status.LIVE) {
            finalizeLive(recording);
        }
        return summary(recording);
    }

    @Transactional(rollbackFor = Exception.class)
    public void finalizeIfIdle(Long recordingId, LocalDateTime idleBefore) {
        EduWhiteboardVideoDO recording = videoMapper.selectForUpdate(recordingId);
        if (recording != null && recording.getStatus() == Status.LIVE
                && !recording.getLastUploadAt().isAfter(idleBefore)) {
            finalizeLive(recording);
        }
    }

    private void finalizeLive(EduWhiteboardVideoDO recording) {
        recording.setFinishedAt(utcNow());
        recording.setStatus(recording.getChunkCount() == 0 ? Status.FAILED : Status.PROCESSING);
        if (recording.getChunkCount() == 0 && storage.isConfigured()) {
            try {
                Files.deleteIfExists(storage.source(recording));
            } catch (IOException ex) {
                log.warn("Could not clean up uncommitted video bytes for recording {}", recording.getId(), ex);
            }
        }
        videoMapper.updateById(recording);
    }

    public Summary status(long sessionId) {
        EduWhiteboardSessionDO session = requireReadableSession(sessionId);
        EduWhiteboardVideoDO recording = storage.isConfigured() ? videoMapper.selectLatest(sessionId) : null;
        if (recording == null || recording.getStatus() == Status.LIVE && session.getStatus() != 0) {
            return null;
        }
        return summary(recording);
    }

    public List<Summary> replays(long whiteboardId) {
        if (!storage.isConfigured()) {
            return List.of();
        }
        whiteboardService.validateAccessible(whiteboardId);
        return readableReadyRecordings(List.of(whiteboardId)).stream().map(EduWhiteboardVideoService::summary).toList();
    }

    public List<StudentReplay> studentReplays() {
        if (!storage.isConfigured()) return List.of();
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        Long schoolId = managementService.getCurrentSchoolId();
        EduStudentDO student = studentMapper.selectByUserId(userId);
        if (student == null || student.getClassId() == null || !Objects.equals(student.getUserId(), userId)
                || !Objects.equals(student.getSchoolId(), schoolId)) return List.of();
        List<Long> roster = participantMapper.selectRecentForStudent(userId, student.getId()).stream()
                .map(EduWhiteboardParticipantDO::getSessionId).distinct().toList();
        if (roster.isEmpty()) return List.of();
        List<Long> sessions = sessionMapper.selectBatchIds(roster).stream()
                .filter(session -> Objects.equals(session.getSchoolId(), schoolId)
                        && Objects.equals(session.getClassId(), student.getClassId()))
                .map(EduWhiteboardSessionDO::getId).toList();
        List<EduWhiteboardVideoDO> recordings = videoMapper.selectStudentReplays(sessions).stream()
                .filter(recording -> qualities(recording).contains(360))
                .toList();
        if (recordings.isEmpty()) return List.of();
        var boards = DataPermissionUtils.executeIgnore(() -> whiteboardMapper.selectBatchIds(
                recordings.stream().map(EduWhiteboardVideoDO::getWhiteboardId).distinct().toList()));
        var titles = boards.stream().filter(board -> Objects.equals(board.getSchoolId(), schoolId))
                .collect(Collectors.toMap(EduWhiteboardDO::getId, EduWhiteboardDO::getTitle));
        return recordings.stream().map(recording -> new StudentReplay(recording.getId(),
                titles.getOrDefault(recording.getWhiteboardId(), "课堂回放"), recording.getFinishedAt() == null
                ? null : recording.getFinishedAt().toInstant(ZoneOffset.UTC).toString())).toList();
    }

    public Map<Long, Long> replayAvailability(List<Long> whiteboardIds) {
        if (!storage.isConfigured() || whiteboardIds.isEmpty()) {
            return Map.of();
        }
        Long schoolId = managementService.getCurrentSchoolId();
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduDataScope scope = dataScopeService.resolveCurrent();
        List<Long> accessibleIds = whiteboardMapper.selectBatchIds(whiteboardIds.stream().distinct().toList()).stream()
                .filter(whiteboard -> Objects.equals(whiteboard.getSchoolId(), schoolId))
                .filter(whiteboard -> EduWhiteboardService.canAccess(whiteboard, scope, userId))
                .map(EduWhiteboardDO::getId).toList();
        return readableReadyRecordings(accessibleIds).stream().collect(
                Collectors.groupingBy(EduWhiteboardVideoDO::getWhiteboardId, Collectors.counting()));
    }

    public byte[] liveInit(long recordingId) throws IOException {
        EduWhiteboardVideoDO recording = requireLiveRead(recordingId);
        long initLength = liveIndexState(recording).initLength();
        return initLength == 0 ? null : storage.read(recording, 0, Math.toIntExact(initLength));
    }

    public byte[] liveChunk(long recordingId, int index) throws IOException {
        EduWhiteboardVideoDO recording = requireLiveRead(recordingId);
        if (index >= recording.getChunkCount()) {
            return null;
        }
        EduWhiteboardVideoChunkDO chunk = chunkMapper.selectByIndex(recordingId, index);
        return chunk == null ? null : storage.read(recording, chunk.getByteOffset(), chunk.getByteLength());
    }

    public PlaybackTicket issuePlaybackTicket(PlaybackTicketRequest request) {
        EduWhiteboardVideoDO recording = requireRecording(request.recordingId());
        requireReadableSession(recording.getSessionId());
        int quality = request.quality();
        if (recording.getStatus() != Status.READY || !qualities(recording).contains(quality)
                || !Files.isRegularFile(storage.rendition(recording, quality))) {
            throw exception(WHITEBOARD_VIDEO_NOT_FOUND);
        }
        String keyFingerprint = "";
        if (quality > 360) {
            keyFingerprint = credentials.validateSignature(request.nonce(), request.signature(), PLAYBACK, recording.getId());
            credentials.consumeChallenge(request.nonce(), PLAYBACK, recording.getId());
        }
        return credentials.issueTicket(recording.getId(), quality, keyFingerprint);
    }

    public Path playback(long recordingId, int quality, String ticket, String mediaProof) {
        if (!storage.isConfigured() || !QUALITIES.contains(quality)) {
            return null;
        }
        Long tenantId = credentials.findTicketTenant(ticket, recordingId, quality, mediaProof);
        if (tenantId == null) {
            return null;
        }
        AtomicReference<Path> file = new AtomicReference<>();
        TenantUtils.execute(tenantId, () -> {
            try {
                tenantService.validTenant(tenantId);
            } catch (ServiceException ex) {
                return;
            }
            EduWhiteboardVideoDO recording = videoMapper.selectById(recordingId);
            if (recording != null && Objects.equals(recording.getTenantId(), tenantId)
                    && recording.getStatus() == Status.READY && qualities(recording).contains(quality)) {
                Path candidate = storage.rendition(recording, quality);
                if (Files.isRegularFile(candidate)) {
                    file.set(candidate);
                }
            }
        });
        return file.get();
    }

    private EduWhiteboardVideoDO requireLiveRead(long recordingId) {
        EduWhiteboardVideoDO recording = requireRecording(recordingId);
        EduWhiteboardSessionDO session = requireReadableSession(recording.getSessionId());
        if (recording.getStatus() != Status.LIVE || session.getStatus() != 0) {
            throw exception(WHITEBOARD_VIDEO_NOT_FOUND);
        }
        return recording;
    }

    private EduWhiteboardVideoDO lockOwnedRecording(long recordingId) {
        EduWhiteboardVideoDO recording = videoMapper.selectForUpdate(recordingId);
        if (recording == null || !Objects.equals(recording.getOwnerUserId(), SecurityFrameworkUtils.getLoginUserId())) {
            throw exception(WHITEBOARD_VIDEO_NOT_FOUND);
        }
        requireOwnerSession(sessionMapper.selectById(recording.getSessionId()), false);
        return recording;
    }

    private EduWhiteboardVideoDO requireRecording(long recordingId) {
        requireStorage();
        EduWhiteboardVideoDO recording = videoMapper.selectById(recordingId);
        if (recording == null) {
            throw exception(WHITEBOARD_VIDEO_NOT_FOUND);
        }
        return recording;
    }

    private void requireOwnerSession(EduWhiteboardSessionDO session, boolean activeRequired) {
        if (session == null || !Objects.equals(session.getTeacherUserId(), SecurityFrameworkUtils.getLoginUserId())
                || !Objects.equals(session.getSchoolId(), managementService.getCurrentSchoolId())
                || activeRequired && session.getStatus() != 0) {
            throw exception(WHITEBOARD_SESSION_NOT_ACTIVE);
        }
    }

    private EduWhiteboardSessionDO requireReadableSession(long sessionId) {
        EduWhiteboardSessionDO session = sessionMapper.selectById(sessionId);
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        if (session == null || !Objects.equals(session.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(WHITEBOARD_VIDEO_NOT_FOUND);
        }
        if (permissionApi.hasAnyPermissions(userId, "edu:whiteboard:query", "edu:whiteboard:present")
                && (Objects.equals(session.getTeacherUserId(), userId)
                || EduWhiteboardSessionService.isWithinTeachingScope(session, dataScopeService.resolveCurrent()))) {
            return session;
        }
        if (sessionService.isRosteredStudent(session, userId)) {
            return session;
        }
        throw exception(WHITEBOARD_VIDEO_NOT_FOUND);
    }

    private List<EduWhiteboardVideoDO> readableReadyRecordings(Collection<Long> whiteboardIds) {
        if (whiteboardIds.isEmpty()) {
            return List.of();
        }
        List<EduWhiteboardVideoDO> recordings = videoMapper.selectReady(whiteboardIds);
        if (recordings.isEmpty()) {
            return List.of();
        }
        Set<Long> sessionIds = recordings.stream().map(EduWhiteboardVideoDO::getSessionId).collect(Collectors.toSet());
        Map<Long, EduWhiteboardSessionDO> sessions = sessionMapper.selectBatchIds(sessionIds).stream()
                .collect(Collectors.toMap(EduWhiteboardSessionDO::getId, Function.identity()));
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        Long schoolId = managementService.getCurrentSchoolId();
        EduDataScope scope = dataScopeService.resolveCurrent();
        return recordings.stream().filter(recording -> {
            EduWhiteboardSessionDO session = sessions.get(recording.getSessionId());
            return session != null && Objects.equals(session.getSchoolId(), schoolId)
                    && (Objects.equals(session.getTeacherUserId(), userId)
                    || EduWhiteboardSessionService.isWithinTeachingScope(session, scope));
        }).toList();
    }

    private void requireStorage() {
        if (!storage.isConfigured()) {
            throw exception(WHITEBOARD_VIDEO_UNAVAILABLE, "请联系管理员配置私有视频存储");
        }
    }

    private void indexLiveStream(EduWhiteboardVideoDO recording, long committedSize) throws IOException {
        EduWhiteboardWebmIndex.State before = liveIndexState(recording);
        EduWhiteboardWebmIndex.State after = EduWhiteboardWebmIndex.advance(storage.source(recording), before, committedSize);
        recording.setLiveIndexState(JsonUtils.toJsonString(after));
        if (after.seekOffset() > before.seekOffset()) {
            EduWhiteboardVideoChunkDO joinChunk = chunkMapper.selectByOffset(recording.getId(), after.seekOffset());
            recording.setLiveStartIndex(joinChunk.getChunkIndex());
            recording.setLiveStartOffset(Math.toIntExact(after.seekOffset() - joinChunk.getByteOffset()));
        }
    }

    private static EduWhiteboardWebmIndex.State liveIndexState(EduWhiteboardVideoDO recording) {
        return recording.getLiveIndexState() == null ? EduWhiteboardWebmIndex.State.initial()
                : JsonUtils.parseObject(recording.getLiveIndexState(), EduWhiteboardWebmIndex.State.class);
    }

    private static String checksum(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private static List<Integer> qualities(EduWhiteboardVideoDO recording) {
        return recording.getQualities().isEmpty() ? List.of()
                : Arrays.stream(recording.getQualities().split(",")).map(Integer::valueOf).toList();
    }

    private static Summary summary(EduWhiteboardVideoDO recording) {
        LocalDateTime finishedAt = recording.getFinishedAt();
        boolean live = recording.getStatus() == Status.LIVE;
        return new Summary(recording.getId(), recording.getSessionId(), recording.getWhiteboardId(),
                recording.getStatus().name(), recording.getMimeType(), recording.getChunkCount(), qualities(recording),
                recording.getStartedAt().toInstant(ZoneOffset.UTC).toString(),
                finishedAt == null ? null : finishedAt.toInstant(ZoneOffset.UTC).toString(),
                live ? recording.getLiveStartIndex() : null, live ? recording.getLiveStartOffset() : null);
    }
}
