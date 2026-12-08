package cn.iocoder.yudao.module.ai.service.education.action;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.mybatis.core.handler.DefaultDBFieldHandler;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.framework.tenant.config.TenantProperties;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.db.TenantDatabaseInterceptor;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2SessionFinishReqVO;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatConversationMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatMessageMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.education.AiEducationAgentActionMapper;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2SessionService;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduAssessmentService;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import org.apache.ibatis.mapping.Environment;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Run against a disposable MySQL schema initialized with the production draft and chat tables. */
@EnabledIfEnvironmentVariable(
        named = "EDU_AGENT_APPROVAL_MYSQL_URL",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/education_approval_test(\\?.*)?")
class EducationAgentApprovalMysqlTest {

    @Test
    void recoveryAndNormalFinishCannotOverwriteAnAlreadySavedAnswer() throws Exception {
        var ds = new DriverManagerDataSource(System.getenv("EDU_AGENT_APPROVAL_MYSQL_URL"), "root", "");
        var jdbc = new JdbcTemplate(ds);
        jdbc.update("""
                INSERT INTO ai_chat_conversation (id, user_id, title, model_id, model, tenant_id)
                VALUES (64, 71, 'Finished answer recovery fixture', 1, 'fixture', 1)
                """);
        jdbc.update("""
                INSERT INTO ai_chat_message (id, conversation_id, type, user_id, model_id, model, tenant_id, content)
                VALUES (84, 64, 'assistant', 71, 1, 'fixture', 1, ''),
                       (85, 64, 'assistant', 71, 1, 'fixture', 1, '用户停止时保存的片段')
                """);
        var template = sessionTemplate(ds);
        var target = new EducationAgentV2SessionService();
        ReflectionTestUtils.setField(target, "messageMapper", template.getMapper(AiChatMessageMapper.class));
        ReflectionTestUtils.setField(target, "conversationMapper", template.getMapper(AiChatConversationMapper.class));
        var service = transactionProxy(ds, target);
        var original = new EducationAgentV2SessionFinishReqVO().setConversationId(64L).setAssistantMessageId(84L)
                .setContent("核验后的最终回复").setSegmentIds(java.util.List.of(17L))
                .setQuestionContext("{\"generated\":{\"questions\":[{\"stem\":\"3+4=?\",\"answer\":\"7\"}]}}");
        var ready = new CountDownLatch(2);
        java.util.concurrent.Callable<Boolean> recover = () -> {
            TenantContextHolder.setTenantId(1L);
            try {
                ready.countDown();
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                return service.recoverResult(original, 71L);
            } finally {
                TenantContextHolder.clear();
            }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(recover);
            var second = pool.submit(recover);
            assertThat(first.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(10, TimeUnit.SECONDS)).isTrue();
        }
        TenantContextHolder.setTenantId(1L);
        try {
            var other = new EducationAgentV2SessionFinishReqVO().setConversationId(64L).setAssistantMessageId(84L)
                    .setContent("另一份回复");
            assertThat(service.finish(other, 71L)).isFalse();
            assertThat(service.finish(other.setContent(original.getContent()), 71L)).isFalse();
            assertThat(service.recoverResult(other.setAssistantMessageId(85L), 71L)).isFalse();
            assertThatThrownBy(() -> service.recoverResult(original, 72L)).isInstanceOf(ServiceException.class);
            TenantContextHolder.setTenantId(2L);
            assertThatThrownBy(() -> service.recoverResult(original, 71L)).isInstanceOf(ServiceException.class);
            assertThat(jdbc.queryForList("SELECT content FROM ai_chat_message WHERE id IN (84, 85) ORDER BY id", String.class))
                    .containsExactly("核验后的最终回复", "用户停止时保存的片段");
            assertThat(jdbc.queryForObject("SELECT question_context FROM ai_chat_message WHERE id = 84", String.class))
                    .isEqualTo(original.getQuestionContext());
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Test
    void concurrentProposalRetriesReuseOneDraftAndRollBackFailedCreation() throws Exception {
        var ds = new DriverManagerDataSource(System.getenv("EDU_AGENT_APPROVAL_MYSQL_URL"), "root", "");
        var jdbc = new JdbcTemplate(ds);
        jdbc.update("""
                INSERT INTO ai_chat_conversation (id, user_id, title, model_id, model, tenant_id)
                VALUES (63, 71, 'Proposal retry fixture', 1, 'fixture', 1)
                """);
        jdbc.update("""
                INSERT INTO ai_chat_message (id, conversation_id, type, user_id, model_id, model, tenant_id)
                VALUES (83, 63, 'assistant', 71, 1, 'fixture', 1)
                """);
        var assessments = mock(EduAssessmentService.class);
        var service = transactionalService(ds, assessments);
        var request = JsonUtils.parseObject("""
                {"examId":20,"scores":[{"studentId":30,"score":88,"fullScore":100,"scoreStatus":0}]}
                """, EducationScoreBatchDraftRequest.class);
        String fingerprint = "a".repeat(64);
        var ready = new CountDownLatch(2);
        java.util.concurrent.Callable<Long> submit = () -> {
            TenantContextHolder.setTenantId(1L);
            try {
                ready.countDown();
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                return service.createOrReuseProposal(63L, 83L, 71L, fingerprint,
                        () -> service.createScoreBatchDraft(request, 63L, 83L, 71L)).getId();
            } finally {
                TenantContextHolder.clear();
            }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(submit);
            var second = pool.submit(submit);
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(second.get(10, TimeUnit.SECONDS));
        }
        verify(assessments).validateScoreBatchDraft(any());
        TenantContextHolder.setTenantId(1L);
        try {
            assertThatThrownBy(() -> service.createOrReuseProposal(63L, 83L, 71L, "b".repeat(64), () -> {
                service.createScoreBatchDraft(request, 63L, 83L, 71L);
                throw new IllegalStateException("synthetic interruption");
            })).hasMessage("synthetic interruption");
            assertThat(service.getActionList(63L, 71L, 83L)).hasSize(1);
            assertThatThrownBy(() -> service.createOrReuseProposal(63L, 83L, 72L, fingerprint,
                    () -> { throw new AssertionError("wrong owner must not create a draft"); }))
                    .isInstanceOf(ServiceException.class);
            TenantContextHolder.setTenantId(2L);
            assertThatThrownBy(() -> service.createOrReuseProposal(63L, 83L, 71L, fingerprint,
                    () -> { throw new AssertionError("wrong tenant must not create a draft"); }))
                    .isInstanceOf(ServiceException.class);
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Test
    void rollbackAndConcurrentRetryPreserveOneResultAndTenantScope() throws Exception {
        var ds = new DriverManagerDataSource(System.getenv("EDU_AGENT_APPROVAL_MYSQL_URL"), "root", "");
        var jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE approval_test_writes (id BIGINT NOT NULL) ENGINE=InnoDB");
        jdbc.update("""
                INSERT INTO ai_education_agent_action
                  (id, tenant_id, user_id, conversation_id, message_id, action_type,
                   action_status, expires_at, payload)
                VALUES (901, 1, 71, 61, 81, 'BATCH_SAVE_SCORE', 0,
                        DATE_ADD(NOW(), INTERVAL 5 MINUTE), ?)
                """, """
                {"examId":20,"scores":[{"studentId":30,"score":88,"fullScore":100,"scoreStatus":0}]}
                """);

        var assessments = mock(EduAssessmentService.class);
        var failFirst = new AtomicBoolean(true);
        doAnswer(invocation -> {
            jdbc.update("INSERT INTO approval_test_writes VALUES (901)");
            if (failFirst.getAndSet(false)) {
                throw new ServiceException(403, "synthetic permission change");
            }
            return null;
        }).when(assessments).saveScoreBatch(any());
        var service = transactionalService(ds, assessments);
        TenantContextHolder.setTenantId(1L);
        try {
            var start = service.beginApproval(901L, 61L, 71L);
            UUID approvalId = UUID.fromString(start.approvalId());
            assertThatThrownBy(() -> service.decideApproval(approvalId, 71L, true, null))
                    .isInstanceOf(ServiceException.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM approval_test_writes", Integer.class))
                    .isZero();
            assertThat(service.beginApproval(901L, 61L, 71L)).isEqualTo(start);

            var ready = new CountDownLatch(2);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var first = pool.submit(() -> approve(service, approvalId, ready));
                var second = pool.submit(() -> approve(service, approvalId, ready));
                var result = first.get(10, TimeUnit.SECONDS);
                assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(result);
                assertThat(result.status()).isEqualTo("CONFIRMED");
                assertThat(result.resultId()).isEqualTo(1L);
                assertThat(service.beginApproval(901L, 61L, 71L)).isEqualTo(result);
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM approval_test_writes", Integer.class))
                    .isEqualTo(1);
            assertThatThrownBy(() -> service.decideApproval(approvalId, 72L, true, null))
                    .isInstanceOf(ServiceException.class).hasMessageContaining("不存在");
            TenantContextHolder.setTenantId(2L);
            assertThatThrownBy(() -> service.decideApproval(approvalId, 71L, true, null))
                    .isInstanceOf(ServiceException.class).hasMessageContaining("不存在");
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Test
    void concurrentApprovalsFromOneTurnPublishOneOwnedResult() throws Exception {
        var ds = new DriverManagerDataSource(System.getenv("EDU_AGENT_APPROVAL_MYSQL_URL"), "root", "");
        var jdbc = new JdbcTemplate(ds);
        jdbc.update("""
                INSERT INTO ai_chat_conversation (id, user_id, title, model_id, model, tenant_id)
                VALUES (62, 71, 'Approval continuation', 1, 'fixture', 1)
                """);
        jdbc.update("""
                INSERT INTO ai_chat_message (id, conversation_id, type, user_id, model_id, model, tenant_id)
                VALUES (82, 62, 'assistant', 71, 1, 'fixture', 1)
                """);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID pending = UUID.randomUUID();
        for (UUID approval : new UUID[]{first, second, pending}) {
            jdbc.update("""
                    INSERT INTO ai_education_agent_action
                        (tenant_id, user_id, conversation_id, message_id, action_type,
                         action_status, expires_at, payload, approval_id)
                    VALUES (1, 71, 62, 82, 'BATCH_SAVE_SCORE', ?, DATE_ADD(NOW(), INTERVAL 5 MINUTE), '{}', ?)
                    """, approval.equals(pending) ? 0 : 2, approval.toString());
        }
        var template = sessionTemplate(ds);
        var actionService = new EducationAgentActionService();
        ReflectionTestUtils.setField(actionService, "actionMapper",
                template.getMapper(AiEducationAgentActionMapper.class));
        var sessionService = new EducationAgentV2SessionService();
        ReflectionTestUtils.setField(sessionService, "actionService", actionService);
        ReflectionTestUtils.setField(sessionService, "messageMapper",
                template.getMapper(AiChatMessageMapper.class));
        ReflectionTestUtils.setField(sessionService, "conversationMapper",
                template.getMapper(AiChatConversationMapper.class));
        var service = transactionProxy(ds, sessionService);
        TenantContextHolder.setTenantId(1L);
        try {
            assertThat(service.getContinuationResult(first, 71L)).isNull();
            assertThat(actionService.getRecoverySourceIds(62L, 71L, 0L)).containsExactly(82L);
            assertThat(actionService.getRecoverySourceIds(62L, 71L, 82L)).isEmpty();
            assertThat(actionService.getRecoverySourceIds(62L, 72L, 0L)).isEmpty();
            assertThat(actionService.getActionList(62L, 71L, 82L))
                    .extracting(item -> item.getApprovalId())
                    .containsExactlyInAnyOrder(first.toString(), second.toString(), pending.toString());
            assertThat(actionService.getActionList(62L, 71L, 83L)).isEmpty();
            assertThatThrownBy(() -> service.saveContinuationResult(pending, 71L, "premature"))
                    .isInstanceOf(ServiceException.class);
            var ready = new CountDownLatch(2);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var a = pool.submit(() -> publish(service, first, ready));
                var b = pool.submit(() -> publish(service, second, ready));
                var result = a.get(10, TimeUnit.SECONDS);
                assertThat(b.get(10, TimeUnit.SECONDS)).isEqualTo(result);
                assertThat(service.getContinuationResult(second, 71L)).isEqualTo(result);
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_chat_message WHERE reply_id = 82",
                    Integer.class)).isEqualTo(1);
            assertThat(actionService.getRecoverySourceIds(62L, 71L, 0L)).isEmpty();
            assertThatThrownBy(() -> service.getContinuationResult(first, 72L))
                    .isInstanceOf(ServiceException.class).hasMessageContaining("不存在");
            TenantContextHolder.setTenantId(2L);
            assertThat(actionService.getRecoverySourceIds(62L, 71L, 0L)).isEmpty();
            assertThatThrownBy(() -> service.getContinuationResult(first, 71L))
                    .isInstanceOf(ServiceException.class).hasMessageContaining("不存在");
        } finally {
            TenantContextHolder.clear();
        }
    }

    private static EducationAgentV2SessionService.ContinuationResult publish(
            EducationAgentV2SessionService service, UUID approval, CountDownLatch ready)
            throws InterruptedException {
        TenantContextHolder.setTenantId(1L);
        try {
            ready.countDown();
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            return service.saveContinuationResult(approval, 71L, "审批后续分析");
        } finally {
            TenantContextHolder.clear();
        }
    }

    private static EducationAgentActionService.ApprovalReceipt approve(
            EducationAgentActionService service, UUID approvalId, CountDownLatch ready)
            throws InterruptedException {
        TenantContextHolder.setTenantId(1L);
        try {
            ready.countDown();
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            return service.decideApproval(approvalId, 71L, true, null);
        } finally {
            TenantContextHolder.clear();
        }
    }

    private static EducationAgentActionService transactionalService(
            DriverManagerDataSource ds, EduAssessmentService assessments) throws Exception {
        var template = sessionTemplate(ds);
        var permissions = mock(SecurityFrameworkService.class);
        when(permissions.hasAnyPermissions("edu:exam:score:create", "edu:exam:score:update"))
                .thenReturn(true);
        var target = new EducationAgentActionService();
        var scopes = mock(EduDataScopeService.class);
        when(scopes.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(true));
        ReflectionTestUtils.setField(target, "actionMapper", template.getMapper(AiEducationAgentActionMapper.class));
        ReflectionTestUtils.setField(target, "messageMapper", template.getMapper(AiChatMessageMapper.class));
        ReflectionTestUtils.setField(target, "securityFrameworkService", permissions);
        ReflectionTestUtils.setField(target, "assessmentService", assessments);
        ReflectionTestUtils.setField(target, "validator", mock(Validator.class));
        ReflectionTestUtils.setField(target, "dataScopeService", scopes);
        return transactionProxy(ds, target);
    }

    private static SqlSessionTemplate sessionTemplate(DriverManagerDataSource ds) {
        var configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        GlobalConfigUtils.getGlobalConfig(configuration)
                .setMetaObjectHandler(new DefaultDBFieldHandler());
        configuration.addMapper(AiEducationAgentActionMapper.class);
        configuration.addMapper(AiChatConversationMapper.class);
        configuration.addMapper(AiChatMessageMapper.class);
        var interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new TenantLineInnerInterceptor(
                new TenantDatabaseInterceptor(new TenantProperties())));
        configuration.setEnvironment(new Environment("approval-test", new SpringManagedTransactionFactory(), ds));
        configuration.addInterceptor(interceptor);
        var factory = new MybatisSqlSessionFactoryBuilder().build(configuration);
        return new SqlSessionTemplate(factory);
    }

    @SuppressWarnings("unchecked")
    private static <T> T transactionProxy(DriverManagerDataSource ds, T target) {
        var proxy = new ProxyFactory(target);
        proxy.addAdvice(new TransactionInterceptor(
                new DataSourceTransactionManager(ds), new AnnotationTransactionAttributeSource()));
        return (T) proxy.getProxy();
    }
}
