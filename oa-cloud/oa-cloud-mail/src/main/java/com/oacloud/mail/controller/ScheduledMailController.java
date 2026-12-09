package com.oacloud.mail.controller;

import com.oacloud.common.result.R;
import com.oacloud.mail.service.ScheduledMailService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

/**
 * 定时邮件 Controller（供 AI 助手/自动化的组合指令调用）
 *
 * <p>流程：校验（validate）→ 投递（deliver，action=SEND 立即发 / DRAFT 存草稿）→
 * 按请求键（requestKey）查询投递状态（status），幂等由 requestKey 保证。</p>
 */
// @RestController：返回 JSON；@RequestMapping：统一路径前缀 /api/mail/scheduled
@RestController
@RequestMapping("/api/mail/scheduled")
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
public class ScheduledMailController {
    /** 定时邮件业务服务 */
    private final ScheduledMailService service;

    /**
     * 投递请求体（record 不可变数据载体，字段校验注解直接标在组件上）
     */
    public record Request(
            /** 发件使用的邮箱账号ID，非负数 */
            @NotNull @Min(0) Long accountId,
            /** 动作：DRAFT 存草稿 / SEND 立即发送 */
            @NotBlank @Pattern(regexp = "DRAFT|SEND") String action,
            /** 邮件主题 */
            @NotBlank @Size(max = 150) String subject,
            /** 收件人邮箱列表（元素逐个校验非空/邮箱格式/长度） */
            @Size(max = 20) List<@NotBlank @Email @Size(max = 254) String> recipients,
            /** AI 请求是否已通过用户授权 */
            Boolean authorized,
            /** 幂等请求键（限定 AI 产生的三种格式，防重放） */
            @Size(max = 100) @Pattern(regexp = "ai-scheduled-run-[0-9]+|ai-chat-action-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}|ai-combo-[0-9]+-[0-9]+") String requestKey,
            /** 正文（100KB 上限） */
            @Size(max = 100000) String content) { }

    /** 当前用户的可用发件账号列表 */
    // @GetMapping：映射 HTTP GET 请求
    @GetMapping("/accounts")
    public R<List<Map<String, Object>>> accounts(@RequestHeader("X-User-Id") Long userId) {
        return R.ok(service.accounts(userId));
    }

    /** 收件人自动补全（按前缀过滤，prefix 缺省为空） */
    @GetMapping("/recipients")
    public R<List<Map<String, Object>>> recipients(@RequestHeader("X-User-Id") Long userId,
                                                  @RequestParam(defaultValue = "") String prefix) {
        return R.ok(service.recipients(userId, prefix));
    }

    /** 投递前校验（不落库不发送，只做合法性检查） */
    @PostMapping("/validate")
    public R<Map<String, Object>> validate(@RequestHeader("X-User-Id") Long userId, @Valid @RequestBody Request request) {
        service.validate(userId, request);
        return R.ok(Map.of("valid", true));
    }

    /** 立即投递（发信或存草稿，requestKey 幂等） */
    @PostMapping("/deliver")
    public R<Map<String, Object>> deliver(@RequestHeader("X-User-Id") Long userId, @Valid @RequestBody Request request) {
        return R.ok(service.deliver(userId, request));
    }

    /** 按 requestKey 查询投递状态 */
    @GetMapping("/status/{key}")
    public R<Map<String, Object>> status(@RequestHeader("X-User-Id") Long userId, @PathVariable String key) {
        return R.ok(service.status(userId, key));
    }
}
