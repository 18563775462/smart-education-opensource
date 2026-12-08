package cn.iocoder.yudao.module.ai.service.education;

import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentAuditDO;
import cn.iocoder.yudao.module.ai.dal.mysql.education.AiEducationAgentAuditMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EducationAgentAuditStatsServiceTest {

    private final AiEducationAgentAuditMapper mapper = mock(AiEducationAgentAuditMapper.class);
    private final EducationAgentAuditStatsService service = new EducationAgentAuditStatsService();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "auditMapper", mapper);
    }

    @Test
    void shouldAggregateCurrentUserQualityAndSlowCalls() {
        when(mapper.selectRecentByUserId(eq(7L), any(), eq(10_001))).thenReturn(List.of(
                audit(1L, "education_query_exams", true, 100, LocalDateTime.now().minusDays(1))
                        .setScopeSnapshot("{\"runtime\":\"agent-v2\",\"wildcardGrant\":true}"),
                audit(2L, "education_query_exams", false, 300, LocalDateTime.now().minusDays(1))
                        .setScopeSnapshot("{\"runtime\":\"agent-v2\",\"wildcardGrant\":true}"),
                audit(3L, "agent_delegate_analysis", true, 6_000, LocalDateTime.now())
                        .setScopeSnapshot("historical non-JSON value")));

        var result = service.getStats(7, 7L);

        assertThat(result.totalCalls()).isEqualTo(3);
        assertThat(result.successCalls()).isEqualTo(2);
        assertThat(result.failureCalls()).isEqualTo(1);
        assertThat(result.slowCalls()).isEqualTo(1);
        assertThat(result.wildcardGrantCalls()).isEqualTo(2);
        assertThat(result.successRate()).isEqualTo(66.67);
        assertThat(result.averageDurationMs()).isEqualTo(2_133);
        assertThat(result.p95DurationMs()).isEqualTo(6_000);
        assertThat(result.tools()).extracting(item -> item.toolName())
                .containsExactly("education_query_exams", "agent_delegate_analysis");
        assertThat(result.daily()).hasSize(2);
        assertThat(result.slowestCalls()).extracting(item -> item.id()).containsExactly(3L, 2L);
    }

    @Test
    void shouldClampRangeToThirtyDays() {
        when(mapper.selectRecentByUserId(eq(9L), any(), eq(10_001))).thenReturn(List.of());

        var result = service.getStats(90, 9L);

        assertThat(result.days()).isEqualTo(30);
        assertThat(result.totalCalls()).isZero();
        verify(mapper).selectRecentByUserId(eq(9L), any(), eq(10_001));
    }

    private AiEducationAgentAuditDO audit(Long id, String tool, boolean success, long duration,
            LocalDateTime createTime) {
        AiEducationAgentAuditDO item = new AiEducationAgentAuditDO().setId(id).setToolName(tool)
                .setSuccess(success).setDurationMs(duration).setConversationId(100L);
        item.setCreateTime(createTime);
        return item;
    }
}
