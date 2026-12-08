package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class EduWhiteboardVideoVO {

    private EduWhiteboardVideoVO() {
    }

    public record Start(@NotNull @Positive Long sessionId, @NotBlank @Size(max = 120) String mimeType,
                        @Size(max = 43) String nonce, @Size(max = 86) String signature) {
    }

    public record Finish(@NotNull @Positive Long recordingId, @NotNull @PositiveOrZero Integer chunkCount) {
    }

    public record ReplayAvailability(@NotNull @Size(max = 100) List<@NotNull @Positive Long> whiteboardIds) {
    }

    public record PlaybackTicketRequest(@NotNull @Positive Long recordingId, @NotNull @Positive Integer quality,
                                        @Size(max = 43) String nonce, @Size(max = 86) String signature) {
    }

    public record DesktopChallenge(String nonce, String expiresAt) {
    }

    public record PlaybackTicket(String ticket, String expiresAt) {
    }

    public record StudentReplay(Long id, String title, String finishedAt) {
    }

    public record Summary(Long id, Long sessionId, Long whiteboardId, String status, String mimeType,
                          int chunkCount, List<Integer> qualities, String startedAt, String finishedAt,
                          Integer liveStartIndex, Integer liveStartOffset) {
    }
}
