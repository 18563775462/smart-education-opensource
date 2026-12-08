package cn.iocoder.yudao.module.ai.tool.education;

import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;

import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/** 单次 Agent 回答的线程安全工具审计收集器。 */
public class EducationAgentAuditContext {

    private final Queue<Event> events = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean persisted = new AtomicBoolean();

    public void record(String toolName, long durationMs, boolean success, int resultCount,
                       List<Long> segmentIds, EduDataScope scope, Throwable error) {
        events.add(new Event(toolName, durationMs, success, resultCount, List.copyOf(segmentIds),
                scope != null && scope.isAllSchool(), scope == null ? List.of() : List.copyOf(scope.getCampusIds()),
                scope == null ? List.of() : List.copyOf(scope.getGradeIds()),
                scope == null ? List.of() : List.copyOf(scope.getClassIds()),
                error == null ? null : error.getClass().getSimpleName(),
                error == null ? null : abbreviate(error.getMessage(), 1000)));
    }

    public List<Event> snapshot() {
        return List.copyOf(events);
    }

    public boolean markPersisted() {
        return persisted.compareAndSet(false, true);
    }

    private static String abbreviate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    public record Event(String toolName, long durationMs, boolean success, int resultCount,
                        List<Long> segmentIds, boolean allSchool, List<Long> campusIds,
                        List<Long> gradeIds, List<Long> classIds, String errorType, String errorMessage) {}

}
