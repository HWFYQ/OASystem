package com.oacloud.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.ai.audit.AiAuditService;
import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.config.OaAiProperties;
import com.oacloud.ai.tool.AssistantWorkTools;
import com.oacloud.ai.tool.OaTools;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.*;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 执行主流程回归：提交幂等与会话串行、工具写操作“先待确认再执行”、邮件投递对账不重发、
 * 超时恢复、产物生成与下载边界。线程池被 mock 成队列，由用例决定何时真正跑。
 */
@Timeout(15)
class AiExecutionServiceTest {
    private JdbcTemplate jdbc;
    private AiExecutionService service;
    private AiArtifactService artifacts;
    private AiAssistantService assistant;
    private OaInternalClient client;
    private PermissionGuard permissions;
    private OaAiProperties properties;
    private ExecutorService executor;
    // 执行器 mock 只把任务收进队列，用例手动 queue.get(0).run() 才真正执行，便于断言“未执行前”的状态
    private final List<Runnable> queue = new ArrayList<>();

    @BeforeEach void setup() {
        // 每个用例一个独立 H2 内存库；迁移脚本按模块工作目录用相对路径加载
        var ds = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(ds);
        new ResourceDatabasePopulator(new FileSystemResource("../../database/20261101_ai_assistant_execution.sql")).execute(ds);
        jdbc.execute("CREATE TABLE aoa_user(user_id BIGINT PRIMARY KEY)");
        jdbc.update("INSERT INTO aoa_user VALUES(1),(2)");
        jdbc.execute("CREATE TABLE aoa_ai_conversation(conversation_id BIGINT PRIMARY KEY,user_id BIGINT,update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO aoa_ai_conversation(conversation_id,user_id) VALUES(10,1),(20,2)");
        jdbc.execute("CREATE TABLE aoa_ai_message(message_id BIGINT AUTO_INCREMENT PRIMARY KEY,conversation_id BIGINT,user_id BIGINT,message_role VARCHAR(20),content TEXT,create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        permissions = mock(PermissionGuard.class);
        when(permissions.isAccountActive(anyLong())).thenReturn(true);
        properties = new OaAiProperties();
        properties.setToolsEnabled(true);
        assistant = mock(AiAssistantService.class);
        // 两个用户各自固定一个会话号，越权用例据此判断“同一会话只能有一个执行中任务”
        when(assistant.prepareExecution(eq(1L), anyMap())).thenReturn(10L);
        when(assistant.prepareExecution(eq(2L), anyMap())).thenReturn(20L);
        when(assistant.executionChatStream(anyLong(), anyMap(), any(), any(), any(), any(), any())).thenReturn(Map.of("content", "done"));
        client = mock(OaInternalClient.class);
        artifacts = new AiArtifactService(jdbc, permissions);
        executor = mock(ExecutorService.class);
        doAnswer(call -> { queue.add(call.getArgument(0)); return null; }).when(executor).execute(any(Runnable.class));
        service = new AiExecutionService(jdbc, permissions, assistant, client, properties, artifacts,
                mock(AiDocumentComposerService.class), mock(AiDocumentParseService.class), mock(AiTableDataService.class),
                mock(AiAuditService.class), mock(AiExecutionTraceService.class), mock(AiPlaybookService.class),
                new ObjectMapper(), new DataSourceTransactionManager(ds), executor);
    }

    /** 造一条 CHAT 执行单，返回它的 executionId（后续查询/推进状态都用这个 id） */
    private String submit() {
        // requestKey 模拟前端一次点击生成的请求编号，重复提交时靠它去重
        return service.submit(1L, Map.of("requestKey", UUID.randomUUID().toString(), "mode", "CHAT", "content", "do work")).get("executionId").toString();
    }
    /** 造一条"正在执行"的执行单：直接改库把状态置为 RUNNING，省掉真的调模型 */
    private String running() {
        String id = submit();
        jdbc.update("UPDATE aoa_ai_execution SET status='RUNNING' WHERE execution_id=?", id);
        return id;
    }
    // 模型提议的报销参数固定为 123.5 元，确认后用它断言真正落到 OA 表单的金额
    private Map<String, Object> expense() { return Map.of("subject", "Travel", "totalMoney", 123.5, "reason", "Train"); }
    // 邮件动作参数：accountId/recipients/action 对应远端 validate 要校验的字段
    private Map<String, Object> mail() { return Map.of("accountId", 1L, "recipients", List.of("recipient@example.com"), "subject", "Report", "content", "Report text", "action", "SEND"); }
    /** 取该执行单的"待确认动作"ID（一个执行单同时只会有最多一条测试用动作） */
    private String action(String id) { return jdbc.queryForObject("SELECT action_id FROM aoa_ai_execution_action WHERE execution_id=?", String.class, id); }
    // 跳过跑模型这一步：直接落 PENDING 动作并把执行单推到 WAITING_CONFIRMATION、释放会话占用
    private String ready(String tool, Map<String, Object> args) {
        String id = running();
        service.propose(1L, id, tool, args);
        jdbc.update("UPDATE aoa_ai_execution SET status='WAITING_CONFIRMATION',active_key=NULL WHERE execution_id=?", id);
        return id;
    }
    /** 取该执行单下动作的当前状态（PENDING / APPROVED / REJECTED / DONE），用于断言确认后的流转结果 */
    private String actionState(String id) { return jdbc.queryForObject("SELECT status FROM aoa_ai_execution_action WHERE execution_id=?", String.class, id); }
    // 收据数 = 助手消息条数，用来验证同一次执行只落一条结果、不会重复执行
    private int receipts() { return jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_message", Integer.class); }

    @Test void retriesReturnSameExecutionWithoutEnqueuingOrPreparingAgain() {
        var request = Map.<String, Object>of("requestKey", UUID.randomUUID().toString(), "content", "ordinary task");
        // 同一个 requestKey 提交两次：第二次必须复用原执行单，不能再入队或重新准备上下文
        var first = service.submit(1L, request);
        var second = service.submit(1L, request);
        assertEquals(first.get("executionId"), second.get("executionId"));
        assertEquals(1, queue.size());
        verify(assistant, times(1)).prepareExecution(1L, request);
        verifyNoInteractions(client);
    }

    @Test void conversationIsSerializedAndOwnersCannotReadOrConfirmEachOthersRuns() {
        String id = submit();
        // 同一会话已有执行中任务，第二次提交直接拒绝；用户 2 读、提议、确认用户 1 的执行单也都要拒绝
        assertThrows(BusinessException.class, this::submit);
        assertThrows(BusinessException.class, () -> service.detail(2L, id));
        assertThrows(BusinessException.class, () -> service.propose(2L, id, "submitExpenseProcess", expense()));
        assertThrows(BusinessException.class, () -> service.decide(2L, id, "unknown", true));
        assertEquals(1, queue.size());
    }

    @Test void rejectedQueueAndModelFailureReleaseConversationWithoutReplay() {
        // 线程池满时提交抛 RejectedExecutionException，执行单要落 FAILED 并清掉 active_key 释放会话
        doThrow(new RejectedExecutionException()).when(executor).execute(any());
        String rejected = submit();
        assertEquals("FAILED", service.detail(1L, rejected).get("status"));
        assertNull(jdbc.queryForMap("SELECT active_key FROM aoa_ai_execution WHERE execution_id=?", rejected).get("active_key"));
        doAnswer(call -> { queue.add(call.getArgument(0)); return null; }).when(executor).execute(any());
        when(assistant.executionChatStream(anyLong(), anyMap(), any(), any(), any(), any(), any())).thenThrow(new BusinessException("unavailable"));
        String failed = submit();
        // 同一个 Runnable 重复跑两次也只能调用一次模型（幂等状态机挡住重放）
        queue.get(0).run();
        queue.get(0).run();
        assertEquals("FAILED", service.detail(1L, failed).get("status"));
        verify(assistant, times(1)).executionChatStream(anyLong(), anyMap(), any(), any(), any(), any(), any());
        verifyNoInteractions(client);
    }

    @Test void toolWritesOnlyPrepareActionsUntilExplicitApprovalAndRecordReceiptOnce() {
        when(assistant.executionChatStream(anyLong(), anyMap(), any(), any(), any(), any(), any())).thenAnswer(call -> {
            OaTools tools = call.getArgument(2);
            // 模型调用写工具时只应返回“待确认”文案，不能直接产生业务写操作
            assertTrue(tools.submitExpenseProcess("Travel", 123.5, "", "Train").startsWith("待确认"));
            return Map.of("content", "Please confirm");
        });
        String id = submit();
        queue.get(0).run();
        verifyNoInteractions(client);
        assertEquals("WAITING_CONFIRMATION", service.detail(1L, id).get("status"));
        when(client.createProcess(eq(1L), eq("bursement"), anyMap())).thenReturn(Map.of("processId", 100L));
        service.decide(1L, id, action(id), true);
        // 重复点确认不能重复建单；totalMoney 要与模型提议的 123.5 一致
        service.decide(1L, id, action(id), true);
        verify(client, times(1)).createProcess(eq(1L), eq("bursement"), argThat(form -> form.get("totalMoney").equals(123.5)));
        assertEquals("SUCCEEDED", actionState(id));
        assertEquals("SUCCEEDED", service.detail(1L, id).get("status"));
        assertEquals(1, receipts());
    }

    @Test void cancellationNeverWritesAndPermissionRevocationBlocksConfirmation() {
        String id = ready("submitExpenseProcess", expense());
        // 模拟确认前工具总开关被关闭（权限收回/功能下线），确认必须被拒
        properties.setToolsEnabled(false);
        assertThrows(BusinessException.class, () -> service.decide(1L, id, action(id), true));
        service.decide(1L, id, action(id), false);
        // 取消也幂等：重复取消不报错，也不会产生业务写入
        service.decide(1L, id, action(id), false);
        assertEquals("CANCELLED", actionState(id));
        verifyNoInteractions(client);
        assertEquals(1, receipts());
    }

    @Test void actionDeduplicationWhitelistAndCountLimitAreEnforced() {
        String id = running();
        service.propose(1L, id, "submitExpenseProcess", expense());
        // 同工具同参数重复提议只保留一条待确认动作
        service.propose(1L, id, "submitExpenseProcess", expense());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_execution_action", Integer.class));
        // executeShell 不在写工具白名单，提议阶段就要拒绝
        assertThrows(BusinessException.class, () -> service.propose(1L, id, "executeShell", Map.of()));
        // 补满 5 个动作后（1 条报销 + 4 条待办），第 6 个应触发单次执行上限
        for (int i = 0; i < 4; i++) service.propose(1L, id, "reviewTodoProcess", Map.of("processId", i));
        assertThrows(BusinessException.class, () -> service.propose(1L, id, "reviewTodoProcess", Map.of("processId", 99)));
        verifyNoInteractions(client);
    }

    @Test void mailPendingIsNotSuccessAndRecoveryOnlyQueriesSameReceiptNeverResends() {
        String id = ready("prepareMail", mail());
        String action = action(id);
        // PENDING 表示邮件服务已受理但尚未送达，动作只能停在 DELIVERING，不能当成功
        when(client.scheduledMail(eq(1L), eq("deliver"), anyMap())).thenReturn(Map.of("status", "PENDING"));
        service.decide(1L, id, action, true);
        assertEquals("DELIVERING", actionState(id));
        // 投递尚未有最终回执时不允许删会话，否则回执会丢
        assertThrows(BusinessException.class, () -> service.deleteConversation(1L, 10L));
        service.decide(1L, id, action, true);
        when(client.scheduledMailStatus(1L, "ai-chat-action-" + action)).thenReturn(Map.of("status", "SENT"));
        // 多轮 recover 只回查同一个幂等键，绝不重新发送
        service.recover(); service.recover();
        assertEquals("SUCCEEDED", actionState(id));
        assertEquals(1, receipts());
        verify(client, times(1)).scheduledMail(eq(1L), eq("deliver"), argThat(args -> args.get("requestKey").equals("ai-chat-action-" + action) && Boolean.TRUE.equals(args.get("authorized"))));
        verify(client, times(1)).scheduledMailStatus(1L, "ai-chat-action-" + action);
    }

    @Test void uncertainMailResponseIsReconciledRatherThanSentAgain() {
        String id = ready("prepareMail", mail());
        // 发送超时代表“结果不确定”，只能拿幂等键回查，不能重发
        when(client.scheduledMail(eq(1L), eq("deliver"), anyMap())).thenThrow(new BusinessException("timeout"));
        service.decide(1L, id, action(id), true);
        assertEquals("DELIVERING", actionState(id));
        when(client.scheduledMailStatus(anyLong(), anyString())).thenReturn(Map.of("status", "PARTIAL"));
        service.recover();
        // PARTIAL 说明只发了一部分，动作记失败，执行单标记为“完成但有错误”
        assertEquals("FAILED", actionState(id));
        assertEquals("COMPLETED_WITH_ERRORS", service.detail(1L, id).get("status"));
        verify(client, times(1)).scheduledMail(eq(1L), eq("deliver"), anyMap());
    }

    @Test void stalePendingActionExpiresWithoutExecutingIt() {
        String id = ready("submitExpenseProcess", expense());
        // 待确认动作超过 24 小时自动过期，这里造 25 小时
        jdbc.update("UPDATE aoa_ai_execution_action SET create_time=?", LocalDateTime.now().minusHours(25));
        assertThrows(BusinessException.class, () -> service.decide(1L, id, action(id), true));
        service.recover(); service.recover();
        assertEquals("CANCELLED", actionState(id));
        assertEquals(1, receipts());
        verifyNoInteractions(client);
    }

    @Test void staleRunningExecutionIsInterruptedAndNeverReplayed() {
        String id = running();
        service.propose(1L, id, "submitExpenseProcess", expense());
        // 执行单 1 小时没更新（阈值 30 分钟），模拟进程重启后卡死
        jdbc.update("UPDATE aoa_ai_execution SET update_time=?", LocalDateTime.now().minusHours(1));
        service.recover(); queue.get(0).run();
        // 恢复只把执行单标成中断、作废待确认动作，绝不重放已经可能产生副作用的工具调用
        assertEquals("INTERRUPTED", service.detail(1L, id).get("status"));
        assertEquals("CANCELLED", actionState(id));
        verifyNoInteractions(client);
        verify(assistant, never()).executionChatStream(anyLong(), anyMap(), any(), any(), any(), any(), any());
        // 中断后迟到的产物写入也要拒绝
        assertThrows(BusinessException.class, () -> artifacts.create(1L, id, "late", "txt", "late", List.of()));
    }

    @Test void failedModelCancelsUnexecutedProposalsWithoutBusinessWrites() {
        when(assistant.executionChatStream(anyLong(), anyMap(), any(), any(), any(), any(), any())).thenAnswer(call -> {
            OaTools tools = call.getArgument(2);
            // 先提议一个写操作，再让模型失败：未确认的动作必须一起作废
            tools.submitExpenseProcess("Travel", 123.5, "", "Train");
            throw new BusinessException("model interrupted after proposing");
        });
        String id = submit();
        queue.get(0).run();
        assertEquals("FAILED", service.detail(1L, id).get("status"));
        assertEquals("CANCELLED", actionState(id));
        assertThrows(BusinessException.class, () -> service.decide(1L, id, action(id), true));
        verifyNoInteractions(client);
    }

    @Test void executionModeIsStoredInCanonicalForm() {
        // 前端传来的 " chat " 带空格和大小写差异，入库前要归一化成 CHAT
        var run = service.submit(1L, Map.of("requestKey", UUID.randomUUID().toString(), "mode", " chat ", "content", "ordinary task"));
        assertEquals("CHAT", run.get("mode"));
    }

    @Test void realOfficeFilesCanBeReadAndSpreadsheetValuesAreNeverExecutableFormulas() throws Exception {
        String id = running();
        // 文件名带 ../ 路径穿越，落库前必须被清洗掉
        var doc = artifacts.create(1L, id, "../Report.docx", "docx", "Report\nSecond paragraph", List.of());
        var docBytes = (byte[]) artifacts.download(1L, doc.get("artifactId").toString()).get("file_bytes");
        try (var document = new XWPFDocument(new ByteArrayInputStream(docBytes))) {
            assertEquals("Report", document.getParagraphs().get(0).getText());
            assertEquals("Second paragraph", document.getParagraphs().get(1).getText());
        }
        assertFalse(doc.get("fileName").toString().contains("/"));
        var excel = artifacts.create(1L, id, "Data", "xlsx", "", List.of(List.of("Header"), List.of("=1+1")));
        var excelBytes = (byte[]) artifacts.download(1L, excel.get("artifactId").toString()).get("file_bytes");
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(excelBytes))) {
            // 以 = 开头的内容只能存成字符串，绝不能变成可执行的 Excel 公式
            assertEquals(CellType.STRING, book.getSheetAt(0).getRow(1).getCell(0).getCellType());
            assertEquals("=1+1", book.getSheetAt(0).getRow(1).getCell(0).getStringCellValue());
        }
        var csv = artifacts.create(1L, id, "Data", "csv", "", List.of(List.of(" =1+1", "\n@bad", "a,\"b")));
        String text = new String((byte[]) artifacts.download(1L, csv.get("artifactId").toString()).get("file_bytes"), StandardCharsets.UTF_8);
        // CSV 同样防注入：前导空格/换行后的 = 和 @ 加单引号，开头 BOM 让 Excel 按 UTF-8 打开
        assertTrue(text.startsWith("\ufeff\"' =1+1\""));
        assertTrue(text.contains("\"'\n@bad\""));
        assertTrue(text.contains("\"a,\"\"b\""));
        // 同一执行单已有 3 个产物，第 4 个应被拒绝
        assertThrows(BusinessException.class, () -> artifacts.create(1L, id, "fourth", "txt", "Text", List.of()));
    }

