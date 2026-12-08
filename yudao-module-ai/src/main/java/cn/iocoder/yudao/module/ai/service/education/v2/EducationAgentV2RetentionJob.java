package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatConversationMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 定期清理长期摘要，避免教育敏感语义无限期保留。完整消息仍由业务保留策略管理。 */
@Component
@Slf4j
public class EducationAgentV2RetentionJob {

    @Resource
    private AiChatConversationMapper conversationMapper;

    @Value("${yudao.ai.education-agent-v2.summary-retention-days:180}")
    private int retentionDays;

    @Scheduled(cron = "0 35 3 * * ?")
    public void clearExpiredSummaries() {
        int days = Math.max(7, Math.min(retentionDays, 3650));
        int affected = conversationMapper.clearExpiredContextSummaries(days);
        if (affected > 0) {
            log.info("[clearExpiredSummaries][清理 Agent V2 长期摘要 {} 条，保留 {} 天]", affected, days);
        }
    }
}
