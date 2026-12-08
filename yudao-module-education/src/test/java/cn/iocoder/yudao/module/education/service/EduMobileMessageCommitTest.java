package cn.iocoder.yudao.module.education.service;
import cn.iocoder.yudao.module.education.dal.mysql.EduMobileMessageMapper;
import cn.iocoder.yudao.module.infra.api.websocket.WebSocketSenderApi;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;

class EduMobileMessageCommitTest {
    @Test void onlineEventsAreSentAfterCommitNeverAfterRollbackAndFailureDoesNotUndoMessage() {
        var service=new EduMobileMessageService();var mapper=mock(EduMobileMessageMapper.class);var sender=mock(WebSocketSenderApi.class);
        ReflectionTestUtils.setField(service,"messageMapper",mapper);ReflectionTestUtils.setField(service,"webSocketSenderApi",sender);
        var ds=new DriverManagerDataSource("jdbc:h2:mem:message_commit;DB_CLOSE_DELAY=-1","sa","");
        var transaction=new TransactionTemplate(new DataSourceTransactionManager(ds));
        transaction.execute(status->{service.send(List.of(10L),"TEST","EXAM_PRACTICE",1L,"合成","消息");verifyNoInteractions(sender);status.setRollbackOnly();return null;});
        verifyNoInteractions(sender);
        transaction.execute(status->{service.send(List.of(10L),"TEST","EXAM_PRACTICE",1L,"合成","消息");verifyNoInteractions(sender);return null;});
        verify(sender,times(1)).sendObject(anyInt(),eq(10L),eq("education-mobile-message"),any());
        doThrow(new IllegalStateException("websocket unavailable")).when(sender).sendObject(anyInt(),anyLong(),anyString(),any());
        assertThatCode(()->transaction.execute(status->{service.send(List.of(10L),"TEST","EXAM_PRACTICE",1L,"合成","消息");return null;})).doesNotThrowAnyException();
        verify(mapper,times(3)).insert(any(cn.iocoder.yudao.module.education.dal.dataobject.EduMobileMessageDO.class));
    }
}
