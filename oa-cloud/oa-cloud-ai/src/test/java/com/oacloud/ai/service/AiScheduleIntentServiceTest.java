package com.oacloud.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 「一句话 → 定时任务」意图解析的单元测试。
 *
 * <p>这个类守的是几条硬规则（都是线上踩过的坑，改动解析逻辑时必须先跑通它们）：</p>
 * <ul>
 *   <li>「下午三点开会」「明天开始请两天假」这类句子里的时间不是任务执行时间，必须直进即时对话，不许弹定时任务表单；</li>
 *   <li>模型不能自己决定"直接发送邮件"，也不能编造收件人、编造邮箱账号——授权只能由用户给；</li>
 *   <li>频率解析不出来时宁可报错让用户确认，也不许默认成"每天"；</li>
 *   <li>收件人/发件账号全部由后端查通讯录补齐，不依赖模型填空。</li>
 * </ul>
 *
 * <p>模型调用（{@link AiCompletionService}）和通讯录（{@link AiScheduleFeatures}）都是假对象，
 * 各自用 {@code when(...)} 打桩返回固定内容，这样断言的是解析规则本身，而非模型输出。</p>
 */
class AiScheduleIntentServiceTest {
    private AiScheduleIntentService service;
    private AiCompletionService completion;
    private AiScheduleFeatures features;

    /** 每个用例前重建：假的模型服务、假的配置（视为已配好）、假通讯录（有李伟和两个发件账号）。 */
    @BeforeEach void setup() {
        completion = mock(AiCompletionService.class);
        var config = mock(AiConfigService.class);
        // RuntimeConfig 的第一个参数是 ready（配置是否可用），后面依次是协议、地址、key、模型、温度、最大 token、超时、历史条数、脱敏、默认提示词
        when(config.runtimeConfig()).thenReturn(new AiConfigService.RuntimeConfig(true, "OPENAI_COMPATIBLE",
                "http://localhost", "test", "test", 0.3, 1024, 30, 10, true, ""));
        var permissions = mock(PermissionGuard.class);
        // 账号可用 + 有邮件权限，否则解析会在权限处提前失败，测不到真正想验证的规则
        when(permissions.isAccountActive(1L)).thenReturn(true);
        features = mock(AiScheduleFeatures.class);
        when(features.hasMailPermission(1L)).thenReturn(true);
        // id=0 是内置公司邮箱（external=0），id=7 是个人 QQ 邮箱（external=1，可发外部客户）
        when(features.accounts(1L)).thenReturn(List.of(
                Map.of("id", 0L, "address", "me@company.com", "external", 0, "smtpReady", false),
                Map.of("id", 7L, "address", "me@qq.com", "external", 1, "smtpReady", true)));
        // 通讯录里只有一个"研发部李伟"，用来验证"说姓名就能自己查邮箱"
        when(features.mailContacts(1L)).thenReturn(List.of(
                Map.of("realName", "李伟", "companyEmail", "liwei@example.com", "deptName", "研发部")));
        service = new AiScheduleIntentService(completion, config, permissions, new ObjectMapper(), features);
    }

    /** 测试辅助：把模型返回的 JSON 文本走一遍 parse，直接取出里面的 scheduleDraft 草稿部分。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> draft(String json, String source) {
        return (Map<String, Object>) service.parse(json, source).get("scheduleDraft");
    }

    /**
     * 模型不能自己授权发送、不能编造账号与收件人：
     * 即使模型输出 sendAuthorized=true、mailAccountId=999、mailTo=[编造的地址]，
     * 最终草稿里的授权必须是 false、账号字段要被删掉、收件人只保留用户原话里真实出现的那个。
     */
    @Test @SuppressWarnings("unchecked") void modelCannotAuthorizeSendOrInventRecipients() {
        var draft = draft("""
                {"intent":true,"frequency":"DAILY","time":"07:15","mode":"MAIL","deliveryAction":"SEND",
                 "sendAuthorized":true,"mailAccountId":999,"mailTo":["invented@example.com"],"mailSubject":"Report"}
                """, "每天7:15帮我发邮件给real@example.com");
        var options = (Map<String, Object>) draft.get("options");
        assertEquals(false, options.get("sendAuthorized"));
        assertFalse(options.containsKey("mailAccountId"));
        assertEquals(List.of("real@example.com"), options.get("mailTo"));
        assertEquals("07:15", draft.get("time"));
    }

