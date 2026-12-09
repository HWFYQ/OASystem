package com.oacloud.ai.service;

import com.oacloud.ai.dto.AiScheduledTaskRequest;
import com.oacloud.ai.dto.AiTaskOptions;
import com.oacloud.ai.client.OaInternalClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import org.junit.jupiter.api.*;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 定时任务回归：归属隔离、手动/到期执行只跑一次、执行中禁止编辑删除、失败与重启中断释放任务、
 * 邮件投递按回执对账不重发、完成通知只给本人。真实线程池 + 内存 H2，异步结果用 await 等待。
 */
@Timeout(10)
class AiScheduledTaskServiceTest {
    private JdbcTemplate jdbc;
    private AiScheduledTaskService service;
    private AiAssistantService assistant;
    private PermissionGuard permissions;
    private ThreadPoolTaskExecutor executor;
    private OaInternalClient client;
    private AiTaskNotificationService notifications;
    private AiScheduleFeatures features;
    private AiArtifactService artifacts;

    @BeforeEach void setup() {
        // 每个用例独立 H2 内存库；两张迁移脚本分别建任务表和扩展字段（options/回执等）
        var dataSource = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(dataSource);
        new ResourceDatabasePopulator(new FileSystemResource("../../database/20261031_ai_scheduled_tasks.sql")).execute(dataSource);
        new ResourceDatabasePopulator(new FileSystemResource("../../database/20261031_ai_schedule_extensions.sql")).execute(dataSource);
        // 发件人落款替换要联查 user/dept/position，先把这三张表造好
        jdbc.execute("CREATE TABLE aoa_user(user_id BIGINT PRIMARY KEY, user_realname VARCHAR(50), dept_id BIGINT, position_id BIGINT)");
        jdbc.update("INSERT INTO aoa_user(user_id,user_realname,dept_id,position_id) VALUES (1,'测试发件人',1,1),(2,'其他人',2,2)");
        jdbc.execute("CREATE TABLE aoa_dept(dept_id BIGINT PRIMARY KEY, dept_name VARCHAR(50))");
        jdbc.update("INSERT INTO aoa_dept VALUES (1,'研发部'),(2,'人事部')");
        jdbc.execute("CREATE TABLE aoa_position(position_id BIGINT PRIMARY KEY, name VARCHAR(50))");
        jdbc.update("INSERT INTO aoa_position VALUES (1,'项目经理'),(2,'人事专员')");
        permissions = mock(PermissionGuard.class);
        when(permissions.isAccountActive(anyLong())).thenReturn(true);
        assistant = mock(AiAssistantService.class);
        // 模型固定返回，42 是要写进执行记录、用于串联会话的会话号
        when(assistant.scheduledChat(anyLong(), anyString(), anyString(), anyString())).thenReturn(Map.of("content", "test result", "conversationId", 42L));
        client = mock(OaInternalClient.class);
        // 默认投递返回 DRAFT（只建草稿），需要真正发送的用例会覆盖成 PENDING/SENT
        when(client.scheduledMail(eq(1L), eq("deliver"), anyMap())).thenReturn(Map.of("status", "DRAFT", "mailId", 10L));
        when(client.scheduledMailStatus(anyLong(), anyString())).thenReturn(Map.of("status", "PENDING"));
        // 产物服务 mock 掉，避免真的渲染 PPT，只验证定时任务是否调用并保存文件提示
        artifacts = mock(AiArtifactService.class);
        when(artifacts.createForSchedule(eq(1L), anyLong(), anyString(), anyList()))
                .thenReturn(Map.of("artifactId", "art-1", "fileName", "定时汇报PPT.pptx"));
        features = new AiScheduleFeatures(new ObjectMapper(), jdbc, client, permissions);
        notifications = new AiTaskNotificationService(jdbc, permissions);
        // 队列容量 0：提交即交给工作线程，配合 CountDownLatch 能稳定卡住“执行中”状态
        executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(0);
        executor.initialize();
        service = new AiScheduledTaskService(jdbc, permissions, assistant, new DataSourceTransactionManager(dataSource),
                executor, features, notifications, artifacts, new AiPptOutlineService());
    }

    @AfterEach void shutdown() { executor.shutdown(); }

