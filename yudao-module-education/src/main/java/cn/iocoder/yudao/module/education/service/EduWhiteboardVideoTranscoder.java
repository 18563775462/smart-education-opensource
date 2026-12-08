package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardVideoDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardVideoDO.Status;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardVideoMapper;
import cn.iocoder.yudao.module.system.dal.dataobject.tenant.TenantDO;
import cn.iocoder.yudao.module.system.service.tenant.TenantService;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@Slf4j
class EduWhiteboardVideoTranscoder {

    private static final int[] QUALITY_HEIGHTS = {360, 720, 1080, 1440, 2160};
    /** 白板板书只需 1080p；1440/2160 会吃掉数倍内存与时长，3G 内存的应用机会被拖死。 */
    private static final int MAX_QUALITY_HEIGHT = 1080;
    private static final int PROCESS_TIMEOUT_MINUTES = 120;

    @Resource private EduWhiteboardVideoMapper videoMapper;
    @Resource private EduWhiteboardVideoStorage storage;
    @Resource private EduWhiteboardVideoService videoService;
    @Resource private TenantService tenantService;

    private final String ffmpeg;
    private final String ffprobe;
    private final AtomicBoolean working = new AtomicBoolean();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "education-whiteboard-video-transcode");
        thread.setDaemon(true);
        return thread;
    });

    EduWhiteboardVideoTranscoder(@Value("${edu.whiteboard.video.ffmpeg:ffmpeg}") String ffmpeg,
                                  @Value("${edu.whiteboard.video.ffprobe:ffprobe}") String ffprobe) {
        this.ffmpeg = ffmpeg;
        this.ffprobe = ffprobe;
    }

    @Scheduled(fixedDelay = 10_000, initialDelay = 10_000)
    public void poll() {
        if (!storage.isConfigured()) {
            return;
        }
        List<Long> tenantIds = tenantService.getTenantListByStatus(0).stream().map(TenantDO::getId).toList();
        LocalDateTime idleBefore = EduWhiteboardVideoService.utcNow().minusMinutes(2);
        for (Long tenantId : tenantIds) {
            try {
                TenantUtils.execute(tenantId, () -> {
                    for (EduWhiteboardVideoDO video : videoMapper.selectWorkerBatch(Status.LIVE, idleBefore)) {
                        videoService.finalizeIfIdle(video.getId(), idleBefore);
                    }
                });
            } catch (RuntimeException ex) {
                log.error("Could not finalize idle whiteboard broadcasts for tenant {}", tenantId, ex);
            }
        }
        if (working.compareAndSet(false, true)) {
            executor.execute(() -> {
                try {
                    for (Long tenantId : tenantIds) {
                        TenantUtils.execute(tenantId, () -> processTenant(tenantId));
                    }
                } finally {
                    working.set(false);
                }
            });
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    private void processTenant(Long tenantId) {
        if (Thread.currentThread().isInterrupted()) {
            return;
        }
        try {
            for (EduWhiteboardVideoDO video : videoMapper.selectWorkerBatch(Status.PROCESSING, null)) {
                if (process(video) || Thread.currentThread().isInterrupted()) {
                    return;
                }
            }
        } catch (RuntimeException ex) {
            log.error("Could not process whiteboard recordings for tenant {}", tenantId, ex);
        }
    }

    private boolean process(EduWhiteboardVideoDO queued) {
        Path lockPath = storage.directory(queued).resolve("transcode.lock");
        // All application nodes serving these files must share the same filesystem and file locking.
        try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock lock = channel.tryLock()) {
            if (lock == null) {
                return false;
            }
            EduWhiteboardVideoDO video = videoMapper.selectById(queued.getId());
            if (video == null || video.getStatus() != Status.PROCESSING) {
                return false;
            }
            List<Integer> heights;
            try {
                storage.truncateToCommittedSize(video);
                heights = transcode(storage.source(video), storage.directory(video));
            } catch (IOException ex) {
                log.warn("Could not transcode whiteboard recording {}: {}", video.getId(), ex.getMessage());
                heights = List.of();
            }
            EduWhiteboardVideoDO update = new EduWhiteboardVideoDO();
            update.setId(video.getId());
            update.setQualities(String.join(",", heights.stream().map(String::valueOf).toList()));
            update.setStatus(heights.isEmpty() ? Status.FAILED : Status.READY);
            if (videoMapper.updateById(update) == 1 && !heights.isEmpty()) {
                deleteAfterProcessing(storage.source(video));
            }
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException ex) {
            log.warn("Could not access whiteboard recording {} for transcoding: {}", queued.getId(), ex.getMessage());
            return false;
        }
    }

    List<Integer> transcode(Path input, Path directory) throws IOException, InterruptedException {
        int sourceHeight = sourceHeight(input, directory);
        List<Integer> generated = new ArrayList<>();
        for (int height : QUALITY_HEIGHTS) {
            if (height > MAX_QUALITY_HEIGHT) {
                break;
            }
            if (height != 360 && sourceHeight < height) {
                break;
            }
            Path temporary = directory.resolve(height + ".pending.mp4");
            try {
                encode(input, temporary, height);
                Files.move(temporary, directory.resolve(height + ".mp4"),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                generated.add(height);
            } catch (IOException ex) {
                if (height == 360) {
                    throw ex;
                }
                log.warn("Could not generate the {}p rendition: {}", height, ex.getMessage());
            } finally {
                deleteAfterProcessing(temporary);
            }
        }
        return generated;
    }

    private int sourceHeight(Path input, Path directory) throws IOException, InterruptedException {
        Path metadata = directory.resolve("probe.txt");
        try {
            run(List.of(ffprobe, "-v", "error", "-protocol_whitelist", "file", "-f", "matroska",
                    "-select_streams", "v:0", "-show_entries", "stream=width,height", "-of", "csv=p=0",
                    input.toString()), metadata, 1);
            String[] dimensions = Files.readString(metadata).trim().split(",");
            if (dimensions.length == 2) {
                int width = Integer.parseInt(dimensions[0]);
                int height = Integer.parseInt(dimensions[1]);
                if (width >= 2 && width <= 8192 && height >= 2 && height <= 4320) {
                    return height;
                }
            }
            throw new IOException("Unsupported WebM video dimensions");
        } catch (NumberFormatException ex) {
            throw new IOException("Could not probe WebM video dimensions", ex);
        } finally {
            deleteAfterProcessing(metadata);
        }
    }

    private void encode(Path input, Path output, int height) throws IOException, InterruptedException {
        run(List.of(ffmpeg, "-nostdin", "-hide_banner", "-v", "error", "-y", "-protocol_whitelist", "file",
                "-threads", "2", "-f", "matroska", "-i", input.toString(), "-map", "0:v:0", "-map", "0:a:0?",
                "-vf", "scale=-2:trunc(min(ih\\," + height + ")/2)*2", "-filter_threads", "2", "-map_metadata", "-1",
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "23", "-pix_fmt", "yuv420p", "-threads", "2",
                "-c:a", "aac", "-b:a", "96k", "-movflags", "+faststart", "-f", "mp4", output.toString()),
                null, PROCESS_TIMEOUT_MINUTES);
        if (!Files.isRegularFile(output) || Files.size(output) == 0) {
            throw new IOException("FFmpeg produced no MP4 data");
        }
    }

    private static void run(List<String> command, Path stdout, int timeoutMinutes) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .redirectOutput(stdout == null ? ProcessBuilder.Redirect.DISCARD : ProcessBuilder.Redirect.to(stdout.toFile()))
                .start();
        try {
            if (!process.waitFor(timeoutMinutes, TimeUnit.MINUTES)) {
                throw new IOException("Media tool timed out");
            }
            if (process.exitValue() != 0) {
                throw new IOException("Media tool failed with exit code " + process.exitValue());
            }
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private static void deleteAfterProcessing(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            log.warn("Could not clean up whiteboard video file {}: {}", path.getFileName(), ex.getMessage());
        }
    }
}