    /** 时间缺失或非法（如 25:99）时留空让用户自己确认，不能猜一个时间就建任务。 */
    @Test void missingOrInvalidTimeRemainsEmptyForUserConfirmation() {
        var result = draft("{\"intent\":true,\"frequency\":\"DAILY\",\"time\":\"25:99\"}", "每天帮我整理任务");
        assertEquals("", result.get("time"));
        assertEquals("", result.get("runAt"));
        assertNull(result.get("weekday"));
        assertEquals("每天帮我整理任务", result.get("prompt"));
    }

    /** 不支持或缺失的频率必须报错（提示用户改），绝不能静默降级成"每天"。 */
    @Test void unsupportedOrMissingFrequencyNeverFallsBackToDaily() {
        assertThrows(BusinessException.class, () -> service.parse("{\"intent\":true,\"frequency\":\"UNSUPPORTED\"}", "每月提醒我"));
        assertThrows(BusinessException.class, () -> service.parse("{\"intent\":true}", "帮我安排"));
    }

    /** 模型判定 intent=false（这句话不是建定时任务）时，draft 返回 null，让对话链路接手。 */
    @Test void modelNegativeIntentReturnsToOrdinaryChat() {
        when(completion.complete(anyString(), anyString())).thenReturn("{\"intent\":false}");
        assertNull(service.draft(1L, Map.of("content", "请解释每天7:15帮我发邮件这个功能怎么实现")));
        verify(completion).complete(anyString(), anyString());
    }

    /** 普通闲聊（"你好"）连模型都不该调：靠本地关键词规则就能排除，省一次模型调用。 */
    @Test void ordinaryChatDoesNotCallIntentModel() {
        assertNull(service.draft(1L, Map.of("content", "你好")));
        verifyNoInteractions(completion);
    }

    /** 「下午三点开会」是邮件正文里的内容，不是执行时间 → 必须直进即时对话，不算定时任务。 */
    @Test void instantMailWithMeetingTimeGoesStraightToChat() {
        // 「下午三点开会」是邮件正文里的内容参数，不是任务执行时间，必须直进即时对话链路
        assertNull(service.draft(1L, Map.of("content",
                "帮我给研发部李伟发一个通知邮件，内容是通知他们项目组下午三点开线上会议")));
        verifyNoInteractions(completion);
    }

    /** 「预约今天下午3点到4点的线上会议」是立即执行的业务动作，不是定时任务。 */
    @Test void bookMeetingIsInstantActionNotScheduledTask() {
        // 「预约今天下午3点到4点的线上会议」是立即执行的业务操作，时段是会议起止时间、不是任务执行时间；
        // 不许弹定时任务表单，必须直进工具链路去调 createOnlineMeeting
        assertNull(service.draft(1L, Map.of("content",
                "帮我预约今天下午3点到四点的线上会议，会议成员是人事部所有成员")));
        verifyNoInteractions(completion);
    }

    /** 「从明天开始请两天假」是立即提交的请假申请，明天的日期不是执行时间。 */
    @Test void applyingLeaveIsInstantActionNotScheduledTask() {
        // 「从明天开始请两天假」是立即提交的请假申请，明天是假期开始日、两天是时长，不是任务执行时间；
        // 不许弹定时任务表单，必须直进工具链路去调 submitHolidayProcess
        assertNull(service.draft(1L, Map.of("content", "帮我从明天开始请两天假，家里有事。")));
        verifyNoInteractions(completion);
    }

