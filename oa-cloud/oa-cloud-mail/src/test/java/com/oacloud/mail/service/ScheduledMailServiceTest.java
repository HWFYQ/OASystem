package com.oacloud.mail.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.mail.controller.ScheduledMailController.Request;
import com.oacloud.mail.entity.Content;
import com.oacloud.mail.entity.Inmaillist;
import com.oacloud.mail.entity.Mailnumber;
import com.oacloud.mail.entity.User;
import com.oacloud.mail.mapper.ContentMapper;
import com.oacloud.mail.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ScheduledMailServiceTest {
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private ScheduledMailService service;
    private MailnumberService accounts;
    private InmaillistService mails;
    private SmtpSendService smtp;
    private UserMapper users;
    private ContentMapper contents;
    private Mailnumber account;
    private PermissionGuard permissions;

    @BeforeEach void setup() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(ds);
        new ResourceDatabasePopulator(new FileSystemResource("../../database/20261031_ai_scheduled_tasks.sql"),
                new FileSystemResource("../../database/20261031_ai_schedule_extensions.sql")).execute(ds);
        jdbc.execute("CREATE TABLE aoa_user(user_id BIGINT PRIMARY KEY, user_name VARCHAR(50), user_realname VARCHAR(50), "
                + "company_email VARCHAR(255), personal_mail VARCHAR(255), password VARCHAR(255), "
                + "user_isoffice INT DEFAULT 1, account_status VARCHAR(20) DEFAULT 'ACTIVE', valid_from DATE, valid_until DATE)");
        jdbc.update("INSERT INTO aoa_user(user_id) VALUES (1),(2)");
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        permissions = mock(PermissionGuard.class);
        when(permissions.isAccountActive(anyLong())).thenReturn(true);
        accounts = mock(MailnumberService.class);
        mails = mock(InmaillistService.class);
        smtp = mock(SmtpSendService.class);
        users = mock(UserMapper.class);
        contents = mock(ContentMapper.class);
        account = new Mailnumber();
        account.setMailNumberId(1L);
        account.setMailUserId(1L);
        account.setMailNumberAccount("sender@example.com");
        account.setExternal(1);
        account.setSmtpHost("smtp.example.com");
        account.setSmtpPort(465);
        account.setMailNumberPwd("test-only");
        when(accounts.findAccountById(1L, 1L)).thenReturn(Optional.of(account));
        when(smtp.isValidEmail(anyString())).thenAnswer(i -> ((String) i.getArgument(0)).matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"));
        when(mails.sendMail(any(), anyMap())).thenReturn(10L);
        when(users.selectList(any())).thenReturn(List.of());
        service = new ScheduledMailService(jdbc, permissions, accounts, mails, smtp, users, contents, new ObjectMapper());
    }

    private Request request(String action, boolean consent) {
        return new Request(1L, action, "Report", List.of("recipient@example.com"), consent, "ai-scheduled-run-1", "<script>alert(1)</script>\nReport");
    }

    private Map<String, Object> deliver(Request request) {
        return tx.execute(status -> service.deliver(1L, request));
    }

    @Test void assistantActionKeysAreAcceptedAndDraftCreationIsIdempotent() {
        String key = "ai-chat-action-" + UUID.randomUUID();
        var request = new Request(1L, "DRAFT", "Report", List.of("recipient@example.com"), false, key, "Report text");
        assertEquals("DRAFT", deliver(request).get("status"));
        assertEquals("DRAFT", deliver(request).get("status"));
        assertEquals("DRAFT", service.status(1L, key).get("status"));
        verify(mails, times(1)).sendMail(any(), anyMap());
        verify(smtp, never()).sendAsync(any(), any(), anyList(), anyString(), anyString());
    }

    @Test void accountsUseExistingAiCapabilitiesNotMailMenuCode() {
        when(accounts.getAccountsByUser(1L)).thenReturn(List.of(Map.of("mailNumberId", 1L)));
        assertEquals(1L, service.accounts(1L).get(0).get("id"));
        verify(permissions).require(1L, "ai:chat");
        verify(permissions).require(1L, "ai:draft");
        verify(permissions).isAccountActive(1L);
        verifyNoMoreInteractions(permissions);
        verifyNoInteractions(mails);
    }

    @Test void missingDraftPermissionStillBlocksAllScheduledMailEndpoints() {
        doThrow(new BusinessException("权限不足：ai:draft")).when(permissions).require(1L, "ai:draft");
        assertThrows(BusinessException.class, () -> service.accounts(1L));
        assertThrows(BusinessException.class, () -> service.recipients(1L, "liw"));
        assertThrows(BusinessException.class, () -> service.validate(1L, request("DRAFT", false)));
        assertThrows(BusinessException.class, () -> deliver(request("DRAFT", false)));
        assertThrows(BusinessException.class, () -> service.status(1L, "ai-scheduled-run-1"));
        verifyNoInteractions(accounts, mails, smtp, contents);
    }

    @Test void missingChatPermissionStillBlocksAccountAccess() {
        doThrow(new BusinessException("权限不足：ai:chat")).when(permissions).require(1L, "ai:chat");
        assertThrows(BusinessException.class, () -> service.accounts(1L));
        assertThrows(BusinessException.class, () -> service.recipients(1L, "liw"));
        verifyNoInteractions(accounts, mails, smtp);
    }

    @Test void inactiveAccountCannotLoadAccountsValidateSendOrReadReceipt() {
        when(permissions.isAccountActive(1L)).thenReturn(false);
        assertThrows(BusinessException.class, () -> service.accounts(1L));
        assertThrows(BusinessException.class, () -> service.recipients(1L, "liw"));
        assertThrows(BusinessException.class, () -> service.validate(1L, request("SEND", true)));
        assertThrows(BusinessException.class, () -> deliver(request("SEND", true)));
        assertThrows(BusinessException.class, () -> service.status(1L, "ai-scheduled-run-1"));
        verifyNoInteractions(accounts, mails, smtp, contents);
    }

    private void contact(long id, String name, String address) {
        jdbc.update("INSERT INTO aoa_user(user_id,user_name,user_realname,company_email) VALUES (?,?,?,?)", id, "user" + id, name, address);
    }

    @Test void recipientsMatchEmailPrefixCaseInsensitivelyAndOnlyExposeDirectoryFields() {
        contact(3, "Li Wei", " liwei@example.com ");
        contact(4, "Li Wen", "LIWEN@example.com");
        contact(5, "Not a prefix", "otherliw@example.com");
        contact(6, "liw name only", "other@example.com");
        jdbc.update("UPDATE aoa_user SET personal_mail='liw-private@example.com',password='secret' WHERE user_id=6");
        var result = service.recipients(1L, " LIW ");
        assertEquals(List.of("liwei@example.com", "liwen@example.com"), result.stream().map(row -> row.get("address")).toList());
        assertEquals("Li Wei", result.get(0).get("name"));
        assertEquals(java.util.Set.of("address", "name"), result.get(0).keySet());
        verify(permissions).require(1L, "ai:chat");
        verify(permissions).require(1L, "ai:draft");
        verify(permissions).isAccountActive(1L);
        verifyNoMoreInteractions(permissions);
        verifyNoInteractions(accounts, mails, smtp, users, contents);
    }

    @Test void recipientsTreatWildcardsAndSqlSyntaxAsLiteralPrefixCharacters() {
        contact(3, "Underscore", "li_w@example.com");
        contact(4, "Percent", "li%w@example.com");
        contact(5, "Bang", "li!w@example.com");
        contact(6, "Plain", "liwei@example.com");
        assertEquals("li_w@example.com", service.recipients(1L, "li_").get(0).get("address"));
        assertEquals(1, service.recipients(1L, "li_").size());
        assertEquals("li%w@example.com", service.recipients(1L, "li%").get(0).get("address"));
        assertEquals(1, service.recipients(1L, "li%").size());
        assertEquals("li!w@example.com", service.recipients(1L, "li!").get(0).get("address"));
        assertTrue(service.recipients(1L, "%' OR 1=1 --").isEmpty());
    }

    @Test void recipientSuggestionsExcludeInactiveExpiredFutureAndEmptyDirectoryEntries() {
        for (int i = 3; i <= 11; i++) contact(i, "User " + i, "liw" + i + "@example.com");
        jdbc.update("UPDATE aoa_user SET user_isoffice=0 WHERE user_id=4");
        jdbc.update("UPDATE aoa_user SET account_status='DISABLED' WHERE user_id=5");
        jdbc.update("UPDATE aoa_user SET valid_from=DATEADD('DAY',1,CURRENT_DATE) WHERE user_id=6");
        jdbc.update("UPDATE aoa_user SET valid_until=DATEADD('DAY',-1,CURRENT_DATE) WHERE user_id=7");
        jdbc.update("UPDATE aoa_user SET valid_from=CURRENT_DATE,valid_until=CURRENT_DATE WHERE user_id=8");
        jdbc.update("UPDATE aoa_user SET company_email=' ' WHERE user_id=9");
        jdbc.update("UPDATE aoa_user SET company_email=NULL WHERE user_id=10");
        jdbc.update("UPDATE aoa_user SET account_status=NULL WHERE user_id=11");
        var result = service.recipients(1L, "liw");
        assertEquals(List.of("liw3@example.com", "liw8@example.com"), result.stream().map(row -> row.get("address")).toList());
    }

    @Test void suggestionsAreDistinctOrderedAndBoundedWithUsernameFallback() {
        for (int i = 100; i < 160; i++) contact(i, "User " + i, "liw" + i + "@example.com");
        contact(160, null, "LIW100@example.com");
        contact(161, " ", "liw000@example.com");
        var result = service.recipients(1L, "liw");
        assertEquals(50, result.size());
        assertEquals("liw000@example.com", result.get(0).get("address"));
        assertEquals("user161", result.get(0).get("name"));
        assertEquals("liw148@example.com", result.get(49).get("address"));
        assertEquals(1, result.stream().filter(row -> "liw100@example.com".equals(row.get("address"))).count());
    }

    @Test void blankPrefixDoesNotEnumerateDirectoryAndInvalidPrefixesAreRejected() {
        contact(3, "Li Wei", "liwei@example.com");
        assertTrue(service.recipients(1L, "").isEmpty());
        assertTrue(service.recipients(1L, "  ").isEmpty());
        assertTrue(service.recipients(1L, null).isEmpty());
        assertThrows(BusinessException.class, () -> service.recipients(1L, "x".repeat(255)));
        assertThrows(BusinessException.class, () -> service.recipients(1L, "li\nw"));
        verifyNoInteractions(accounts, mails, smtp, contents);
    }

    @Test void draftPersistsEscapedBodyWithoutSendingOrCreatingRecipientRelations() {
        assertEquals("DRAFT", deliver(request("DRAFT", false)).get("status"));
        var saved = ArgumentCaptor.forClass(Inmaillist.class);
        verify(mails).sendMail(saved.capture(), eq(Map.of()));
        assertEquals("DRAFT", saved.getValue().getStatusKey());
        assertEquals("sender@example.com", saved.getValue().getFromEmail());
        assertTrue(saved.getValue().getInMailContent().contains("&lt;script&gt;"));
        assertTrue(saved.getValue().getInMailContent().contains("<br>"));
        verify(smtp, never()).sendScheduledAsync(anyLong(), any(), anyList(), anyString(), anyString());
    }

    @Test void sendWithoutExplicitConsentCannotCreateMail() {
        assertThrows(BusinessException.class, () -> deliver(request("SEND", false)));
        verifyNoInteractions(mails);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM aoa_mail_scheduled_delivery", Integer.class));
    }

    @Test void otherUsersCannotUseSenderAccountOrReadReceipt() {
        assertThrows(BusinessException.class, () -> tx.execute(status -> service.deliver(2L, request("DRAFT", false))));
        deliver(request("DRAFT", false));
        assertEquals("NOT_FOUND", service.status(2L, "ai-scheduled-run-1").get("status"));
    }

    @Test void externalSmtpStartsOnlyAfterCommitAndNeverOnRollback() {
        tx.execute(status -> {
            assertEquals("PENDING", service.deliver(1L, request("SEND", true)).get("status"));
            verify(smtp, never()).sendScheduledAsync(anyLong(), any(), anyList(), anyString(), anyString());
            status.setRollbackOnly();
            return null;
        });
        verify(smtp, never()).sendScheduledAsync(anyLong(), any(), anyList(), anyString(), anyString());
        deliver(request("SEND", true));
        verify(smtp).sendScheduledAsync(eq(10L), same(account), eq(List.of("recipient@example.com")), eq("Report"), anyString());
    }

    @Test void repeatedRequestReturnsReceiptWithoutSendingAgain() {
        var first = deliver(request("SEND", true));
        assertEquals(first, deliver(request("SEND", true)));
        verify(mails, times(1)).sendMail(any(), anyMap());
        verify(smtp, times(1)).sendScheduledAsync(anyLong(), any(), anyList(), anyString(), anyString());
    }

    @Test void sameKeyCannotChangeBodyRecipientsOrAuthorization() {
        deliver(request("SEND", true));
        var changed = new Request(1L, "SEND", "Report", List.of("another@example.com"), true, "ai-scheduled-run-1", "Changed");
        assertThrows(BusinessException.class, () -> deliver(changed));
        assertThrows(BusinessException.class, () -> deliver(request("SEND", false)));
        verify(mails, times(1)).sendMail(any(), anyMap());
    }

    @Test void missingSmtpConfigurationBlocksExternalSendButAllowsDraft() {
        account.setMailNumberPwd("");
        assertThrows(BusinessException.class, () -> deliver(request("SEND", true)));
        assertEquals("DRAFT", deliver(request("DRAFT", false)).get("status"));
    }

    @Test void internalSendUsesRecipientRelationWithoutSmtp() {
        var user = new User();
        user.setUserId(2L);
        when(users.selectList(any())).thenReturn(List.of(user));
        assertEquals("SENT", deliver(request("SEND", true)).get("status"));
        verify(mails).sendMail(any(), eq(Map.of(2L, "recipient@example.com")));
        verify(smtp, never()).sendScheduledAsync(anyLong(), any(), anyList(), anyString(), anyString());
    }

    @Test void headerInjectionAndAmbiguousInternalAddressAreRejected() {
        var injected = new Request(1L, "SEND", "Report\r\nBcc: hidden@example.com", List.of("recipient@example.com"), true, "ai-scheduled-run-1", "Report");
        assertThrows(BusinessException.class, () -> deliver(injected));
        when(users.selectList(any())).thenReturn(List.of(new User(), new User()));
        assertThrows(BusinessException.class, () -> deliver(request("SEND", true)));
        verifyNoInteractions(mails);
    }

    private void receipt(int success, int failed) {
        var content = new Content();
        content.setExtra(Map.of("externalSent", Map.of("success", success, "failed", failed)));
        when(contents.selectById(10L)).thenReturn(content);
    }

    @Test void successfulSmtpReceiptBecomesSent() {
        deliver(request("SEND", true));
        receipt(1, 0);
        assertEquals("SENT", service.status(1L, "ai-scheduled-run-1").get("status"));
    }

    @Test void partialReceiptRemainsPartialAndDoesNotRetry() {
        deliver(request("SEND", true));
        receipt(1, 1);
        assertEquals("PARTIAL", service.status(1L, "ai-scheduled-run-1").get("status"));
        assertEquals("PARTIAL", deliver(request("SEND", true)).get("status"));
        verify(smtp, times(1)).sendScheduledAsync(anyLong(), any(), anyList(), anyString(), anyString());
    }

    @Test void failedOrEmptyReceiptIsUnknownNotSuccessful() {
        deliver(request("SEND", true));
        receipt(0, 0);
        assertEquals("UNKNOWN", service.status(1L, "ai-scheduled-run-1").get("status"));
    }

    @Test void missingReceiptTimesOutWithoutReplayingSend() {
        deliver(request("SEND", true));
        jdbc.update("UPDATE aoa_mail_scheduled_delivery SET create_time=DATEADD('MINUTE',-21,NOW())");
        assertEquals("UNKNOWN", service.status(1L, "ai-scheduled-run-1").get("status"));
        assertEquals("UNKNOWN", deliver(request("SEND", true)).get("status"));
        verify(smtp, times(1)).sendScheduledAsync(anyLong(), any(), anyList(), anyString(), anyString());
    }
}
