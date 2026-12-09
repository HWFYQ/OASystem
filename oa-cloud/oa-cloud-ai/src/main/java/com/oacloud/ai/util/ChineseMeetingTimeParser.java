package com.oacloud.ai.util;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 中文会议时段解析：把「今天下午3点到四点」这类口语换算成绝对日期与起止时刻。
 *
 * <p>为什么放在后端解析：模型经常只传「用户要预约会议」而不带 startTime/endTime，
 * 排期工具若再静默取第一个候选，就会把下午的会约到早上 9 点。这里做一次确定性兜底，
 * 让「用户原话里写明的时段」永远优先于候选排序。</p>
 *
 * <p>只处理会议预约场景需要的写法，解析不出完整时段就返回 null（调用方退回原逻辑）：
 * 日期支持今天/明天/后天/大后天/周几/下周几/yyyy-MM-dd/M月d日；时刻支持
 * 三点/3点/3点半/三点一刻/3:30/14时；范围支持 到/至/~/—/－。</p>
 */
public final class ChineseMeetingTimeParser {

    /** 单个时刻：可选修饰词（决定 12 小时制怎么换算成 24 小时制）+ 数字/中文数字 + 点或时 + 可选分钟/半/刻 */
    private static final String INSTANT = "(?:(凌晨|早上|早晨|上午|中午|下午|傍晚|晚上|晚间|夜里)\\s*)?"
            + "(\\d{1,2}|[一二三四五六七八九十两]{1,3})\\s*[点时]\\s*"
            + "(?:(半)|(\\d{1,2})\\s*分?|(一刻)|(三刻))?";
    /** 起止范围：两个时刻之间用「到/至/~/—」这类连接词 */
    private static final Pattern RANGE = Pattern.compile(
            INSTANT + "\\s*(?:到|至|~|—|–|－|-)\\s*" + INSTANT);