    /** 请假的几种常见说法（年假/病假/调休）都不该被误判成定时任务。 */
    @Test void leaveVariantsAreInstantActions() {
        assertNull(service.draft(1L, Map.of("content", "请两天年假")));
        assertNull(service.draft(1L, Map.of("content", "我要休三天病假")));
        assertNull(service.draft(1L, Map.of("content", "从后天开始调休一天")));
        verifyNoInteractions(completion);
    }

    /** 明确的"每天下午3点发邮件"仍然要识别成定时任务（防止上面的规则把正常需求也挡掉）。 */
    @Test @SuppressWarnings("unchecked") void explicitScheduledMailStillExtracted() {
        when(completion.complete(anyString(), anyString())).thenReturn(
                "{\"intent\":true,\"frequency\":\"DAILY\",\"time\":\"15:00\",\"mode\":\"MAIL\",\"deliveryAction\":\"SEND\"}");
        var result = service.draft(1L, Map.of("content", "每天下午3点发邮件给李伟提醒站会"));
        assertNotNull(result);
        verify(completion).complete(anyString(), anyString());
    }

    /** 非邮件类任务：确认文案里不许出现"邮件"字样，邮件字段也要清空，避免表单里残留上一次的值。 */
    @Test @SuppressWarnings("unchecked") void ordinaryTaskConfirmationDoesNotMentionMailOrRetainMailFields() {
        var response = service.parse("""
                {"intent":true,"frequency":"DAILY","time":"07:15","mode":"REPORT",
                 "deliveryAction":"NONE","mailSubject":"Unused subject"}
                """, "每天7:15帮我整理待办，联系人user@example.com");
        assertFalse(response.get("content").toString().contains("邮件"));
        var draft = (Map<String, Object>) response.get("scheduleDraft");
        var options = (Map<String, Object>) draft.get("options");
        assertEquals("NONE", options.get("deliveryAction"));
        assertEquals(List.of(), options.get("mailTo"));
        assertEquals("", options.get("mailSubject"));
    }

    /** mode=MAIL 只表示"要写邮件正文"，不等于"直接发出去"；发送动作必须由用户另行授权。 */
    @Test @SuppressWarnings("unchecked") void mailWritingModeDoesNotAutomaticallyEnableMailDelivery() {
        var result = draft("{\"intent\":true,\"frequency\":\"DAILY\",\"mode\":\"MAIL\"}", "每天7:15帮我撰写邮件内容");
        assertEquals("MAIL", result.get("mode"));
        assertEquals("NONE", ((Map<String, Object>) result.get("options")).get("deliveryAction"));
    }

    /** 「每月」这类系统不支持的周期要明确报错，不能当成普通对话或悄悄改成每天。 */
    @Test void monthlyRuleIsDetectedAndRejectedInsteadOfExecutedAsChat() {
        when(completion.complete(anyString(), anyString())).thenReturn("{\"intent\":true,\"frequency\":\"UNSUPPORTED\"}");
        assertThrows(BusinessException.class, () -> service.draft(1L, Map.of("content", "帮我每月整理报告")));
    }

    /** 模型用 ```json 代码块包住 JSON 时也要能解析出来（模型很常见的输出习惯）。 */
    @Test void fencedJsonProducesEditableDraftWithoutCreatingTask() {
        var result = draft("```json\n{\"intent\":true,\"frequency\":\"WEEKLY\",\"weekday\":3,\"time\":\"08:30\"}\n```", "每周三8:30提醒我");
        assertEquals("WEEKLY", result.get("frequency"));
        assertEquals(3, result.get("weekday"));
        assertEquals(true, result.get("enabled"));
    }

    /** 用户在定时任务面板里主动输入时创建意图已明确：模型误判 intent=false 也照样抽字段。 */
    @Test @SuppressWarnings("unchecked") void panelInputIgnoresModelNegativeIntent() {
        // 用户已在定时任务面板输入，创建意图明确：模型即使误判 intent=false 也要继续抽字段
        when(completion.complete(anyString(), anyString())).thenReturn("""
                {"intent":false,"frequency":"ONCE","time":"14:22","mode":"NOTICE","deliveryAction":"NONE"}
                """);
        var result = service.parseExplicit(1L,
                "下午两点22帮我给研发部李俊发一个通知邮件，内容是通知他们项目组下午四点开线上会议");
        var task = (Map<String, Object>) result.get("task");
        assertEquals("ONCE", task.get("frequency"));
        assertNull(task.get("time"));
        assertNotNull(task.get("runAt")); // 只给 HH:mm 时后端补了日期
        assertFalse((Boolean) result.get("needForm"));
    }

