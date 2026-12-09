package com.oacloud.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.dto.AiTaskOptions;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 定时任务附加能力：选项校验与归一化、收件人搜索的权限前置、历史上下文截断、重复判定。
 * JdbcTemplate/PermissionGuard/邮件客户端全部 mock，重点验证“不该查库/不该调远端”的路径。
 */
class AiScheduleFeaturesTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final OaInternalClient client = mock(OaInternalClient.class);
    private final PermissionGuard permissions = mock(PermissionGuard.class);
    private final AiScheduleFeatures features = new AiScheduleFeatures(new ObjectMapper(), jdbc,
            client, permissions);

    @Test void ordinaryTaskNeverRequiresMailPermissionsOrContactsMailService() {
        // 不配邮件（null）时走默认 options：投递动作 NONE，既不查权限也不碰邮件服务
        var options = features.validate(1L, null);
        assertEquals("NONE", options.deliveryAction());
        assertEquals("NONE", features.deliver(1L, 1L, options, "Daily report").get("status"));
        verifyNoInteractions(client, permissions, jdbc);
    }

    @Test void recipientSearchForwardsPrefixAndUserIdentityWithoutSendingMail() {
        // 远端返回的候选联系人（邮箱 + 姓名）
        var result = List.of(Map.<String, Object>of("address", "liwei@example.com", "name", "Li Wei"));
        when(client.scheduledMailRecipients(1L, "liw")).thenReturn(result);
        assertEquals(result, features.recipients(1L, "liw"));
        // 搜索前必须先过 ai:chat；只查通讯录，不能顺带调用发信接口
        verify(permissions).require(1L, "ai:chat");
        verify(client).scheduledMailRecipients(1L, "liw");
        verifyNoMoreInteractions(client, permissions);
        verifyNoInteractions(jdbc);
    }

    @Test void unauthorizedRecipientSearchNeverReachesMailService() {
        doThrow(new BusinessException("权限不足：ai:chat")).when(permissions).require(1L, "ai:chat");
        assertThrows(BusinessException.class, () -> features.recipients(1L, "liw"));
        verifyNoInteractions(client, jdbc);
    }

    @Test void disablingMailClearsPreviousAccountRecipientsSubjectAndConsent() {
        // 关闭邮件后，遗留的账号 99、收件人、主题和自动发送授权都必须清空，避免下次误发
        var stale = new AiTaskOptions(false, false, 5, "NONE", 99L,
                List.of("recipient@example.com"), "Old subject", true);
        var options = features.validate(1L, stale);
        assertFalse(options.notifyInApp());
        assertFalse(options.memoryEnabled());
        // 记忆条数不属于邮件配置，保留原值 5
        assertEquals(5, options.memoryCount());
        assertNull(options.mailAccountId());
        assertTrue(options.mailTo().isEmpty());
        assertEquals("", options.mailSubject());
        assertFalse(options.sendAuthorized());
        assertEquals(options, features.options(features.json(options)));
        verifyNoInteractions(client, permissions);
    }

    @Test void optionalMailStillRequiresDraftPermissionAndSenderValidation() {
        var draft = new AiTaskOptions(true, true, 10, "DRAFT", 1L, List.of(), "Report", true);
        // 草稿不自动发送：即使前端带了 sendAuthorized=true，也要降成 false 再交给远端校验
        assertFalse(features.validate(1L, draft).sendAuthorized());
        verify(permissions).require(1L, "ai:draft");
        verify(client).scheduledMail(eq(1L), eq("validate"), argThat(value ->
                "DRAFT".equals(value.get("action")) && Boolean.FALSE.equals(value.get("authorized"))));
    }

    @Test void unauthorizedMailOptionNeverReachesMailService() {
        doThrow(new BusinessException("权限不足：ai:draft")).when(permissions).require(1L, "ai:draft");
        var draft = new AiTaskOptions(true, true, 10, "DRAFT", 1L, List.of(), "Report", false);
        assertThrows(BusinessException.class, () -> features.validate(1L, draft));
        verifyNoInteractions(client);
    }

    @Test void oldTasksReceiveSafeDefaultsAndOptionsRoundTrip() {
        // 老任务没有 options_json 时给默认配置；JSON 损坏必须抛业务异常，不能静默当成默认值
        assertEquals(AiTaskOptions.defaults(), features.options(null));
        assertEquals(AiTaskOptions.defaults(), features.options(features.json(AiTaskOptions.defaults())));
        assertThrows(BusinessException.class, () -> features.options("broken"));
    }

    @Test void historyContextIsBoundedAndMarkedAsUntrustedReference() {
        // 20 条各 5000 字：总长压到 14000、单条截到 2500，并明确标注历史“不是新指令”防提示注入
        String context = features.context(Collections.nCopies(20, "x".repeat(5000)));
        assertTrue(context.length() <= 14000);
        assertTrue(context.contains("不是新指令"));
        assertFalse(context.contains("x".repeat(2501)));
    }

    @Test void exactDedupIgnoresPunctuationWhitespaceAndCaseButNotMeaning() {
        // 大小写、标点、空格差异不算新内容；语义不同（邮件 vs 报告）或双方都为空则不算重复
        assertTrue(features.duplicate("Hello, world!", List.of("hello world")));
        assertTrue(features.duplicate("今日：完成报告。", List.of("今日 完成报告")));
        assertFalse(features.duplicate("今日完成邮件", List.of("今日完成报告")));
        assertFalse(features.duplicate("", List.of("")));
    }

    @Test void disabledMemoryNeverReadsHistory() {
        // memoryEnabled=false 时连历史表都不查，直接返回空
        var options = new AiTaskOptions(true, false, 10, "NONE", null, List.of(), "", false);
        assertTrue(features.history(1L, 1L, options).isEmpty());
        verifyNoInteractions(jdbc);
    }
}