    /** 默认用 CHAT 模式构造请求（多数用例只关心频率与启停，不关心模式） */
    private AiScheduledTaskRequest request(String frequency, boolean enabled) {
        return request(frequency, enabled, "CHAT");
    }

    /** 构造一条完整请求：标题+提示词+模式+频率+执行时刻+星期几+首次执行时间+启停 */
    private AiScheduledTaskRequest request(String frequency, boolean enabled, String mode) {
        // 固定每天 09:00；runAt 放到明天，避免保存后立即到期被 scan 抢先执行
        return new AiScheduledTaskRequest("Test", "Summarize my office tasks", mode,
                frequency, "09:00", 1, LocalDateTime.now().plusDays(1), enabled);
    }

    /** 落库建一条任务并返回新任务ID（save 的第二个参数传 null 表示新增） */
    private long create(String frequency, boolean enabled) {
        return ((Number) service.save(1L, null, request(frequency, enabled)).get("taskId")).longValue();
    }

    /** 轮询等任务跑到终态（最多 5 秒）：任务是在线程池里异步执行的，断言前必须先等它结束 */
    private void waitFinished(long id) {
        await().atMost(5, TimeUnit.SECONDS).until(() ->
                service.list(1L).stream().anyMatch(t -> ((Number) t.get("taskId")).longValue() == id
                        && t.get("lastStatus") != null && !"RUNNING".equals(t.get("lastStatus"))));
    }

    @Test void otherUsersCannotReadModifyRunOrDeleteTasks() {
        long id = create("DAILY", false);
        assertTrue(service.list(2L).isEmpty());
        assertThrows(BusinessException.class, () -> service.runs(2L, id, 1));
        assertThrows(BusinessException.class, () -> service.save(2L, id, request("DAILY", true)));
        assertThrows(BusinessException.class, () -> service.setEnabled(2L, id, true));
        assertThrows(BusinessException.class, () -> service.runNow(2L, id));
        assertThrows(BusinessException.class, () -> service.delete(2L, id));
    }

    @Test void manualRunKeepsScheduleAndPersistsResultAndConversation() {
        long id = create("DAILY", true);
        Object next = service.list(1L).get(0).get("nextRunTime");
        service.runNow(1L, id);
        waitFinished(id);
        Map<String, Object> task = service.list(1L).get(0);
        // 手动执行不能改动原有排期，下次执行时间应与执行前一致
        assertEquals(next, task.get("nextRunTime"));
        assertEquals("SUCCESS", task.get("lastStatus"));
        assertEquals(1, ((Number) task.get("runCount")).intValue());
        var run = jdbc.queryForMap("SELECT * FROM aoa_ai_scheduled_run WHERE task_id=?", id);
        // 执行记录要区分手动触发，并保存模型结果与会话号方便回看
        assertEquals("MANUAL", run.get("trigger_type"));
        assertEquals("test result", run.get("result"));
        assertEquals(42L, ((Number) run.get("conversation_id")).longValue());
    }

    @Test void reportPptModeGeneratesArtifactAndStoresReadableResult() {
        // REPORT_PPT 模式下模型直接吐 JSON 大纲；落库结果应换成“文件编号 + 文件名”，不保留原始 JSON
        when(assistant.scheduledChat(anyLong(), eq("REPORT_PPT"), anyString(), anyString()))
                .thenReturn(Map.of("content", "{\"slides\":[{\"title\":\"周报\",\"bullets\":[\"完成三项\"]}]}",
                        "conversationId", 42L));
        long id = ((Number) service.save(1L, null, request("DAILY", true, "REPORT_PPT")).get("taskId")).longValue();
        service.runNow(1L, id);
        waitFinished(id);

        verify(artifacts).createForSchedule(eq(1L), anyLong(), anyString(), anyList());
        Map<String, Object> task = service.list(1L).get(0);
        assertEquals("SUCCESS", task.get("lastStatus"));
        String stored = jdbc.queryForObject("SELECT result FROM aoa_ai_scheduled_run WHERE task_id=?", String.class, id);
        assertTrue(stored.contains("文件编号 art-1"));
        assertFalse(stored.contains("\"slides\""));
    }