    @Test void fileAccessLimitsAndSupportedFormatsAreEnforced() {
        String id = running();
        // 用户 2 不能往用户 1 的执行单里建产物，也不能读取用户 1 的文件
        assertThrows(BusinessException.class, () -> artifacts.create(2L, id, "private", "txt", "x", List.of()));
        assertThrows(BusinessException.class, () -> artifacts.create(1L, id, "fake", "pdf", "x", List.of()));
        assertThrows(BusinessException.class, () -> artifacts.create(1L, id, "empty", "xlsx", "", List.of()));
        // 正文上限 100000 字符，多 1 个字符即拒绝
        assertThrows(BusinessException.class, () -> artifacts.create(1L, id, "big", "txt", "x".repeat(100001), List.of()));
        var file = artifacts.create(1L, id, "Report", "md", "# Report", List.of());
        assertTrue(artifacts.list(2L, id).isEmpty());
        assertThrows(BusinessException.class, () -> artifacts.download(2L, file.get("artifactId").toString()));
        // 账号被停用后，连自己的文件也不能下载
        when(permissions.isAccountActive(1L)).thenReturn(false);
        assertThrows(BusinessException.class, () -> artifacts.download(1L, file.get("artifactId").toString()));
    }

    @Test void generatedFileToolUsesBoundIdentityAndUnifiedTraceName() {
        String id = running();
        var trace = new ArrayList<Map<String, Object>>();
        // confirm 回调固定返回“待确认”，本用例只验证文件工具本身；observe 用来收集工具轨迹
        var work = new AssistantWorkTools(1L, id, artifacts, client, permissions, (name, args) -> "待确认").observe(trace::add);
        String result = work.generateOfficeFile("Report", "txt", "Real content", List.of());
        assertTrue(result.contains("artifactId"));
        // 轨迹名统一成 generateOfficeFile（前端按这个名字展示），身份取构造时绑定的用户
        assertEquals("generateOfficeFile", trace.get(0).get("name"));
        assertEquals(true, trace.get(0).get("success"));
        assertEquals(1, artifacts.list(1L, id).size());
        verifyNoInteractions(client);
    }
}
