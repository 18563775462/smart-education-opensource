package cn.iocoder.yudao.module.ai.controller.admin.education.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "管理后台 - 智慧教育 Agent 运行质量统计 Response VO")
public record EducationAgentAuditStatsRespVO(
        int days,
        LocalDateTime beginTime,
        int totalCalls,
        int successCalls,
        int failureCalls,
        int slowCalls,
        int wildcardGrantCalls,
        double successRate,
        long averageDurationMs,
        long p95DurationMs,
        boolean sampleTruncated,
        List<ToolStat> tools,
        List<DailyStat> daily,
        List<SlowCall> slowestCalls) {

    public record ToolStat(String toolName, int callCount, int successCount, int failureCount,
                           int slowCount, long averageDurationMs, long maxDurationMs) {}

    public record DailyStat(LocalDate date, int callCount, int failureCount,
                            int slowCount, long averageDurationMs) {}

    public record SlowCall(Long id, Long conversationId, String toolName, long durationMs,
                           boolean success, String errorMessage, LocalDateTime createTime) {}
}
