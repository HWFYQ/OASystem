package com.oacloud.ai.dto;

import jakarta.validation.constraints.*;
import java.time.LocalDateTime;

/**
 * 新建或修改定时任务时提交的内容。字段上的注解是校验规则，不合格会直接拒绝保存。
 *
 * <p>time 是每天执行的时刻，weekday 只在 WEEKLY 下生效，runAt 只在 ONCE 下生效；
 * 保存时服务端会按 frequency 清掉用不到的字段，避免旧值残留。</p>
 */
public record AiScheduledTaskRequest(
        @NotBlank @Size(max = 100) String name, // 任务名，不能为空，最长 100 字
        @NotBlank @Size(max = 12000) String prompt, // 交给 AI 的提示词，最长 12000 字
        @NotNull @Pattern(regexp = "CHAT|SUMMARIZE|NOTICE|MAIL|REPORT") String mode, // 执行方式，只能是这五个值之一
        @NotNull @Pattern(regexp = "ONCE|DAILY|WEEKDAYS|WEEKLY") String frequency, // 重复频率：一次、每天、工作日、每周
        @Pattern(regexp = "([01][0-9]|2[0-3]):[0-5][0-9]") String time, // 每天几点跑，格式必须是 HH:mm
        @Min(1) @Max(7) Integer weekday, // 每周几，1 到 7
        LocalDateTime runAt, // 只跑一次时的具体时间
        @NotNull Boolean enabled, // 是否启用
        @jakarta.validation.Valid AiTaskOptions options) { // 通知、记忆、发邮件等附加选项，里面的字段也要校验
    /** 不传附加选项时用的构造方法，options 固定为 null。 */
    public AiScheduledTaskRequest(String name, String prompt, String mode, String frequency,
                                  String time, Integer weekday, LocalDateTime runAt, Boolean enabled) { // 八个参数依次对应上面的 name、prompt、mode、frequency、time、weekday、runAt、enabled
        // this(...) 是在调用上面那条记录自己的完整构造方法，最后一个参数补 null
        this(name, prompt, mode, frequency, time, weekday, runAt, enabled, null);
    }
}