    @Test void scanExecutesDueOnceOnlyAndDisablesIt() {
        long id = create("ONCE", true);
        // 把 next_run_time 改到 1 分钟前，模拟扫描时任务已到期
        jdbc.update("UPDATE aoa_ai_scheduled_task SET next_run_time=? WHERE task_id=?", LocalDateTime.now().minusMinutes(1), id);
        service.scan();
        waitFinished(id);
        // 再扫一次不能重复执行；ONCE 类型跑完应自动停用并清空下次时间
        service.scan();
        assertEquals(0, jdbc.queryForObject("SELECT enabled FROM aoa_ai_scheduled_task WHERE task_id=?", Integer.class, id));
        assertNull(service.list(1L).get(0).get("nextRunTime"));
        verify(assistant, times(1)).scheduledChat(eq(1L), anyString(), anyString(), anyString());
        assertEquals("SCHEDULED", jdbc.queryForObject("SELECT trigger_type FROM aoa_ai_scheduled_run WHERE task_id=?", String.class, id));
    }

    @Test void scanIgnoresPausedAndFutureTasks() {
        // 一个未启用、一个启用但下次执行在明天，扫描都不应触发模型
        create("DAILY", false);
        create("DAILY", true);
        service.scan();
        verifyNoInteractions(assistant);
    }

