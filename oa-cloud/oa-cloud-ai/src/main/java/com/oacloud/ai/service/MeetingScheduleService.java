package com.oacloud.ai.service;

import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 会议共同空闲排期。
 *
 * <p>解决的问题：用户说「帮我约张三李四下周三下午开会」，原本需要自己翻日历找空档。
 * 本服务把参会人已有会议与目标会议室的占用全部取出来，按 30 分钟网格扫描工作时间，
 * 算出所有人都在场的窗口，给出前几个候选。用户确认后仍走原有建会工具，
 * 这里只负责算时间，不直接写库。</p>
 *
 * <p>判断口径：参会人自己主持或参与的会议都算占用；会议室被任何会议占用都算不可用。
 * 已取消的会议不参与占用计算。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MeetingScheduleService {

    // 日期格式：查询会议服务和展示候选日期都用 yyyy-MM-dd
    /** 只带日期的格式，用于按天逐个扫描候选时段 */
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    // 时段格式：候选起止时间展示到分钟，避免出现「09:00:00」这种冗余秒
    private static final DateTimeFormatter SLOT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    /** 扫描步长：30 分钟符合国内会议习惯，也避免候选过于零碎 */
    private static final int STEP_MINUTES = 30;
    /** 上午与下午两段工作时间，午休不计入候选 */
    /** 上午工作时段起点 09:00 */
    private static final LocalTime MORNING_START = LocalTime.of(9, 0);
    /** 上午工作时段终点 12:00（之后午休，不排会） */
    private static final LocalTime MORNING_END = LocalTime.of(12, 0);
    /** 下午工作时段起点 13:30 */
    private static final LocalTime AFTERNOON_START = LocalTime.of(13, 30);
    /** 下午工作时段终点 18:00（下班后不排会） */
    private static final LocalTime AFTERNOON_END = LocalTime.of(18, 0);
    // 最多向后看 14 天：再远的会议安排还不稳定，排出来也容易变
    private static final int MAX_DAYS = 14;
    // 只给 5 个候选：再多用户也不会细看，反而增加选择成本
    private static final int MAX_CANDIDATES = 5;

    /** 业务服务内部客户端：取参会人日程、会议室占用、部门成员 */
    private final OaInternalClient client;
    /** 权限校验：空闲时段查询按 ai:chat，预约会议按 meeting:create */
    private final PermissionGuard permissionGuard;
    /** 直接查库：补查会议表已有占用，避免与外部创建的数据冲突 */
    private final JdbcTemplate jdbc;

    /**
     * 为当前用户和参会人找共同空闲的会议时段，按天逐个扫描并返回前几个候选。
     *
     * @param participantIds 参会人用户ID，可空（只查自己和会议室）
     * @param dateFrom       起始日期 yyyy-MM-dd，空则从明天开始
     * @param dateTo         结束日期 yyyy-MM-dd，空则起始日后 6 天
     * @param durationMinutes 会议时长，默认 60 分钟
     * @param roomId         指定会议室编号，可空（线上会议或不限定会议室）
     */
    public Map<String, Object> suggest(Long userId, List<Long> participantIds, String dateFrom, String dateTo,
                                       Integer durationMinutes, Long roomId) {
        permissionGuard.require(userId, "meeting:assistant");

        // 时长默认 60 分钟，并限制在 15 分钟到 8 小时：太短没有意义，太长基本都是全天会
        int duration = durationMinutes == null ? 60 : Math.max(15, Math.min(durationMinutes, 480));
        // 起始日默认明天（当天往往来不及约），结束日默认起始日后 6 天，正好覆盖一周
        LocalDate from = parseDate(dateFrom, LocalDate.now().plusDays(1));
        LocalDate to = parseDate(dateTo, from.plusDays(6));
        if (to.isBefore(from)) to = from;
        // 跨度超过 14 天就把结束日收到起始日 +14 天，避免一次扫描太多天拖慢接口
        if (Duration.between(from.atStartOfDay(), to.atStartOfDay()).toDays() > MAX_DAYS) {
            to = from.plusDays(MAX_DAYS);
        }

        // 参会人集合用 LinkedHashSet：本人必到，重复传入的 ID 去重，同时保留传入顺序便于展示
        Set<Long> people = new LinkedHashSet<>();
        people.add(userId);
        // 过滤无效 ID（模型可能传 null 或 0），其余逐个并入集合
        if (participantIds != null) {
            for (Long id : participantIds) if (id != null && id > 0) people.add(id);
        }

        // 先一次性取回区间内所有相关会议，再在内存里按人摊平成占用区间，避免逐个参会人查库
        Busy busy = busy(userId, from, to, people, roomId);
        Map<Long, List<Interval>> busyByUser = busy.byUser();
        List<Interval> roomBusy = busy.roomBusy();
        List<Map<String, Object>> conflictMeetings = busy.meetings();

        List<Map<String, Object>> candidates = new ArrayList<>();
        LocalDate cursor = from;
        // 周末不排会；从起始日逐天往后扫，凑够 5 个候选就停
        while (!cursor.isAfter(to) && candidates.size() < MAX_CANDIDATES) {
            if (cursor.getDayOfWeek() != DayOfWeek.SATURDAY && cursor.getDayOfWeek() != DayOfWeek.SUNDAY) {
                scanDay(cursor, duration, busyByUser, roomBusy, roomId != null, candidates);
            }
            cursor = cursor.plusDays(1);
        }

        // 键 durationMinutes：实际采用的时长；dateRange：本次扫描的日期范围，便于前端提示
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("durationMinutes", duration);
        result.put("dateRange", from.format(DAY) + " 至 " + to.format(DAY));
        // 键 participants：展示用姓名（查不到回退「用户+编号」）；键 candidates：按时间升序的候选时段
        result.put("participants", participants(people));
        result.put("candidates", candidates);
        // 键 busyCount/busyMeetings：与参会人冲突的会议总数及前 20 条，用来解释「为什么没排上」
        result.put("busyCount", conflictMeetings.size());
        // 忙会议只回前 20 条：前端只用来解释「为什么没空」，不需要全量
        result.put("busyMeetings", conflictMeetings.size() > 20 ? conflictMeetings.subList(0, 20) : conflictMeetings);
        if (candidates.isEmpty()) {
            result.put("notice", "所选范围内所有人的工作时间都已被占用，建议放宽日期范围或改用线上会议。");
        }
        return result;
    }

    /**
     * 只校验一个指定时段是否所有人都空闲，不枚举候选。
     *
     * <p>用户已经写明了「今天下午3点到4点」，就直接查这个区间：suggest 只返回前 5 个候选，
     * 从早上 9 点开始扫描很容易在 11 点就凑满，用来校验下午的时段会误判成不可用。</p>
     *
     * @return available 是否可排、conflicts 冲突会议清单、roomConflict 是否为会议室被占
     */
    public Map<String, Object> checkSlot(Long userId, List<Long> participantIds, LocalDateTime start,
                                         LocalDateTime end, Long roomId) {
        permissionGuard.require(userId, "meeting:assistant");
        if (start == null || end == null || !end.isAfter(start)) throw new BusinessException("会议时段不合法");
        // 参会人集合：本人必到，重复 ID 去重
        Set<Long> people = new LinkedHashSet<>();
        people.add(userId);
        if (participantIds != null) {
            for (Long id : participantIds) if (id != null && id > 0) people.add(id);
        }
        // 只取这一天（跨零点的会顺带取到次日）的会议，摊平成占用区间
        Busy busy = busy(userId, start.toLocalDate(), end.toLocalDate(), people, roomId);
        // 与人冲突的会议：hit 与 meetings 同序，按下标对应取展示信息
        List<Map<String, Object>> conflicts = new ArrayList<>();
        for (int index = 0; index < busy.hit().size(); index++) {
            Interval interval = busy.hit().get(index);
            // 左闭右开重叠判断：候选开始早于会议结束、且候选结束晚于会议开始，即算冲突
            if (start.isBefore(interval.end()) && end.isAfter(interval.start())) conflicts.add(busy.meetings().get(index));
        }
        // 只有指定了会议室才校验会议室占用（线上会议 roomId 为空，不看会议室）
        boolean roomConflict = roomId != null && overlaps(busy.roomBusy(), start, end);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("available", conflicts.isEmpty() && !roomConflict);
        result.put("conflicts", conflicts);
        result.put("roomConflict", roomConflict);
        result.put("participants", participants(people));
        return result;
    }

    /** 占用区间快照：按人摊平的忙区间、会议室忙区间、命中参会人的会议区间及其展示信息（两张清单同序） */
    private record Busy(Map<Long, List<Interval>> byUser, List<Interval> roomBusy,
                        List<Interval> hit, List<Map<String, Object>> meetings) {
    }

    /** 取区间内会议并按人摊平成占用区间：suggest 与 checkSlot 共用同一套口径 */
    private Busy busy(Long userId, LocalDate from, LocalDate to, Set<Long> people, Long roomId) {
        List<Map<String, Object>> meetings = loadMeetings(userId, from, to);
        Map<Long, List<Interval>> busyByUser = new LinkedHashMap<>();
        for (Long person : people) busyByUser.put(person, new ArrayList<>());
        List<Interval> roomBusy = new ArrayList<>();
        List<Interval> hit = new ArrayList<>();
        List<Map<String, Object>> hits = new ArrayList<>();
        for (Map<String, Object> meeting : meetings) {
            // 已取消（CANCELLED）的会议不再占用时间；时间解析失败的脏数据也跳过
            if ("CANCELLED".equalsIgnoreCase(Objects.toString(meeting.get("status"), ""))) continue;
            Interval interval = interval(meeting);
            if (interval == null) continue;
            Object room = meeting.get("roomId");
            // 指定了会议室时只统计该会议室自己的占用；roomId 为空表示线上会议，不校验会议室
            if (roomId != null && room != null && String.valueOf(roomId).equals(String.valueOf(room))) {
                roomBusy.add(interval);
            }
            Long host = toLong(meeting.get("hostUserId"));
            List<Long> invited = ids(meeting.get("participantIds"));
            boolean mine = false;
            // 主持人或受邀人都算「这个人的会」，mine 用来统计与本次参会人相关的忙会议数
            for (Long person : people) {
                if (person.equals(host) || invited.contains(person)) {
                    busyByUser.get(person).add(interval);
                    mine = true;
                }
            }
            if (mine) {
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("theme", Objects.toString(meeting.get("theme"), ""));
                one.put("startTime", interval.start().format(SLOT));
                one.put("endTime", interval.end().format(SLOT));
                hit.add(interval);
                hits.add(one);
            }
        }
        return new Busy(busyByUser, roomBusy, hit, hits);
    }

    /**
     * 取区间内的会议日程。
     *
     * <p>优先走会议服务，拿到的是带权限过滤的完整视图；会议服务不可用时退回直连
     * 会议表读取（本模块与会议模块同库）。退路只取时间、参会人、会议室这几个排期必需字段，
     * 不涉及会议内容，因此不会带出越权信息。</p>
     */
    private List<Map<String, Object>> loadMeetings(Long userId, LocalDate from, LocalDate to) {
        try {
            // 优先走会议服务，返回带权限过滤的完整视图；一次最多取 100 场，两周区间正常够用
            List<Map<String, Object>> list = client.meetingPage(userId, null, from.format(DAY), to.format(DAY), 100);
            if (list != null) return list;
        } catch (Exception exception) {
            log.warn("会议服务不可用，改为直连会议表排期：{}", exception.getMessage());
        }
        try {
            // 会议服务不可用时直连会议表（同库），只取排期必需字段，不涉及会议内容，不会越权；
            // start_time < 结束日次日零点 AND end_time > 起始日零点：左闭右开，跨天会议也能查出来；
            // 两个 ? 依次对应这两个时间边界
            return jdbc.queryForList(
                    "SELECT meeting_id AS id, theme, host_user_id AS hostUserId, participant_ids AS participantIds, "
                            + "room_id AS roomId, status, start_time AS startTime, end_time AS endTime "
                            + "FROM aoa_meeting "
                            + "WHERE is_deleted = 0 AND status <> 'CANCELLED' "
                            + "AND start_time < ? AND end_time > ? "
                            + "ORDER BY start_time",
                    to.plusDays(1).atStartOfDay(), from.atStartOfDay());
        } catch (Exception exception) {
            throw new BusinessException("读取会议日程失败：" + Objects.toString(exception.getMessage(), "会议表不可读"));
        }
    }

    /** 扫一天：按上午/下午两段、30 分钟步长滑动，能放下整场会就记一个候选 */
    private void scanDay(LocalDate day, int duration, Map<Long, List<Interval>> busyByUser,
                         List<Interval> roomBusy, boolean needRoom, List<Map<String, Object>> candidates) {
        // 上午 9:00-12:00、下午 13:30-18:00 两个窗口，午休 12:00-13:30 不排会
        List<Interval> windows = List.of(
                new Interval(day.atTime(MORNING_START), day.atTime(MORNING_END)),
                new Interval(day.atTime(AFTERNOON_START), day.atTime(AFTERNOON_END)));

        for (Interval window : windows) {
            // 起点按 30 分钟滑动，且会议结束不能超过窗口末（窗口右端不含）
            for (LocalDateTime start = window.start();
                 !start.plusMinutes(duration).isAfter(window.end());
                 start = start.plusMinutes(STEP_MINUTES)) {
                // 以 start 为起点、duration 为长度得到左闭右开区间 [start, end)，再检查每个人和会议室是否都空闲
                LocalDateTime end = start.plusMinutes(duration);
                if (!free(busyByUser, start, end)) continue;
                // 指定了会议室时，会议室本身也必须该时段空闲
                if (needRoom && overlaps(roomBusy, start, end)) continue;

                Map<String, Object> candidate = new LinkedHashMap<>();
                candidate.put("date", day.format(DAY));
                // startTime/endTime 给前端展示到分钟；start/end 带秒，直接传给建会工具
                candidate.put("startTime", start.format(SLOT));
                candidate.put("endTime", end.format(SLOT));
                candidate.put("start", start.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
                candidate.put("end", end.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
                // roomAvailable 只是给模型/前端看的文案：要会议室说「该时段空闲」，线上会议说「未指定」
                candidate.put("roomAvailable", needRoom ? "会议室该时段空闲" : "未指定会议室");
                candidates.add(candidate);
                if (candidates.size() >= MAX_CANDIDATES) return;
            }
        }
    }

    /** 所有人都空闲才算可用：任何一个人有重叠会议就换下一个时间点 */
    private boolean free(Map<Long, List<Interval>> busyByUser, LocalDateTime start, LocalDateTime end) {
        for (List<Interval> intervals : busyByUser.values()) {
            if (overlaps(intervals, start, end)) return false;
        }
        return true;
    }

    /**
     * 判断候选时段与已有会议是否重叠：左闭右开，前一场的结束正好等于后一场的开始不算冲突，
     * 因此 9:00-10:00 和 10:00-11:00 可以连着排。
     */
    private boolean overlaps(List<Interval> intervals, LocalDateTime start, LocalDateTime end) {
        for (Interval interval : intervals) {
            if (start.isBefore(interval.end()) && end.isAfter(interval.start())) return true;
        }
        return false;
    }

    /** 参会人展示信息：查不到姓名的就只显示编号，不编造名字 */
    private List<Map<String, Object>> participants(Set<Long> people) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Long person : people) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("userId", person);
            try {
                List<String> names = jdbc.queryForList(
                        "SELECT user_realname FROM aoa_user WHERE user_id=?", String.class, person);
                // ? 是 userId；查不到姓名就显示「用户+编号」，不编造名字
                one.put("name", names.isEmpty() ? "用户" + person : names.get(0));
            } catch (Exception exception) {
                one.put("name", "用户" + person);
            }
            list.add(one);
        }
        return list;
    }

    // ==================== 解析工具 ====================

    /** 把一条会议记录转成时间区间；起止时间缺失或结束不晚于开始的脏数据返回 null，调用方直接忽略。 */
    private Interval interval(Map<String, Object> meeting) {
        try {
            LocalDateTime start = toDateTime(meeting.get("startTime"));
            LocalDateTime end = toDateTime(meeting.get("endTime"));
            // 结束不晚于开始的记录没法占用时间，返回 null 让调用方跳过
            if (start == null || end == null || !end.isAfter(start)) return null;
            return new Interval(start, end);
        } catch (Exception exception) {
            return null;
        }
    }

    /**
     * 兼容 Timestamp、java.util.Date 和字符串三种时间形态，统一转成本地时间。
     * 日期按服务器默认时区解释；解析失败返回 null，不因一条脏时间让整次排期报错。
     */
    private LocalDateTime toDateTime(Object value) {
        if (value == null) return null;
        if (value instanceof LocalDateTime local) return local;
        if (value instanceof java.sql.Timestamp timestamp) return timestamp.toLocalDateTime();
        // Timestamp/LocalDateTime 直接取本地值；Date 只带瞬时点，按服务器默认时区换算成本地时间
        if (value instanceof java.util.Date date) return LocalDateTime.ofInstant(date.toInstant(), ZoneId.systemDefault());
        String text = value.toString().replace(' ', 'T');
        // 字符串可能只有到分钟（16 位），补上秒再按 LocalDateTime 解析
        if (text.length() == 16) text = text + ":00";
        try {
            return LocalDateTime.parse(text);
        } catch (Exception exception) {
            return null;
        }
    }

    /** 参与人可能是 JSON 字符串或数组，两种都要能吃下 */
    private List<Long> ids(Object raw) {
        List<Long> list = new ArrayList<>();
        if (raw == null) return list;
        if (raw instanceof List<?> values) {
            for (Object value : values) {
                Long id = toLong(value);
                if (id != null) list.add(id);
            }
            return list;
        }
        try {
            // 参会人字段是 JSON 数组字符串：先解析成数组，再逐个转成 Long，非数字跳过
            for (Object value : com.alibaba.fastjson2.JSON.parseArray(raw.toString())) {
                Long id = toLong(value);
                if (id != null) list.add(id);
            }
        } catch (Exception exception) {
            // JSON 解析失败时按逗号裸串兜底：先去掉方括号和引号，再 split
            for (String part : raw.toString().replaceAll("[\\[\\]\"]", "").split(",")) {
                Long id = toLong(part);
                if (id != null) list.add(id);
            }
        }
        return list;
    }

    /** 参会人/主持人编号可能是数字或字符串，统一转 Long；空值、非数字返回 null，调用方按「不是本人」跳过。 */
    private Long toLong(Object value) {
        try { return value == null ? null : Long.parseLong(String.valueOf(value).trim()); }
        catch (Exception exception) { return null; }
    }

    /** 解析 yyyy-MM-dd 日期；为空用兜底日期，格式不对直接提示正确格式。 */
    private LocalDate parseDate(String text, LocalDate fallback) {
        if (text == null || text.isBlank()) return fallback;
        try {
            // 入参约定 yyyy-MM-dd，按 ISO 日期解析；trim 去掉用户多打的空格，格式不符直接抛异常提示正确写法
            return LocalDate.parse(text.trim());
        } catch (Exception exception) {
            throw new BusinessException("日期格式应为 yyyy-MM-dd，收到：" + text);
        }
    }

    /** 一个左闭右开的时间区间：start 含、end 不含，正好相邻的两场会不算重叠。 */
    private record Interval(LocalDateTime start, LocalDateTime end) { }
}
