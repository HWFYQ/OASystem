package com.oacloud.ai.schedule;

import com.oacloud.common.exception.BusinessException;
import java.time.*;
/** 根据频率、时间和星期，算出定时任务的下一次执行时间。时间按北京时间理解。 */
public final class AiTaskTiming {
    // of 的参数是时区编号，这里固定用上海，也就是北京时间
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 纯静态工具类，禁止实例化。 */
    private AiTaskTiming() {}

    /**
     * 计算下一次执行时间。参数按顺序是：频率、每天的钟点、星期几、只执行一次的时间点、从这个时间之后开始找。
     */
    public static LocalDateTime next(String frequency, String time, Integer weekday,
                                     LocalDateTime runAt, LocalDateTime after) { // after 是「从现在开始往后找」的起点
        // 只执行一次：给定时间必须比 after 更晚
        if ("ONCE".equals(frequency)) {
            if (runAt == null || !runAt.isAfter(after)) { // isAfter 判断是否晚于起点
                throw new BusinessException("单次执行时间必须晚于当前时间（北京时间）"); // 时间已过就报错，不悄悄改成明天
            }
            // withNano(0) 去掉纳秒，避免同一秒里因为小数位对不齐
            return runAt.withNano(0);
        }
        // Set.of 圆括号里是允许的频率；contains 判断传入值是不是其中之一
        if (!java.util.Set.of("DAILY", "WEEKDAYS", "WEEKLY").contains(frequency)) {
            throw new BusinessException("不支持的执行频率"); // 不在上面三种里就直接拒绝
        }
        // matches 的参数是正则：小时 00-23，分钟 00-59
        if (time == null || !time.matches("([01][0-9]|2[0-3]):[0-5][0-9]")) {
            throw new BusinessException("请选择有效的执行时间"); // 钟点为空或格式不是 HH:mm
        }
        // 每周执行必须指定 1 到 7 的星期
        if ("WEEKLY".equals(frequency) && (weekday == null || weekday < 1 || weekday > 7)) {
            throw new BusinessException("请选择每周执行的星期"); // 选了每周却没给星期
        }
        // 先拼出 after 当天的那个钟点，再一天一天往后试，最多试 8 天
        LocalDateTime candidate = after.toLocalDate().atTime(LocalTime.parse(time));
        for (int i = 0; i < 8; i++, candidate = candidate.plusDays(1)) { // i 只用来限次数，candidate 每轮往后加一天
            // getValue：周一是 1，周日是 7
            int day = candidate.getDayOfWeek().getValue();
            // 必须晚于 after；工作日频率只接受周一到周五；每周频率必须正好是选定的星期
            if (candidate.isAfter(after)
                    && (!"WEEKDAYS".equals(frequency) || day <= 5) // 工作日频率排除周六（6）和周日（7）
                    && (!"WEEKLY".equals(frequency) || day == weekday)) { // 每周频率必须正好落在选中的那天
                return candidate; // 找到第一个满足条件的日期就是下次执行时间
            }
        }
        throw new BusinessException("无法计算下次执行时间"); // 兜底：理论上 8 天内必有解
    }
}
