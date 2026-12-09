package com.oacloud.ai.util;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把模型回答里的会议事实校正成动作参数里的真实值。
 *
 * <p>为什么需要：确认卡片上的时间来自后端参数（准确），但正文是模型自己写的，
 * 实测出现过「参数 15:00-16:00、正文写成 13:00-15:00」以及「还没确认就报出会议号」。
 * 事实必须以后端为唯一来源，这里在落库前按待确认动作的参数纠正一遍。</p>
 */
public final class MeetingFactCorrector {

    /** 时刻区间：13:00至15:00 / 13：00 - 15:00 / 13:00 到 15:00；前后断言排除 15:00:00 这类带秒时间戳 */
    private static final Pattern RANGE = Pattern.compile(
            "(?<![\\d:：])(\\d{1,2})\\s*[:：]\\s*(\\d{2})(?!\\s*[:：]\\s*\\d)\\s*(?:分)?\\s*" // 前半段：小时:分钟，前后断言保证不是 15:00:00 这种带秒的时间
                    + "(?:至|到|~|—|–|-)\\s*(?<![\\d:：])(\\d{1,2})\\s*[:：]\\s*(\\d{2})(?!\\s*[:：]\\s*\\d)"); // 后半段：连接词（至/到/~/-）+ 小时:分钟
    /** 会议号：会议号 OA-20261208-XXXX / 会议号为 OA-… */
    private static final Pattern MEETING_NO = Pattern.compile("会议号\\s*[为是]?\\s*([A-Za-z0-9][A-Za-z0-9-]{5,})"); // 括号捕获组是会议号本体，至少 6 位字母数字
    /** 正文里的时刻统一显示到分钟 */
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm"); // HH 是 24 小时制，mm 是两位分钟

    private MeetingFactCorrector() { // 纯静态工具类，私有构造禁止 new
    }

    /**
     * 校正正文：把与参数不一致的时刻区间换成参数的起止时间；尚未创建时去掉编造的会议号。
     *
     * @param text      模型回答正文
     * @param startTime 动作参数里的开始时间（yyyy-MM-dd HH:mm[:ss]），解析不了就原样返回
     * @param endTime   动作参数里的结束时间
     */
    public static String correct(String text, String startTime, String endTime) {
        if (text == null || text.isBlank()) return text; // 正文为空没什么可改的，原样返回
        LocalTime start = clock(startTime); // 从参数里取出开始时刻，格式不对会是 null
        LocalTime end = clock(endTime); // 取出结束时刻
        if (start == null || end == null) return text; // 参数时间都解析不了，就放弃校正，宁可不动
        String expected = start.format(CLOCK) + " 至 " + end.format(CLOCK); // 拼出正文里应该出现的正确写法，例如「15:00 至 16:00」

        // ① 时刻区间：只在正文只出现一个区间时替换。
        // 出现多个说明正文还提到了别的会议（如冲突会议），直接改会篡改事实，宁可不动。
        String corrected = text;
        Matcher count = RANGE.matcher(text); // 用区间正则去正文里数一数有几个时间区间
        int total = 0; // 命中的区间个数
        while (count.find()) total++; // find() 每调用一次往后找下一个匹配
        if (total == 1) { // 只有一个区间才敢替换
            Matcher one = RANGE.matcher(text); // 重新匹配一次，准备逐段替换
            StringBuffer replaced = new StringBuffer(); // 存放替换后的结果，StringBuffer 是因为 Matcher 要求可变字符串
            while (one.find()) one.appendReplacement(replaced, Matcher.quoteReplacement(expected)); // quoteReplacement 把替换文本里的 $ \ 转义，避免被当成正则引用
            one.appendTail(replaced); // 把最后一段匹配之后的尾巴补回来
            corrected = replaced.toString(); // 得到替换完成的正文
        }

        // ② 会议号：动作还是待确认状态，说明会议尚未创建，正文里的会议号一定是模型编的
        Matcher meetingNo = MEETING_NO.matcher(corrected); // 在正文里找「会议号 XXX」
        StringBuffer withoutNo = new StringBuffer(); // 替换后的结果
        while (meetingNo.find()) { // 可能有多处，逐个替换
            meetingNo.appendReplacement(withoutNo, Matcher.quoteReplacement("会议号（确认后由系统生成）")); // 换成固定提示，等系统真正建会后再回填
        }
        meetingNo.appendTail(withoutNo); // 补上剩余原文
        return withoutNo.toString(); // 返回校正后的正文
    }

    /** 从 yyyy-MM-dd HH:mm[:ss] 里取时刻；格式不对返回 null，由调用方跳过校正 */
    private static LocalTime clock(String value) {
        String text = value == null ? "" : value.trim(); // null 当空串处理，其它去掉首尾空格
        if (text.length() < 16) return null; // 至少要有「yyyy-MM-dd HH:mm」16 位，不够就解析不了
        try { // 解析失败会抛异常，这里统一转成 null
            return LocalDateTime.parse(text.substring(0, 16).replace(' ', 'T')).toLocalTime(); // 取前 16 位，空格换成 T 符合 ISO 格式，再只取时刻部分
        } catch (Exception exception) { // exception 是被吞掉的解析异常
            return null; // 告诉调用方「这个时间我没法解析」
        }
    }
}
