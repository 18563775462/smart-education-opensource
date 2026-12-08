package cn.iocoder.yudao.module.ai.service.education;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentAuditStatsRespVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentAuditDO;
import cn.iocoder.yudao.module.ai.dal.mysql.education.AiEducationAgentAuditMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 当前账号的 Agent 工具调用质量统计，不跨租户、也不跨用户聚合。 */
@Service
public class EducationAgentAuditStatsService {

    static final long SLOW_CALL_THRESHOLD_MS = 5_000;
    static final int MAX_SAMPLE_SIZE = 10_000;

    @Resource private AiEducationAgentAuditMapper auditMapper;

    public EducationAgentAuditStatsRespVO getStats(Integer requestedDays, Long userId) {
        int days = requestedDays == null ? 7 : Math.max(1, Math.min(requestedDays, 30));
        LocalDateTime beginTime = LocalDate.now().minusDays(days - 1L).atStartOfDay();
        List<AiEducationAgentAuditDO> queried = auditMapper
                .selectRecentByUserId(userId, beginTime, MAX_SAMPLE_SIZE + 1);
        boolean truncated = queried.size() > MAX_SAMPLE_SIZE;
        List<AiEducationAgentAuditDO> records = truncated ? queried.subList(0, MAX_SAMPLE_SIZE) : queried;

        int total = records.size();
        int success = (int) records.stream().filter(item -> Boolean.TRUE.equals(item.getSuccess())).count();
        int failure = total - success;
        int slow = (int) records.stream().filter(this::isSlow).count();
        int wildcard = (int) records.stream().filter(this::isWildcardGrant).count();
        long average = roundedAverage(records.stream().map(this::duration).toList());
        long p95 = percentile95(records.stream().map(this::duration).toList());
        double successRate = total == 0 ? 0 : Math.round(success * 10_000.0 / total) / 100.0;

        return new EducationAgentAuditStatsRespVO(days, beginTime, total, success, failure, slow, wildcard,
                successRate, average, p95, truncated, buildToolStats(records), buildDailyStats(records),
                buildSlowestCalls(records));
    }

    private List<EducationAgentAuditStatsRespVO.ToolStat> buildToolStats(List<AiEducationAgentAuditDO> records) {
        Map<String, List<AiEducationAgentAuditDO>> grouped = new LinkedHashMap<>();
        records.forEach(item -> grouped.computeIfAbsent(item.getToolName(), ignored -> new ArrayList<>()).add(item));
        return grouped.entrySet().stream().map(entry -> {
            List<AiEducationAgentAuditDO> items = entry.getValue();
            int success = (int) items.stream().filter(item -> Boolean.TRUE.equals(item.getSuccess())).count();
            return new EducationAgentAuditStatsRespVO.ToolStat(entry.getKey(), items.size(), success,
                    items.size() - success, (int) items.stream().filter(this::isSlow).count(),
                    roundedAverage(items.stream().map(this::duration).toList()),
                    items.stream().mapToLong(this::duration).max().orElse(0));
        }).sorted(Comparator.comparingInt(EducationAgentAuditStatsRespVO.ToolStat::callCount).reversed()
                .thenComparing(EducationAgentAuditStatsRespVO.ToolStat::toolName)).toList();
    }

    private List<EducationAgentAuditStatsRespVO.DailyStat> buildDailyStats(List<AiEducationAgentAuditDO> records) {
        Map<LocalDate, List<AiEducationAgentAuditDO>> grouped = new LinkedHashMap<>();
        records.stream().sorted(Comparator.comparing(AiEducationAgentAuditDO::getCreateTime))
                .forEach(item -> grouped.computeIfAbsent(item.getCreateTime().toLocalDate(), ignored -> new ArrayList<>())
                        .add(item));
        return grouped.entrySet().stream().map(entry -> new EducationAgentAuditStatsRespVO.DailyStat(
                entry.getKey(), entry.getValue().size(),
                (int) entry.getValue().stream().filter(item -> !Boolean.TRUE.equals(item.getSuccess())).count(),
                (int) entry.getValue().stream().filter(this::isSlow).count(),
                roundedAverage(entry.getValue().stream().map(this::duration).toList()))).toList();
    }

    private List<EducationAgentAuditStatsRespVO.SlowCall> buildSlowestCalls(List<AiEducationAgentAuditDO> records) {
        return records.stream().filter(item -> isSlow(item) || !Boolean.TRUE.equals(item.getSuccess()))
                .sorted(Comparator.comparingLong(this::duration).reversed()).limit(10)
                .map(item -> new EducationAgentAuditStatsRespVO.SlowCall(item.getId(), item.getConversationId(),
                        item.getToolName(), duration(item), Boolean.TRUE.equals(item.getSuccess()),
                        item.getErrorMessage(), item.getCreateTime())).toList();
    }

    private boolean isSlow(AiEducationAgentAuditDO item) {
        return duration(item) >= SLOW_CALL_THRESHOLD_MS;
    }

    private boolean isWildcardGrant(AiEducationAgentAuditDO item) {
        JsonNode snapshot = JsonUtils.parseObjectQuietly(item.getScopeSnapshot(), JsonNode.class);
        return snapshot != null && "agent-v2".equals(snapshot.path("runtime").asText())
                && snapshot.path("wildcardGrant").isBoolean() && snapshot.path("wildcardGrant").booleanValue();
    }

    private long duration(AiEducationAgentAuditDO item) {
        return item.getDurationMs() == null ? 0 : Math.max(0, item.getDurationMs());
    }

    private long roundedAverage(List<Long> values) {
        return values.isEmpty() ? 0 : Math.round(values.stream().mapToLong(Long::longValue).average().orElse(0));
    }

    private long percentile95(List<Long> values) {
        if (values.isEmpty()) return 0;
        List<Long> sorted = values.stream().sorted().toList();
        int index = Math.max(0, (int) Math.ceil(sorted.size() * 0.95) - 1);
        return sorted.get(index);
    }
}