    /** 说姓名就能发：收件邮箱由后端查通讯录补，不要求用户手填邮箱；同事走内置公司邮箱。 */
    @Test @SuppressWarnings("unchecked") void mailFieldsFilledFromDirectoryInsteadOfManualInput() {
        when(completion.complete(anyString(), anyString())).thenReturn("""
                {"intent":true,"frequency":"ONCE","time":"14:22","mode":"NOTICE","deliveryAction":"SEND",
                 "prompt":"给研发部李伟发通知邮件，内容是下午四点开线上会议"}
                """);
        var result = service.parseExplicit(1L, "下午两点22帮我给研发部李伟发一个通知邮件，内容是下午四点开线上会议");
        var task = (Map<String, Object>) result.get("task");
        var options = (Map<String, Object>) task.get("options");
        assertEquals(0L, options.get("mailAccountId")); // 收件人是同事→优先内置公司邮箱（id=0, external=0）
        assertEquals(List.of("liwei@example.com"), options.get("mailTo"));
        assertEquals(true, options.get("sendAuthorized"));
        assertFalse((Boolean) result.get("needForm"));
        // display 是给用户确认用的"人话摘要"表格，必须有一行显示收件邮箱
        var display = (List<Map<String, String>>) result.get("display");
        assertTrue(display.stream().anyMatch(row -> "收件邮箱".equals(row.get("label"))
                && "liwei@example.com".equals(row.get("value"))));
    }

    /** 外部客户（只有邮箱、通讯录里没这个人）必须改用个人 SMTP 账号发，公司邮箱发不出去。 */
    @Test @SuppressWarnings("unchecked") void externalRecipientUsesPersonalSmtpAccount() {
        when(completion.complete(anyString(), anyString())).thenReturn("""
                {"intent":true,"frequency":"ONCE","time":"14:22","mode":"MAIL","deliveryAction":"SEND"}
                """);
        // 原文只写了客户邮箱、没有公司通讯录里的姓名 → 判定为外部客户
        var result = service.parseExplicit(1L, "下午两点22给客户 client@outside.com 发一封报价邮件");
        var task = (Map<String, Object>) result.get("task");
        var options = (Map<String, Object>) task.get("options");
        assertEquals(7L, options.get("mailAccountId")); // 外部客户→个人 SMTP 邮箱（external=1）
        assertEquals(List.of("client@outside.com"), options.get("mailTo"));
        assertFalse((Boolean) result.get("needForm"));
    }

    /** 正文里的时间描述必须原样留在任务内容里，不能被解析器"吃"成执行时间。 */
    @Test void panelPromptKeepsBodyTimeInPrompt() {
        // 正文里的"下午四点开线上会议"必须留在任务内容里，不能被当成执行时间
        when(completion.complete(anyString(), anyString())).thenReturn("""
                {"intent":true,"frequency":"ONCE","time":"14:22","mode":"NOTICE","deliveryAction":"NONE",
                 "prompt":"给研发部李俊发通知邮件，内容是通知他们项目组下午四点开线上会议"}
                """);
        var result = service.parseExplicit(1L, "下午两点22帮我发通知邮件，内容下午四点开线上会议");
        @SuppressWarnings("unchecked") var task = (Map<String, Object>) result.get("task");
        assertEquals("给研发部李俊发通知邮件，内容是通知他们项目组下午四点开线上会议", task.get("prompt"));
        // runAt 里只有 HH:mm 时会被补上当天/次日日期，这里只比较时间部分
        assertEquals("14:22", java.time.LocalDateTime.parse((String) task.get("runAt")).toLocalTime().toString());
    }
}