    /** 单个时刻（用户只说「下午3点」没说几点结束） */
    private static final Pattern SINGLE = Pattern.compile(INSTANT);
    /** 显式日期：yyyy-MM-dd 或 M月d日 */
    private static final Pattern ISO_DATE = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})");
    private static final Pattern CN_DATE = Pattern.compile("(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*[日号]");
    /** 周几：(下下|下|本|这)?周 或 星期 + 一二三四五六日天 */
    private static final Pattern WEEKDAY = Pattern.compile("(?:(下下|下|本|这)?周|星期)([一二三四五六日天])");

    /** 没写结束时间时的默认会议时长（分钟） */
    private static final int DEFAULT_MINUTES = 60;

    private ChineseMeetingTimeParser() {
    }

    /**
     * 解析结果：date 是会议所在日期，start/end 是绝对起止时刻（end 可能落在次日，用于跨零点）。
     */
    public record Range(LocalDate date, LocalDateTime start, LocalDateTime end) {
        /** 会议时长（分钟），供排期工具按真实时长去比对候选 */
        public int minutes() {
            return (int) Duration.between(start, end).toMinutes();
        }
    }

    /**
     * 从一句话里解析会议时段；解析不出（没写日期也没写时刻）返回 null。
     *
     * @param text  用户原话，null 或空直接返回 null
     * @param today 今天（由调用方传入，便于测试固定日期）
     */
    public static Range parse(String text, LocalDate today) {
        if (text == null || text.isBlank()) return null;
        // 先找起止范围：命中说明用户给了完整时段
        Matcher range = RANGE.matcher(text);
        LocalTime[] times = null;
        String firstPeriod = null;
        int firstHour = -1;
        // 结束时刻没写修饰词（「下午3点到四点」）= 继承前半段，跨零点时要按凌晨算
        boolean inheritedEnd = false;
        if (range.find()) {
            // RANGE 的分组编号：前半段占 1~6（1 修饰词、2 数字、3 半、4 分钟数、5 一刻、6 三刻），
            // 后半段顺延占 7~12（7 修饰词、8 数字、9 半、10 分钟数、11 一刻、12 三刻）
            firstPeriod = range.group(1);
            firstHour = number(range.group(2));
            inheritedEnd = range.group(7) == null; // 第 7 组（后半段修饰词）为空，说明「下午3点到四点」这种省略写法
            // 前半段带修饰词，后半段可省略
            times = new LocalTime[]{instant(range, 1, 2, 3, 4, 5, 6, null),        // 前半段：修饰词取第 1 组，无继承
                    instant(range, 7, 8, 9, 10, 11, 12, range.group(1))};          // 后半段：第 7 组为空时继承前半段修饰词
        } else {
            // 再退一步：只说了开始时刻（「下午3点的会」），默认开一小时
            Matcher single = SINGLE.matcher(text);
            if (single.find()) {
                firstPeriod = single.group(1);
                firstHour = number(single.group(2));
                LocalTime start = instant(single, 1, 2, 3, 4, 5, 6, null); // 单时刻分组编号同 RANGE 前半段，没有可继承的修饰词
                if (start != null) times = new LocalTime[]{start, start.plusMinutes(DEFAULT_MINUTES)};
            }
        }
        if (times == null || times[0] == null) return null;
        // 没写上午/下午且是清晨时段（「4点」）：大概率指下午，直接放弃解析交给模型换算，避免约到凌晨
        if (firstPeriod == null && firstHour >= 0 && firstHour <= 7) return null;
        LocalTime startTime = times[0];
        LocalTime endTime = times[1] == null ? startTime.plusMinutes(DEFAULT_MINUTES) : times[1];

        LocalDate date = date(text, today);
        LocalDateTime start = LocalDateTime.of(date, startTime);
        LocalDateTime end = LocalDateTime.of(date, endTime);
        // 结束早于开始：继承修饰词的情况先退回 12 小时制原值（「晚上11点到1点」= 23:00~次日01:00）
        if (inheritedEnd && !end.isAfter(start)) end = end.minusHours(12);
        // 仍然不晚于开始视为跨零点，结束顺延一天
        if (!end.isAfter(start)) end = end.plusDays(1);
        // 顺延后超过 8 小时基本是解析误会（凌晨 4 点已作为低置信度拦下），宁可不用
        if (Duration.between(start, end).toHours() > 8) return null;
        return new Range(date, start, end);
    }

    /**
     * 从正则匹配里取出一个时刻并换算成 24 小时制。
     *
     * @param periodOverride 后半段没写修饰词时继承前半段的修饰词，避免「下午3点到4点」变成 16:00→04:00
     */
    private static LocalTime instant(Matcher matcher, int periodGroup, int hourGroup, int halfGroup,
                                     int minuteGroup, int quarterGroup, int threeQuarterGroup, String periodOverride) {
        int hour;
        try {
            hour = number(matcher.group(hourGroup));
        } catch (Exception exception) {
            return null;
        }
        if (hour < 0 || hour > 24) return null;
        int minute = 0;
        if (matcher.group(halfGroup) != null) minute = 30;
        else if (matcher.group(minuteGroup) != null) minute = number(matcher.group(minuteGroup));
        else if (matcher.group(quarterGroup) != null) minute = 15;
        else if (matcher.group(threeQuarterGroup) != null) minute = 45;
        if (minute < 0 || minute > 59) return null;
        String period = matcher.group(periodGroup) != null ? matcher.group(periodGroup) : periodOverride;
        int resolved = to24Hour(hour, period);
        // 24 点归一成次日零点；分钟保持原值
        if (resolved == 24) return LocalTime.MIDNIGHT.plusMinutes(minute);
        return LocalTime.of(resolved, minute);
    }

    /** 12 小时制转 24 小时制：下午/晚上加 12，凌晨 12 点归零，中午 12 点保持 12 */
    private static int to24Hour(int hour, String period) {
        if (period == null || period.isBlank()) return hour;
        return switch (period) {
            // 凌晨 12 点是零点，凌晨 1 点仍是 1 点
            case "凌晨" -> hour == 12 ? 0 : hour;
            // 中午 1 点算 13 点，中午 12 点仍是 12 点
            case "中午" -> hour < 6 ? hour + 12 : hour;
            // 下午/傍晚/晚上：1~11 点加 12；12 点保持（下午 12 点 = 正午）
            case "下午", "傍晚", "晚上", "晚间", "夜里" -> hour < 12 ? hour + 12 : hour;
            // 早上/上午保持原值
            default -> hour;
        };
    }

    /** 解析日期：显式日期 > 相对日 > 周几 > 今天 */
    private static LocalDate date(String text, LocalDate today) {
        Matcher iso = ISO_DATE.matcher(text);
        if (iso.find()) {
            try {
                return LocalDate.of(number(iso.group(1)), number(iso.group(2)), number(iso.group(3)));
            } catch (Exception ignored) {
                // 非法日期继续尝试其它写法
            }
        }
        Matcher cn = CN_DATE.matcher(text);
        if (cn.find()) {
            try {
                return LocalDate.of(today.getYear(), number(cn.group(1)), number(cn.group(2)));
            } catch (Exception ignored) {
                // 同上
            }
        }
        if (text.contains("大后天")) return today.plusDays(3);
        if (text.contains("后天")) return today.plusDays(2);
        if (text.contains("明天") || text.contains("明日")) return today.plusDays(1);
        if (text.contains("今天") || text.contains("今日")) return today;
        Matcher week = WEEKDAY.matcher(text);
        if (week.find()) {
            LocalDate monday = today.with(DayOfWeek.MONDAY);
            int offset = weekdayOffset(week.group(2));
            // 本周一 + 偏移；「下周/下下周」再顺延整周
            int weeks = switch (String.valueOf(week.group(1))) {
                case "下" -> 1;
                case "下下" -> 2;
                default -> 0;
            };
            return monday.plusWeeks(weeks).plusDays(offset);
        }
        return today;
    }

    /** 周几转偏移：周一为 0，周日为 6 */
    private static int weekdayOffset(String name) {
        return switch (name) {
            case "一" -> 0;
            case "二" -> 1;
            case "三" -> 2;
            case "四" -> 3;
            case "五" -> 4;
            case "六" -> 5;
            default -> 6;
        };
    }

    /** 数字解析：阿拉伯数字直接转，中文数字支持「三/十二/二十三/两」 */
    private static int number(String text) {
        String value = text.trim();
        if (value.chars().allMatch(Character::isDigit)) return Integer.parseInt(value);
        int ten = value.indexOf('十');
        if (ten < 0) return digit(value.charAt(0));
        int high = ten == 0 ? 1 : digit(value.charAt(ten - 1));
        int low = ten == value.length() - 1 ? 0 : digit(value.charAt(ten + 1));
        return high * 10 + low;
    }

    /** 单个中文数字字符转数值 */
    private static int digit(char one) {
        return switch (one) {
            case '一' -> 1;
            case '二', '两' -> 2;
            case '三' -> 3;
            case '四' -> 4;
            case '五' -> 5;
            case '六' -> 6;
            case '七' -> 7;
            case '八' -> 8;
            case '九' -> 9;
            default -> 0;
        };
    }
}
