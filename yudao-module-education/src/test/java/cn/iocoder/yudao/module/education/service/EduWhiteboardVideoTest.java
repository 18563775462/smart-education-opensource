package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.controller.admin.EduWhiteboardVideoController;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardVideoVO.Finish;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardParticipantDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardSessionDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardVideoChunkDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardVideoDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardVideoDO.Status;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardSessionMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardParticipantMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardVideoChunkMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardVideoMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class EduWhiteboardVideoTest extends BaseMockitoUnitTest {

    @TempDir Path directory;
    @InjectMocks private EduWhiteboardVideoService service;
    @Mock private EduWhiteboardVideoMapper videoMapper;
    @Mock private EduWhiteboardVideoChunkMapper chunkMapper;
    @Mock private EduWhiteboardSessionMapper sessionMapper;
    @Mock private EduStudentMapper studentMapper;
    @Mock private EduWhiteboardMapper whiteboardMapper;
    @Mock private EduWhiteboardParticipantMapper participantMapper;
    @Mock private EduManagementService managementService;
    @Mock private EduWhiteboardVideoStorage storage;
    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> redisValues;

    @Test
    void studentReplayListingUsesCurrentClassAndAnExactRoster() {
        when(storage.isConfigured()).thenReturn(true);
        when(managementService.getCurrentSchoolId()).thenReturn(25L);
        when(studentMapper.selectByUserId(7L)).thenReturn(new EduStudentDO()
                .setId(33L).setUserId(7L).setSchoolId(25L).setClassId(26L));
        when(participantMapper.selectRecentForStudent(7L, 33L)).thenReturn(List.of(
                new EduWhiteboardParticipantDO().setSessionId(10L),
                new EduWhiteboardParticipantDO().setSessionId(11L)));
        when(sessionMapper.selectBatchIds(List.of(10L, 11L))).thenReturn(List.of(
                new EduWhiteboardSessionDO().setId(10L).setSchoolId(25L).setClassId(26L),
                new EduWhiteboardSessionDO().setId(11L).setSchoolId(25L).setClassId(27L)));
        when(videoMapper.selectStudentReplays(List.of(10L))).thenReturn(List.of(new EduWhiteboardVideoDO()
                .setId(14L).setWhiteboardId(21L).setSessionId(10L).setQualities("360").setStatus(Status.READY)));
        when(whiteboardMapper.selectBatchIds(List.of(21L)))
                .thenReturn(List.of(new EduWhiteboardDO().setId(21L).setSchoolId(25L).setTitle("数学课")));
        try (var security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(7L);
            var result = service.studentReplays();
            assertEquals(1, result.size());
            assertEquals(14L, result.getFirst().id());
            assertEquals("数学课", result.getFirst().title());
            verify(videoMapper).selectStudentReplays(List.of(10L));
        }
    }

    @Test
    void identifiesLatestKeyframeClusterAcrossPartialChunks() throws Exception {
        // SimpleBlock keyframe, dependent video BlockGroup, then a Chromium-style keyframe BlockGroup.
        byte[] init = HexFormat.of().parseHex("1a45dfa38018538067ff1654ae6b88ae86d78101838101");
        byte[] key = HexFormat.of().parseHex("1f43b675ffe78100a3858100008000");
        byte[] delta = HexFormat.of().parseHex("1f43b675ffe78101a08aa1858100000000fb81ff");
        byte[] keyGroup = HexFormat.of().parseHex("1f43b675ffe78102a087a1858100000000");
        int lastCluster = init.length + key.length + delta.length;
        byte[] stream = new byte[lastCluster + keyGroup.length];
        System.arraycopy(init, 0, stream, 0, init.length);
        System.arraycopy(key, 0, stream, init.length, key.length);
        System.arraycopy(delta, 0, stream, init.length + key.length, delta.length);
        System.arraycopy(keyGroup, 0, stream, lastCluster, keyGroup.length);
        Path file = Files.write(directory.resolve("source.webm"), stream);
        EduWhiteboardWebmIndex.State state = EduWhiteboardWebmIndex.State.initial();
        for (int length = 1; length <= stream.length; length++) {
            state = EduWhiteboardWebmIndex.advance(file, state, length);
            if (length == lastCluster) {
                assertEquals(init.length, state.seekOffset());
            }
            state = JsonUtils.parseObject(JsonUtils.toJsonString(state), EduWhiteboardWebmIndex.State.class);
        }
        assertEquals(init.length, state.initLength());
        assertEquals(lastCluster, state.seekOffset());
    }

    @Test
    void exactUploadAndFinishRetriesRemainValidAfterProcessingStarts() throws Exception {
        EduWhiteboardVideoDO recording = new EduWhiteboardVideoDO().setId(9L).setSessionId(13L)
                .setOwnerUserId(17L).setWhiteboardId(21L).setMimeType("video/webm").setChunkCount(1)
                .setStartedAt(EduWhiteboardVideoService.utcNow()).setStatus(Status.LIVE).setQualities("");
        EduWhiteboardSessionDO session = new EduWhiteboardSessionDO().setId(13L).setTeacherUserId(17L).setSchoolId(25L);
        byte[] bytes = {1, 2, 3};
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        when(videoMapper.selectForUpdate(9L)).thenReturn(recording);
        when(sessionMapper.selectById(13L)).thenReturn(session);
        when(managementService.getCurrentSchoolId()).thenReturn(25L);
        when(chunkMapper.selectByIndex(9L, 0)).thenReturn(new EduWhiteboardVideoChunkDO().setByteLength(3).setSha256(hash));
        try (var security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(17L);
            assertEquals("PROCESSING", service.finish(new Finish(9L, 1)).status());
            assertEquals("PROCESSING", service.finish(new Finish(9L, 1)).status());
            assertDoesNotThrow(() -> service.upload(9L, 0, new MockMultipartFile("file", bytes)));
            assertThrows(ServiceException.class,
                    () -> service.upload(9L, 0, new MockMultipartFile("file", new byte[] {1, 2, 4})));
            assertThrows(ServiceException.class, () -> service.finish(new Finish(9L, 2)));
        }
        verify(videoMapper).updateById(recording);
        verifyNoInteractions(storage);
    }

    @Test
    void publicBoardReadDoesNotGrantAnotherClassRecording() {
        EduWhiteboardDO template = new EduWhiteboardDO().setId(9L).setOwnerUserId(90L)
                .setWhiteboardType(1).setSubjectId(3L).setGradeId(4L);
        EduWhiteboardSessionDO otherClass = new EduWhiteboardSessionDO().setTeacherUserId(90L)
                .setSubjectId(3L).setClassId(5L).setGradeId(4L);
        EduDataScope scope = new EduDataScope().setContentManagementAllowed(true);
        scope.getTeachingSubjectGradePairs().add(new EduDataScope.SubjectGradePair(3L, 4L));
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(3L, 6L));
        assertTrue(EduWhiteboardService.canAccess(template, scope, 50L));
        assertFalse(EduWhiteboardSessionService.isWithinTeachingScope(otherClass, scope));
    }

    @Test
    void highPlaybackRequiresSameIssuerKeyAndMatchingResource() throws Exception {
        KeyPairGenerator keyGenerator = KeyPairGenerator.getInstance("Ed25519");
        KeyPair first = keyGenerator.generateKeyPair();
        KeyPair second = keyGenerator.generateKeyPair();
        String configuredKeys = Base64.getEncoder().encodeToString(first.getPublic().getEncoded()) + ","
                + Base64.getEncoder().encodeToString(second.getPublic().getEncoded());
        EduWhiteboardVideoCredentials credentials = new EduWhiteboardVideoCredentials(redis, configuredKeys);
        when(redis.opsForValue()).thenReturn(redisValues);
        doAnswer(invocation -> {
            String redisKey = invocation.getArgument(0);
            String scope = invocation.getArgument(1);
            when(redisValues.get(redisKey)).thenReturn(scope);
            return null;
        }).when(redisValues).set(anyString(), anyString(), eq(Duration.ofHours(2)));
        String nonce = "a".repeat(43);
        String proof = sign(first, "whiteboard-video:v1\n" + nonce + "\nplayback\n41");
        String key = credentials.validateSignature(nonce, proof, "playback", 41L);
        assertThrows(ServiceException.class, () -> credentials.validateSignature(nonce, proof, "playback", 42L));
        TenantContextHolder.setTenantId(7L);
        try {
            String high = credentials.issueTicket(41L, 720, key).ticket();
            String low = credentials.issueTicket(41L, 360, "").ticket();
            assertNull(credentials.findTicketTenant(high, 41L, 720, null));
            assertNull(credentials.findTicketTenant(high, 41L, 720, sign(second, "whiteboard-video:media:v1\n" + high)));
            String mediaProof = sign(first, "whiteboard-video:media:v1\n" + high);
            assertNull(credentials.findTicketTenant(high, 41L, 1080, mediaProof));
            assertNull(credentials.findTicketTenant(high, 42L, 720, mediaProof));
            assertEquals(7L, credentials.findTicketTenant(high, 41L, 720, mediaProof));
            assertEquals(7L, credentials.findTicketTenant(low, 41L, 360, null));
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Test
    void nativePlaybackUsesHttpByteRangesAndHead() throws Exception {
        Path file = Files.writeString(directory.resolve("360.mp4"), "abcdefghij");
        EduWhiteboardVideoService playbackService = mock(EduWhiteboardVideoService.class);
        when(playbackService.playback(9L, 360, "ticket", null)).thenReturn(file);
        EduWhiteboardVideoController controller = new EduWhiteboardVideoController();
        ReflectionTestUtils.setField(controller, "service", playbackService);
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        String url = "/education/whiteboard-video/playback?recordingId=9&quality=360&ticket=ticket";
        mvc.perform(get(url).header("Range", "bytes=2-5"))
                .andExpect(status().isPartialContent()).andExpect(header().string("Content-Range", "bytes 2-5/10"))
                .andExpect(content().string("cdef"));
        mvc.perform(head(url)).andExpect(status().isOk()).andExpect(header().longValue("Content-Length", 10L));
    }

    @Test
    void ffmpegCreatesPlayableProfilesAndIndexFromWebm() throws Exception {
        assumeTrue(hasExecutable("ffmpeg") && hasExecutable("ffprobe"));
        Path input = directory.resolve("sample.webm");
        int exit = mediaTool(List.of("ffmpeg", "-nostdin", "-v", "error", "-f", "lavfi", "-i",
                "testsrc2=size=1280x720:rate=10:duration=2", "-f", "lavfi", "-i", "sine=duration=2",
                "-c:v", "libvpx", "-g", "5", "-threads", "2", "-c:a", "libopus", "-live", "1", input.toString()));
        assertEquals(0, exit);
        byte[] webm = Files.readAllBytes(input);
        EduWhiteboardWebmIndex.State state = EduWhiteboardWebmIndex.State.initial();
        for (int length = 997; length < webm.length; length += 997) {
            state = EduWhiteboardWebmIndex.advance(input, state, length);
        }
        state = EduWhiteboardWebmIndex.advance(input, state, webm.length);
        assertTrue(state.initLength() > 0);
        assertTrue(state.seekOffset() > state.initLength());
        Path lateJoin = directory.resolve("late.webm");
        Files.write(lateJoin, Arrays.copyOfRange(webm, 0, (int) state.initLength()));
        Files.write(lateJoin, Arrays.copyOfRange(webm, (int) state.seekOffset(), webm.length), java.nio.file.StandardOpenOption.APPEND);
        assertEquals(0, mediaTool(List.of("ffmpeg", "-v", "error", "-xerror", "-i", lateJoin.toString(), "-f", "null", "-")));

        EduWhiteboardVideoTranscoder transcoder = new EduWhiteboardVideoTranscoder("ffmpeg", "ffprobe");
        try {
            assertEquals(List.of(360, 720), transcoder.transcode(input, directory));
        } finally {
            transcoder.shutdown();
        }
        for (int height : List.of(360, 720)) {
            Path mp4 = directory.resolve(height + ".mp4");
            assertTrue(Files.size(mp4) > 0);
            assertEquals(0, mediaTool(List.of("ffmpeg", "-v", "error", "-xerror", "-i", mp4.toString(), "-f", "null", "-")));
        }
    }

    private static String sign(KeyPair keys, String text) throws Exception {
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(keys.getPrivate());
        signer.update(text.getBytes(StandardCharsets.UTF_8));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign());
    }

    private static boolean hasExecutable(String executable) throws InterruptedException {
        try {
            return mediaTool(List.of(executable, "-version")) == 0;
        } catch (IOException ex) {
            return false;
        }
    }

    private static int mediaTool(List<String> command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "Media fixture process timed out");
            return process.exitValue();
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