    @Test void concurrentManualRunAndEditAreRejectedWhileExecuting() throws Exception {
        long id = create("DAILY", false);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        // 用两个闭锁把模型调用卡住，制造一个稳定的“任务正在执行”窗口
        when(assistant.scheduledChat(anyLong(), anyString(), anyString(), anyString())).thenAnswer(invocation -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            return Map.of("content", "done", "conversationId", 43L);
        });
        try {
            service.runNow(1L, id);
            assertTrue(started.await(3, TimeUnit.SECONDS));
            // 执行中再次手动跑、改配置、删除、启停都应被拒绝
            assertThrows(BusinessException.class, () -> service.runNow(1L, id));
            assertThrows(BusinessException.class, () -> service.save(1L, id, request("DAILY", false)));
            assertThrows(BusinessException.class, () -> service.delete(1L, id));
            assertThrows(BusinessException.class, () -> service.setEnabled(1L, id, true));
        } finally { release.countDown(); }
        waitFinished(id);
        verify(assistant, times(1)).scheduledChat(eq(1L), anyString(), anyString(), anyString());
    }

    @Test void modelFailureIsRecordedAndReleasesTask() {
        long id = create("DAILY", false);
        when(assistant.scheduledChat(anyLong(), anyString(), anyString(), anyString())).thenThrow(new BusinessException("model unavailable"));
        service.runNow(1L, id);
        waitFinished(id);
        // 失败要落错误信息，同时清空 running_run_id，让任务还能被编辑/删除
        assertEquals("FAILED", service.list(1L).get(0).get("lastStatus"));
        assertNull(service.list(1L).get(0).get("runningRunId"));
        assertEquals("model unavailable", jdbc.queryForObject("SELECT error_message FROM aoa_ai_scheduled_run WHERE task_id=?", String.class, id));
        service.delete(1L, id);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_scheduled_run", Integer.class));
    }

    @Test void scheduledExecutionRechecksCurrentAccountState() {
        long id = create("DAILY", true);
        // 建任务时账号可用，到期扫描时已停用：不能再调用模型
        when(permissions.isAccountActive(1L)).thenReturn(false);
        jdbc.update("UPDATE aoa_ai_scheduled_task SET next_run_time=? WHERE task_id=?", LocalDateTime.now().minusMinutes(1), id);
        service.scan();
        waitFinished(id);
        assertEquals("FAILED", service.list(1L).get(0).get("lastStatus"));
        verifyNoInteractions(assistant);
    }

    @Test void interruptedExecutionIsPausedWithoutReplayingTools() {
        long id = create("DAILY", true);
        // 造一条 1 小时前开始、仍挂在 RUNNING 的执行记录，模拟进程重启后留下的死任务（阈值 30 分钟）
        jdbc.update("INSERT INTO aoa_ai_scheduled_run (task_id,user_id,trigger_type,status,prompt,mode,started_at) "
                + "VALUES (?,1,'SCHEDULED','RUNNING','test','CHAT',?)", id, LocalDateTime.now().minusHours(1));
        Long runId = jdbc.queryForObject("SELECT run_id FROM aoa_ai_scheduled_run WHERE task_id=?", Long.class, id);
        jdbc.update("UPDATE aoa_ai_scheduled_task SET running_run_id=?,last_run_time=? WHERE task_id=?", runId, LocalDateTime.now().minusHours(1), id);
        service.scan();
        // 恢复策略是标记失败并停用任务，等人工核对，而不是重跑（可能重复发信）
        assertEquals("FAILED", service.list(1L).get(0).get("lastStatus"));
        assertEquals(0, jdbc.queryForObject("SELECT enabled FROM aoa_ai_scheduled_task WHERE task_id=?", Integer.class, id));
        assertNull(service.list(1L).get(0).get("runningRunId"));
        verifyNoInteractions(assistant);
    }

    /** 建一条 MAIL 模式任务：action 是投递动作(SEND/NONE)，authorized 决定是否允许自动发送 */
    private long mailTask(String action, boolean authorized) {
        // NONE 之外的邮件动作都要带发件账号、收件人、主题与“是否已授权自动发送”
        var options = new AiTaskOptions(true, true, 10, action, 1L, List.of("recipient@example.com"), "Report", authorized);
        var request = new AiScheduledTaskRequest("Mail", "Write a report", "MAIL", "DAILY", "09:00", null, null, true, options);
        return ((Number) service.save(1L, null, request).get("taskId")).longValue();
    }

    @Test void completionNotifiesOnlyOwnerAndReadCannotCrossAccounts() {
        long id = create("DAILY", false);
        service.runNow(1L, id);
        waitFinished(id);
        // 完成通知只发给任务所有者；其他人标记已读也影响不到所有者的未读数
        assertEquals(1, notifications.unread(1L));
        assertEquals(0, notifications.unread(2L));
        long noticeId = jdbc.queryForObject("SELECT notification_id FROM aoa_ai_task_notification", Long.class);
        notifications.read(2L, noticeId);
        assertEquals(1, notifications.unread(1L));
        notifications.read(1L, noticeId);
        assertEquals(0, notifications.unread(1L));
        service.delete(1L, id);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_task_notification", Integer.class));
    }

    @Test void disabledNotificationsProduceNoNotice() {
        long id = create("DAILY", false);
        // 覆盖 options_json，把 notifyInApp 关掉（构造函数第一个参数），跑完不应产生站内通知
        jdbc.update("UPDATE aoa_ai_scheduled_task SET options_json=? WHERE task_id=?",
                features.json(new AiTaskOptions(false, true, 10, "NONE", null, List.of(), "", false)), id);
        service.runNow(1L, id);
        waitFinished(id);
        assertEquals(0, notifications.unread(1L));
    }

    @Test void rejectsAutomaticSendWithoutExplicitConsent() {
        // SEND 属于无人值守的自动发信，未勾选授权时保存阶段就拒绝，不会进入投递流程
        assertThrows(BusinessException.class, () -> mailTask("SEND", false));
        verify(client, never()).scheduledMail(anyLong(), eq("deliver"), anyMap());
    }

    @Test void historicalDuplicateStopsEmailAndPausesTask() {
        long id = mailTask("DRAFT", false);
        service.runNow(1L, id);
        waitFinished(id);
        // 第二次生成的内容与上次相同：判定重复后停用任务，不再投递
        service.runNow(1L, id);
        waitFinished(id);
        var task = service.list(1L).get(0);
        assertEquals("FAILED", task.get("lastStatus"));
        assertEquals(false, task.get("enabled"));
        verify(assistant).scheduledChat(eq(1L), eq("MAIL"), anyString(), contains("test result"));
        verify(client, times(1)).scheduledMail(eq(1L), eq("deliver"), anyMap());
    }

    @Test void pendingReceiptReconcilesWithoutSendingAgain() {
        long id = mailTask("SEND", true);
        when(client.scheduledMail(eq(1L), eq("deliver"), anyMap())).thenReturn(Map.of("status", "PENDING", "mailId", 10L));
        service.runNow(1L, id);
        // PENDING 是“已受理未送达”，任务应停在 DELIVERING，此时不允许手动再跑
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> assertEquals("DELIVERING",
                jdbc.queryForObject("SELECT status FROM aoa_ai_scheduled_run WHERE task_id=?", String.class, id)));
        assertThrows(BusinessException.class, () -> service.runNow(1L, id));
        when(client.scheduledMailStatus(anyLong(), anyString())).thenReturn(Map.of("status", "SENT", "mailId", 10L));
        // 下一轮 scan 只回查回执收敛为成功，不会再次发送
        service.scan();
        waitFinished(id);
        assertEquals("SUCCESS", service.list(1L).get(0).get("lastStatus"));
        verify(client, times(1)).scheduledMail(eq(1L), eq("deliver"), anyMap());
    }

    @Test void lostDeliveryResponseIsPolledAndUnknownPausesWithoutResend() {
        long id = mailTask("SEND", true);
        // 投递请求超时，拿不到回执；只能后续按幂等键回查
        when(client.scheduledMail(eq(1L), eq("deliver"), anyMap())).thenThrow(new BusinessException("timeout"));
        service.runNow(1L, id);
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> verify(client).scheduledMail(eq(1L), eq("deliver"), anyMap()));
        when(client.scheduledMailStatus(anyLong(), anyString())).thenReturn(Map.of("status", "UNKNOWN"));
        service.scan();
        waitFinished(id);
        // 回查结果不明时停用任务等人工核对，绝不自动重发
        assertEquals(false, service.list(1L).get(0).get("enabled"));
        verify(client, times(1)).scheduledMail(eq(1L), eq("deliver"), anyMap());
    }

    @Test void receiptGraceUsesDeliveryStartRatherThanGenerationStart() {
        long id = mailTask("SEND", true);
        when(client.scheduledMail(eq(1L), eq("deliver"), anyMap())).thenReturn(Map.of("status", "PENDING"));
        service.runNow(1L, id);
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> verify(client).scheduledMail(eq(1L), eq("deliver"), anyMap()));
        // started_at 是生成开始时间，已过去 10 分钟；投递刚开始，宽限期要按 delivery_started_at 算
        jdbc.update("UPDATE aoa_ai_scheduled_run SET started_at=? WHERE task_id=?", LocalDateTime.now().minusMinutes(10), id);
        when(client.scheduledMailStatus(anyLong(), anyString())).thenReturn(Map.of("status", "NOT_FOUND"));
        service.scan();
        // NOT_FOUND 落在投递后 2 分钟宽限期内，应继续等，不能直接判失败
        assertEquals("DELIVERING", jdbc.queryForObject("SELECT status FROM aoa_ai_scheduled_run WHERE task_id=?", String.class, id));
    }

    @Test void latePendingResponseCannotOverwriteReconciledSentReceipt() throws Exception {
        long id = mailTask("SEND", true);
        CountDownLatch deliveryStarted = new CountDownLatch(1);
        CountDownLatch releaseResponse = new CountDownLatch(1);
        // 卡住投递响应，模拟“请求还在路上时后台已经完成回执对账”
        when(client.scheduledMail(eq(1L), eq("deliver"), anyMap())).thenAnswer(invocation -> {
            deliveryStarted.countDown();
            releaseResponse.await(5, TimeUnit.SECONDS);
            return Map.of("status", "PENDING");
        });
        try {
            service.runNow(1L, id);
            assertTrue(deliveryStarted.await(3, TimeUnit.SECONDS));
            when(client.scheduledMailStatus(anyLong(), anyString())).thenReturn(Map.of("status", "SENT", "mailId", 10L));
            service.scan();
            waitFinished(id);
        } finally { releaseResponse.countDown(); }
        await().atMost(3, TimeUnit.SECONDS).until(() -> executor.getActiveCount() == 0);
        // 迟到的 PENDING 响应不能覆盖已对账出来的 SENT，最终仍应是成功且只发一次
        assertEquals("SUCCESS", service.list(1L).get(0).get("lastStatus"));
        assertEquals("SENT", features.object(jdbc.queryForObject("SELECT delivery_json FROM aoa_ai_scheduled_run WHERE task_id=?", String.class, id)).get("status"));
        verify(client, times(1)).scheduledMail(eq(1L), eq("deliver"), anyMap());
    }
}
