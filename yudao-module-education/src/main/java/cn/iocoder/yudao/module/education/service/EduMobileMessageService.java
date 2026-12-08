package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.dal.dataobject.EduMobileMessageDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduMobileMessageMapper;
import cn.iocoder.yudao.module.infra.api.websocket.WebSocketSenderApi;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.MOBILE_MESSAGE_NOT_EXISTS;

@Service
@lombok.extern.slf4j.Slf4j
public class EduMobileMessageService {
    @Resource private EduMobileMessageMapper messageMapper;
    @Resource private EduMobileIdentityService identityService;
    @Resource private WebSocketSenderApi webSocketSenderApi;

    public PageResult<EduMobileMessageDO> getPage(PageParam page, Boolean unread) {
        return messageMapper.selectPageByReceiver(page, identityService.currentUserId(), unread);
    }

    public Long getUnreadCount() {
        return messageMapper.selectUnreadCount(identityService.currentUserId());
    }

    public void markRead(Long id) {
        Long userId = identityService.currentUserId();
        EduMobileMessageDO message = messageMapper.selectById(id);
        if (message == null || !Objects.equals(message.getReceiverUserId(), userId)) {
            throw exception(MOBILE_MESSAGE_NOT_EXISTS);
        }
        if (message.getReadTime() == null) {
            message.setReadTime(LocalDateTime.now());
            messageMapper.updateById(message);
        }
    }

    public void send(Collection<Long> receiverUserIds, String type, String bizType, Long bizId,
                     String title, String content) {
        for (Long userId : new LinkedHashSet<>(receiverUserIds)) {
            if (userId == null) continue;
            EduMobileMessageDO message = new EduMobileMessageDO();
            message.setReceiverUserId(userId);
            message.setMessageType(type);
            message.setBizType(bizType);
            message.setBizId(bizId);
            message.setTitle(title);
            message.setContent(content);
            messageMapper.insert(message);
            Runnable push = () -> {
                try { webSocketSenderApi.sendObject(UserTypeEnum.ADMIN.getValue(), userId,
                        "education-mobile-message", message); }
                catch (RuntimeException unavailable) { log.warn("教育在线消息推送失败，站内消息保留，messageId={}", message.getId()); }
            };
            if (TransactionSynchronizationManager.isActualTransactionActive()
                    && TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() { push.run(); }
                });
            } else push.run();
        }
    }
}
