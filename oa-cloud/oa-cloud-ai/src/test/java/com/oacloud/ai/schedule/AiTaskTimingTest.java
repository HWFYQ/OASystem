package com.oacloud.ai.schedule;

import com.oacloud.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import static org.junit.jupiter.api.Assertions.*;

/** 定时任务「下一次执行时间」的推算：每日、工作日、每周、一次性在跨天、跨月、跨年、跳周末时的落点，以及非法参数校验。 */
class AiTaskTimingTest {
    // 断言里直接写 ISO 字符串比 LocalDateTime.of(...) 好读，这里只做解析
    private LocalDateTime at(String value) { return LocalDateTime.parse(value); }

    @Test void dailyMovesPastAnAlreadyReachedSlot() {
        // 起点正好等于当天 09:00，等于这个点也算已过，下一次要顺延到 11-01
        assertEquals(at("2026-11-01T09:00:00"), AiTaskTiming.next("DAILY", "09:00", null, null, at("2026-10-31T09:00:00")));
    }

    @Test void weekdaysSkipWeekendAndCrossMonth() {
        // 10-30 是周五 10:00，已过 09:00，跳过周末落到 11-02 周一
        assertEquals(at("2026-11-02T09:00:00"), AiTaskTiming.next("WEEKDAYS", "09:00", null, null, at("2026-10-30T10:00:00")));
        // 10-31 是周六 08:00，当天本来就不排班，同样落到周一
        assertEquals(at("2026-11-02T09:00:00"), AiTaskTiming.next("WEEKDAYS", "09:00", null, null, at("2026-10-31T08:00:00")));
    }

    @Test void weeklySupportsSundayAndSkipsMissedSlot() {
        // 每周日 09:00（ISO 周几 7）：从周六 22:00 往后最近一次是 11-01 周日
        assertEquals(at("2026-11-01T09:00:00"), AiTaskTiming.next("WEEKLY", "09:00", 7, null, at("2026-10-31T22:00:00")));
        // 起点正好是本次执行时刻，也要顺延整整一周到 11-08
        assertEquals(at("2026-11-08T09:00:00"), AiTaskTiming.next("WEEKLY", "09:00", 7, null, at("2026-11-01T09:00:00")));
    }

    @Test void yearBoundaryAndLaterToday() {
        // 每日 00:00，从 12-31 23:59:59 起算要跨年
        assertEquals(at("2027-01-01T00:00:00"), AiTaskTiming.next("DAILY", "00:00", null, null, at("2026-12-31T23:59:59")));
        // 当天 23:00 还没到，仍是今天，不能顺延
        assertEquals(at("2026-10-31T23:00:00"), AiTaskTiming.next("DAILY", "23:00", null, null, at("2026-10-31T22:00:00")));
    }

    @Test void onceRequiresFutureDateAndRecurringRequiresValidTime() {
        // ONCE 必须给未来时间：等于当前时刻也不行，没给更不行
        assertThrows(BusinessException.class, () -> AiTaskTiming.next("ONCE", null, null, at("2026-10-31T09:00:00"), at("2026-10-31T09:00:00")));
        assertThrows(BusinessException.class, () -> AiTaskTiming.next("ONCE", null, null, null, at("2026-10-31T09:00:00")));
        // 25:00 和周日 0 都是非法取值，应当报错而不是静默纠正
        assertThrows(BusinessException.class, () -> AiTaskTiming.next("DAILY", "25:00", null, null, at("2026-10-31T09:00:00")));
        assertThrows(BusinessException.class, () -> AiTaskTiming.next("WEEKLY", "09:00", 0, null, at("2026-10-31T09:00:00")));
    }
}
