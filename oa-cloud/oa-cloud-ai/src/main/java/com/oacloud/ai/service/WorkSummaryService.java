package com.oacloud.ai.service;

import com.oacloud.ai.support.ProcessNames;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 工作周报 / 月报自动汇总。
 *
 * <p>与「让模型自己写周报」的区别：本服务先把用户在这段时间里真实发生过的
 * 考勤、任务、流程、会议数据从库里取出来做成结构化统计，再把统计交给模型组织语言。
 * 模型只负责措辞，数字、事项、金额全部来自数据库，杜绝编造。</p>
 *
 * <p>统计口径统一使用 {@code aoa_attends}、{@code aoa_task}、{@code aoa_process}、
 * {@code aoa_meeting} 四张表，与各模块列表页保持同源，避免"周报写的和人看到的不一致"。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkSummaryService {

    /** 只带日期的格式，用于周期区间文本（如「2026-01-05 至 2026-01-11」） */
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    // 单个维度最多带出的明细条数（任务、流程、会议共用）：30 条足够模型写正文，再多会把响应和篇幅撑爆
    private static final int MAX_TASKS = 30;

    /** 直接查库：按周期统计任务/流程/会议数据（只读） */
    private final JdbcTemplate jdbc;
    /** 权限校验：周报需要 ai:summarize 权限 */
    private final PermissionGuard permissionGuard;
    /** 一次性文本生成：把统计数据交给模型写成周报正文 */
    private final AiCompletionService completionService;

    /** 统计周期：起止日期在解析时就定死，后续所有查询都用同一对日期，不会跨天漂移 */
    public record Period(String code, String label, LocalDate start, LocalDate end) {
        /** 拼成「2026-01-05 至 2026-01-11」的区间文本，前端标题和模型提示词直接复用 */
        public String range() { return start.format(DAY) + " 至 " + end.format(DAY); }
        /** 周期总天数：ChronoUnit.DAYS.between 只算首尾相差，起止两天都要算进去，所以 +1 */
        public int days() { return (int) (ChronoUnit.DAYS.between(start, end) + 1); }
    }

    /**
     * 解析周期编码。只认固定这几种相对周期，避免让模型自由发挥日期：
     * THIS_WEEK / LAST_WEEK / THIS_MONTH / LAST_MONTH / LAST_7_DAYS，其余（含 null、空串、拼错）一律按本周处理。
     */
    public Period resolve(String code) {
        LocalDate today = LocalDate.now();
        // 编码先归一化再匹配：null 当空串（走默认分支）、去掉首尾空格、统一转大写，兼容前端传 "last_week" 这类写法
        String key = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        return switch (key) {
            case "LAST_WEEK" -> {
                // 上周一：先把今天落到本周一，再往前推一周；上周日就是周一 + 6 天
                LocalDate monday = today.with(DayOfWeek.MONDAY).minusWeeks(1);
                yield new Period("LAST_WEEK", "上周工作周报", monday, monday.plusDays(6));
            }
            // 本月只统计到「今天」，不含未来日期，否则月底之前的出勤天数会显得很少
            case "THIS_MONTH" -> new Period("THIS_MONTH", "本月工作月报",
                    today.withDayOfMonth(1), today);
            case "LAST_MONTH" -> {
                // 上月 1 号到上月最后一天；lengthOfMonth() 自动处理 28/29/30/31 天，不用手写月份天数
                LocalDate first = today.minusMonths(1).withDayOfMonth(1);
                yield new Period("LAST_MONTH", "上月工作月报", first, first.withDayOfMonth(first.lengthOfMonth()));
            }
            // 近七天含今天，所以从 6 天前算起，首尾正好 7 天
            case "LAST_7_DAYS" -> new Period("LAST_7_DAYS", "近七天工作小结", today.minusDays(6), today);
            // 兜底也按本周：周一至今，而不是整周，未来几天不参与统计
            default -> new Period("THIS_WEEK", "本周工作周报", today.with(DayOfWeek.MONDAY), today);
        };
    }

    /** 只出统计不出正文：前端可用它先画出数据卡片，用户确认后再生成文字 */
    public Map<String, Object> collect(Long userId, String code) {
        // 入口先做权限校验（无权限直接抛业务异常），再解析周期，避免没权限的人借这个接口试探数据
        requireAccess(userId);
        Period period = resolve(code);
        return collect(userId, period);
    }

    /** 生成完整周报：统计 + 模型正文。正文失败不影响统计结果返回 */
    public Map<String, Object> generate(Long userId, String code) {
        requireAccess(userId);
        Period period = resolve(code);
        Map<String, Object> stats = collect(userId, period);

        Map<String, Object> result = new LinkedHashMap<>(stats);
        // 统计结果先复制进 result 再追加正文：后面模型失败时只换 content/aiGenerated，已有数字字段原样保留
        try {
            result.put("content", compose(period, stats));
            result.put("aiGenerated", true);
        } catch (Exception exception) {
            // 降级：模型超时或没配密钥时不让接口失败，改用模板正文，并把 aiGenerated 标成 false 给前端提示
            log.warn("周报正文生成失败 userId={} period={}", userId, period.code(), exception);
            result.put("content", fallbackText(period, stats));
            result.put("aiGenerated", false);
            result.put("notice", "AI 正文生成失败，已按统计结果输出模板版周报");
        }
        return result;
    }

    /**
     * 真正取数的入口：五个维度各查一次数据库，再拼成一份可直接转 JSON 的统计字典。
     * 全部用 LinkedHashMap，保证返回给前端的字段顺序固定，卡片不会每次刷新换位置。
     */
    private Map<String, Object> collect(Long userId, Period period) {
        Map<String, Object> attendance = attendance(userId, period);
        Map<String, Object> tasks = tasks(userId, period);
        Map<String, Object> processes = processes(userId, period);
        Map<String, Object> meetings = meetings(userId, period);
        Map<String, Object> reviews = reviewsByMe(userId, period);

        Map<String, Object> result = new LinkedHashMap<>();
        // 键 periodCode/title/range/days：周期编码、周报标题、可读区间、天数，前端做卡片抬头直接用
        result.put("periodCode", period.code());
        result.put("title", period.label);
        result.put("range", period.range());
        result.put("days", period.days());
        // 键 attendance/tasks/processes/meetings/reviews：五个维度的统计子 Map，前端画明细用
        result.put("attendance", attendance);
        result.put("tasks", tasks);
        result.put("processes", processes);
        result.put("meetings", meetings);
        result.put("reviews", reviews);
        // 键 facts：把上面这些数字压成一行行中文事实，模型只读它，自己不再做任何计算
        result.put("facts", facts(period, attendance, tasks, processes, meetings, reviews));
        return result;
    }

    /** 供控制器复用同一套权限判断（导出 Word 时也要校验） */
    public void requireAccess(Long userId) {
        // 有 ai:summary:weekly 就直接放行；没有才多查一次权限表，判断是不是旧库还没执行迁移
        if (permissionGuard.hasPermission(userId, "ai:summary:weekly")) return;
        // 迁移脚本尚未执行（权限点不存在）时退回 ai:chat：
        // 否则新功能在旧环境里会直接报权限不足，看起来像坏了
        Integer exists = jdbc.queryForObject(
                "SELECT COUNT(*) FROM aoa_permission WHERE permission_code='ai:summary:weekly'", Integer.class);
        if (exists == null || exists == 0) {
            permissionGuard.require(userId, "ai:chat");
            return;
        }
        throw new com.oacloud.common.exception.BusinessException("权限不足：ai:summary:weekly");
    }

    // ==================== 各维度统计 ====================

    /** 考勤：出勤、迟到、早退、缺勤、请假天数。缺卡按"应打卡未打卡"粗算，不参与正文结论 */
    private Map<String, Object> attendance(Long userId, Period period) {
        // 返回 Map 的键与前端考勤卡片一一对应：attendDays 出勤、lateDays 迟到、earlyDays 早退、absentDays 缺勤、holidayDays 请假
        Map<String, Object> item = new LinkedHashMap<>();
        try {
            // 一条 SQL 把 aoa_attends 这几天的记录汇总成 5 个数：status_key 是人事字典编码，
            // 11=迟到、12=早退、13=缺勤；上午或下午任一格有打卡就算当天出勤
            // 三个 ? 依次是 user_id、起始日、结束日（日期格式化成 yyyy-MM-dd 后与 attend_date 比较）
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT COUNT(CASE WHEN am_time IS NOT NULL OR pm_time IS NOT NULL THEN 1 END) AS attendDays, "
                            + "COUNT(CASE WHEN am_status_key='11' OR pm_status_key='11' THEN 1 END) AS lateDays, "
                            + "COUNT(CASE WHEN am_status_key='12' OR pm_status_key='12' THEN 1 END) AS earlyDays, "
                            + "COUNT(CASE WHEN status_key='13' THEN 1 END) AS absentDays, "
                            + "COALESCE(SUM(holiday_days),0) AS holidayDays "
                            + "FROM aoa_attends WHERE user_id=? AND attend_date BETWEEN ? AND ?",
                    userId, period.start().format(DAY), period.end().format(DAY));
            // 这条 SQL 的五个别名就是前端要的字段名：attendDays/lateDays/earlyDays/absentDays/holidayDays
            // queryForMap 的列名不区分大小写，这里按别名取值；COUNT 回来是 Long，SUM 回来是 BigDecimal，所以要各自转换
            item.put("attendDays", number(row.get("attendDays")));
            item.put("lateDays", number(row.get("lateDays")));
            item.put("earlyDays", number(row.get("earlyDays")));
            item.put("absentDays", number(row.get("absentDays")));
            item.put("holidayDays", decimal(row.get("holidayDays")));
        } catch (Exception exception) {
            // 这一维查不到（表没建、字段缺失）就按 0 返回，不能让整份周报接口直接 500
            log.debug("考勤统计失败 userId={}", userId, exception);
            item.put("attendDays", 0L);
            item.put("lateDays", 0L);
            item.put("earlyDays", 0L);
            item.put("absentDays", 0L);
            item.put("holidayDays", 0D);
        }
        return item;
    }

    /**
     * 任务：按状态分组，并列出本期新增与本期到期未完成的具体条目。
     * 状态名走 aoa_dict(task_status)，避免把 30/31 这类编码直接写进周报。
     */
    private Map<String, Object> tasks(Long userId, Period period) {
        Map<String, Object> item = new LinkedHashMap<>();
        try {
            // 按状态分组的任务数：aoa_task 左连字典表 aoa_dict（dict_model='task_status' 那一组），
            // 有中文名就用 dict_value，没有就退回原始 status_key，保证分组永远不空
            // 已取消（task_is_cancel=1）的不算进周报；时间上用「发布时间在本期」或「截止时间在本期」两种都算涉及
            // 五个 ? 依次是 user_id、发布起、发布止、截止起、截止止
            List<Map<String, Object>> groups = jdbc.queryForList(
                    "SELECT COALESCE(d.dict_value, t.status_key) AS name, COUNT(*) AS total "
                            + "FROM aoa_task t LEFT JOIN aoa_dict d ON d.dict_model='task_status' AND d.dict_key=t.status_key "
                            + "WHERE t.task_user_id=? AND COALESCE(t.task_is_cancel,0)=0 "
                            + "AND (DATE(t.task_publish_time) BETWEEN ? AND ? OR DATE(t.task_end_time) BETWEEN ? AND ?) "
                            + "GROUP BY COALESCE(d.dict_value, t.status_key)",
                    userId, period.start().format(DAY), period.end().format(DAY),
                    period.start().format(DAY), period.end().format(DAY));
            // 一次遍历分组结果同时累加总数、完成数和状态列表，避免再扫一遍
            List<Map<String, Object>> statusList = new ArrayList<>();
            long total = 0;
            long done = 0;
            // 字典里已完成叫「已完成」，没有单独的状态编码常量，所以用状态名是否含「完成」来判断
            for (Map<String, Object> group : groups) {
                long count = number(group.get("total"));
                String name = Objects.toString(group.get("name"), "");
                total += count;
                if (name.contains("完成")) done += count;
                // 子 Map 的键 name/count：状态中文名和该状态下的任务数，前端画状态分布用
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("name", name);
                one.put("count", count);
                statusList.add(one);
            }
            // 键 total 本期涉及任务数、done 已完成数、byStatus 各状态分布，前端画状态环形图直接用
            item.put("total", total);
            item.put("done", done);
            item.put("byStatus", statusList);

            // 未完成清单：'30' 未开始、'31' 进行中、'35' 已逾期，状态名同样用字典翻中文
            // 按截止时间升序，最紧急的排前面；LIMIT ? 用常量 MAX_TASKS=30 兜住，避免周报里列出几百条
            List<Map<String, Object>> openRows = jdbc.queryForList(
                    "SELECT t.task_title AS title, DATE_FORMAT(t.task_end_time,'%Y-%m-%d %H:%i') AS endTime, "
                            + "COALESCE(d.dict_value, t.status_key) AS statusName "
                            + "FROM aoa_task t LEFT JOIN aoa_dict d ON d.dict_model='task_status' AND d.dict_key=t.status_key "
                            + "WHERE t.task_user_id=? AND COALESCE(t.task_is_cancel,0)=0 "
                            + "AND t.status_key IN ('30','31','35') "
                            + "ORDER BY t.task_end_time ASC LIMIT ?",
                    userId, MAX_TASKS);
            List<Map<String, Object>> open = new ArrayList<>();
            // 逐条组装未完成项：键 title 标题、endTime 截止时间、statusName 状态中文名，正好是事实清单要读的三个字段
            for (Map<String, Object> row : openRows) {
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("title", Objects.toString(row.get("title"), ""));
                one.put("endTime", row.get("endTime") == null ? "" : row.get("endTime").toString());
                one.put("statusName", Objects.toString(row.get("statusName"), ""));
                open.add(one);
            }
            item.put("openItems", open);
        } catch (Exception exception) {
            // 任务表结构异常时整维降级为 0，周报其他维度照常返回
            log.debug("任务统计失败 userId={}", userId, exception);
            item.put("total", 0L);
            item.put("done", 0L);
            item.put("byStatus", List.of());
            item.put("openItems", List.of());
        }
        return item;
    }

    /** 流程：本人发起的数量、金额、结果分布，以及仍在流转中的条目 */
    private Map<String, Object> processes(Long userId, Period period) {
        Map<String, Object> item = new LinkedHashMap<>();
        try {
            // 本人发起且申请时间落在本期的流程，一条 SQL 数出总数、通过、驳回、流转中四个数量和金额合计：
            // status_key 3/5/21 = 已通过（含旧版已完成）、4/22 = 已驳回（含旧版）、
            // 其余（20 审批中、24/25/26 待各级审批）都算还在流转
            // 三个 ? 依次是 user_id、起始日、结束日，与 apply_time 的日期部分比较
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT COUNT(*) AS total, "
                            + "COUNT(CASE WHEN status_key IN ('3','5','21') THEN 1 END) AS passed, "
                            + "COUNT(CASE WHEN status_key IN ('4','22') THEN 1 END) AS rejected, "
                            + "COUNT(CASE WHEN status_key NOT IN ('3','4','5','21','22','23') THEN 1 END) AS running, "
                            + "COALESCE(SUM(total_money),0) AS totalMoney "
                            + "FROM aoa_process WHERE user_id=? AND DATE(apply_time) BETWEEN ? AND ?",
                    userId, period.start().format(DAY), period.end().format(DAY));
            // 键 total 提交总数、passed 通过、rejected 驳回、running 审批中、totalMoney 金额合计，全部来自同一条聚合 SQL
            item.put("total", number(row.get("total")));
            item.put("passed", number(row.get("passed")));
            item.put("rejected", number(row.get("rejected")));
            item.put("running", number(row.get("running")));
            item.put("totalMoney", decimal(row.get("totalMoney")));

            // 流程明细：按申请时间倒序，最多取 MAX_TASKS=30 条；四个 ? 依次是 user_id、起、止、条数上限
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT process_name AS name, p.process_type AS typeCode, "
                            + "p.total_money AS money, p.days, p.status_key AS statusKey, "
                            + "DATE_FORMAT(p.apply_time,'%Y-%m-%d %H:%i') AS applyTime "
                            + "FROM aoa_process p "
                            + "WHERE p.user_id=? AND DATE(p.apply_time) BETWEEN ? AND ? "
                            + "ORDER BY p.apply_time DESC LIMIT ?",
                    userId, period.start().format(DAY), period.end().format(DAY), MAX_TASKS);
            // 明细最多 30 条只用于列表展示，金额合计仍以聚合 SQL 的 totalMoney 为准，两者不能混用
            List<Map<String, Object>> items = new ArrayList<>();
            // typeName/statusName 由 ProcessNames 翻译：库里 process_type 和 status_key 存的是编码，周报里要写中文
            for (Map<String, Object> one : rows) {
                Map<String, Object> line = new LinkedHashMap<>();
                line.put("name", Objects.toString(one.get("name"), ""));
                line.put("typeName", ProcessNames.type(jdbc, Objects.toString(one.get("typeCode"), "")));
                line.put("money", decimal(one.get("money")));
                line.put("days", decimal(one.get("days")));
                line.put("statusName", ProcessNames.status(jdbc, one.get("statusKey")));
                line.put("applyTime", Objects.toString(one.get("applyTime"), ""));
                items.add(line);
            }
            item.put("items", items);
        } catch (Exception exception) {
            // 流程表字段缺失时按 0 输出，和任务维度一样只牺牲局部
            log.debug("流程统计失败 userId={}", userId, exception);
            item.put("total", 0L);
            item.put("passed", 0L);
            item.put("rejected", 0L);
            item.put("running", 0L);
            item.put("totalMoney", 0D);
            item.put("items", List.of());
        }
        return item;
    }

    /** 会议：本人主持或参与的场次、总时长 */
    private Map<String, Object> meetings(Long userId, Period period) {
        Map<String, Object> item = new LinkedHashMap<>();
        try {
            // 先把本期所有未删除、非「已取消（CANCELLED）」的会议捞出来，再在 Java 里判断「我是否参加」：
            // 参与人 participant_ids 是 JSON 数组文本，直接在 SQL 里过滤容易误匹配到别的 userId，所以放在下面逐条比
            // 两个 ? 是起始日、结束日
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT meeting_id AS meetingId, theme, host_user_id AS hostUserId, "
                            + "participant_ids AS participantIds, start_time AS rawStart, end_time AS rawEnd, "
                            + "DATE_FORMAT(start_time,'%Y-%m-%d %H:%i') AS startTime "
                            + "FROM aoa_meeting WHERE is_deleted=0 AND COALESCE(status,'')<>'CANCELLED' "
                            + "AND DATE(start_time) BETWEEN ? AND ? ORDER BY start_time",
                    period.start().format(DAY), period.end().format(DAY));
            List<Map<String, Object>> mine = new ArrayList<>();
            long minutes = 0;
            // 主持人算参加，参与人列表里包含本人也算参加；两者都不是就跳过这场
            for (Map<String, Object> row : rows) {
                boolean host = String.valueOf(userId).equals(Objects.toString(row.get("hostUserId"), ""));
                // 参与人字段可能是 JSON 字符串也可能是数组，containsUser 两种格式都兼容，避免漏掉本人
                boolean participant = containsUser(row.get("participantIds"), userId);
                if (!host && !participant) continue;
                long span = 0;
                try {
                    // 时长 = 结束时间 - 开始时间；时间列可能是 Timestamp 也可能是字符串，统一交给 toLocalDateTime
                    if (row.get("rawStart") != null && row.get("rawEnd") != null) {
                        span = java.time.Duration.between(
                                toLocalDateTime(row.get("rawStart")), toLocalDateTime(row.get("rawEnd"))).toMinutes();
                    }
                } catch (Exception ignored) { span = 0; }
                // 负数时长（数据脏、结束早于开始）按 0 计，否则会把总时长拉低
                minutes += Math.max(0, span);
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("meetingId", row.get("meetingId"));
                one.put("theme", Objects.toString(row.get("theme"), ""));
                one.put("startTime", Objects.toString(row.get("startTime"), ""));
                // 键 host：给模型看的中文说明，写明本人是主持还是普通参与
                one.put("host", host ? "我主持" : "我参与");
                mine.add(one);
            }
            // 键 count 场次、hours 总时长（小时）、items 明细；count 是完整场次，items 最多 30 条
            item.put("count", (long) mine.size());
            // 分钟转小时并保留一位小数：先除以 6 再除以 10，等价于 minutes/60 后四舍五入到 0.1
            item.put("hours", Math.round(minutes / 6.0) / 10.0);
            // 明细只保留前 30 条（MAX_TASKS），场次总数 count 仍是完整数量
            item.put("items", mine.size() > MAX_TASKS ? mine.subList(0, MAX_TASKS) : mine);
        } catch (Exception exception) {
            // 会议表或字段异常时返回空场次，周报仍能出，只是会议一段写「无」
            log.debug("会议统计失败 userId={}", userId, exception);
            item.put("count", 0L);
            item.put("hours", 0D);
            item.put("items", List.of());
        }
        return item;
    }

    /** 我作为审批人处理掉的流程数：从 review_flow 里数本人留痕，与已办列表口径一致 */
    private Map<String, Object> reviewsByMe(Long userId, Period period) {
        Map<String, Object> item = new LinkedHashMap<>();
        try {
            // 已办数：review_flow 是审批留痕 JSON 数组，用 JSON_CONTAINS 找「userId 是本人且 status 为 pass/reject」的条目。
            // 两个 ? 都填 userId（分别对应 pass 和 reject），第三、四个 ? 是申请起止日；只看本期提交的流程
            Long handled = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM aoa_process WHERE review_flow IS NOT NULL "
                            + "AND (JSON_CONTAINS(review_flow, JSON_OBJECT('userId', ?, 'status', 'pass'), '$') "
                            + "OR JSON_CONTAINS(review_flow, JSON_OBJECT('userId', ?, 'status', 'reject'), '$')) "
                            + "AND DATE(apply_time) BETWEEN ? AND ?",
                    Long.class, userId, userId,
                    period.start().format(DAY), period.end().format(DAY));
            // 键 handled 本期已办数、waiting 当前仍待我审批数，分别对应「已办」「待办」两个列表页的口径
            item.put("handled", handled == null ? 0L : handled);
            // 待办数：当前审批人就是本人，且不在已通过/已驳回/已撤销里，即还压在我手上
            // 待办数刻意不加日期条件：压在我手上的事不分申请日期，周报里要如实提醒
            Long waiting = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM aoa_process WHERE current_approver_id=? "
                            + "AND status_key NOT IN ('3','4','5','21','22','23')",
                    Long.class, userId);
            item.put("waiting", waiting == null ? 0L : waiting);
        } catch (Exception exception) {
            // 审批留痕 JSON 查询失败时已办/待办都记 0，不能因此让整份周报报错
            log.debug("审批统计失败 userId={}", userId, exception);
            item.put("handled", 0L);
            item.put("waiting", 0L);
        }
        return item;
    }

    // ==================== 正文生成 ====================

    /**
     * 正文提示词：把「只准用给定数据、四段固定结构、400 至 600 字」写成硬约束，
     * 模型只做措辞，不许自己补项目名、金额或下期计划。
     */
    private static final String SYSTEM_PROMPT =
            "你是企业办公助理，负责根据真实统计数据撰写工作周报。规则："
                    + "1) 只能使用给定数据，数字、事项、金额必须与数据一致，禁止编造项目名、客户名或未出现的工作内容；"
                    + "2) 数据为空的部分如实写「本期无」，不要用套话填充；"
                    + "3) 分四段：一、本期完成情况；二、关键数据；三、问题与风险；四、下期计划。"
                    + "下期计划只能基于当前未完成任务给出，不得虚构新任务；"
                    + "4) 全文 400 至 600 字，语气平实，不用「赋能」「闭环」这类空词。"
                    + "5) 只输出周报正文，不要输出标题、解释或代码块。";

    /** 把统计拼成事实清单交给模型：一行一个事实，模型不需要再做任何计算 */
    private String compose(Period period, Map<String, Object> stats) {
        // facts 是 facts() 生成的一行行中文结论，模型只负责组织成四段正文，不参与取数和计算
        List<String> facts = castFacts(stats.get("facts"));
        String user = "统计周期：" + period.range() + "（" + period.label() + "）\n"
                + "以下是本人该周期内的真实数据：\n" + String.join("\n", facts)
                + "\n\n请据此撰写周报正文。";
        return completionService.complete(SYSTEM_PROMPT, user);
    }

    /** 事实清单：由结构化统计直接生成，模型拿到的就是结论，不参与取数和计算 */
    private List<String> facts(Period period, Map<String, Object> attendance, Map<String, Object> tasks,
                               Map<String, Object> processes, Map<String, Object> meetings,
                               Map<String, Object> reviews) {
        List<String> facts = new ArrayList<>();
        // 每行以「- 」开头、一条事实一句话；模型拿到的就是这些数字，不再自己算（fallback 版也会去掉这个前缀）
        facts.add("- 统计周期：" + period.range() + "，共 " + period.days() + " 天");
        facts.add("- 考勤：出勤 " + attendance.get("attendDays") + " 天，迟到 " + attendance.get("lateDays")
                + " 次，早退 " + attendance.get("earlyDays") + " 次，缺勤 " + attendance.get("absentDays")
                + " 天，请假 " + num(attendance.get("holidayDays")) + " 天");
        facts.add("- 任务：本期涉及 " + tasks.get("total") + " 项，已完成 " + tasks.get("done") + " 项");

        // 未完成任务是本期唯一需要模型给建议的部分，逐条列标题、状态和截止时间，方便它写「问题与风险」
        Object open = tasks.get("openItems");
        if (open instanceof List<?> list && !list.isEmpty()) {
            facts.add("- 未完成任务（" + list.size() + " 项）：");
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> item) {
                    facts.add("  · " + item.get("title") + "（" + item.get("statusName")
                            + "，截止 " + item.get("endTime") + "）");
                }
            }
        } else {
            facts.add("- 未完成任务：无");
        }

        facts.add("- 流程：本期提交 " + processes.get("total") + " 条，通过 " + processes.get("passed")
                + " 条，驳回 " + processes.get("rejected") + " 条，审批中 " + processes.get("running")
                + " 条，涉及金额 " + num(processes.get("totalMoney")) + " 元");

        Object processItems = processes.get("items");
        if (processItems instanceof List<?> list && !list.isEmpty()) {
            facts.add("- 流程明细：");
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> item) {
                    facts.add("  · " + item.get("typeName") + "：" + item.get("name")
                            + "（" + item.get("statusName") + "）");
                }
            }
        }

        facts.add("- 我作为审批人：本期处理 " + reviews.get("handled") + " 条，当前仍待我审批 "
                + reviews.get("waiting") + " 条");
        facts.add("- 会议：本期参加 " + meetings.get("count") + " 场，合计约 " + num(meetings.get("hours")) + " 小时");

        Object meetingItems = meetings.get("items");
        if (meetingItems instanceof List<?> list && !list.isEmpty()) {
            facts.add("- 会议明细：");
            // 会议明细最多列 8 场（正文只有 400 至 600 字，列太多会把篇幅撑爆），其余场次只体现在总数里
            int limit = Math.min(list.size(), 8);
            for (int index = 0; index < limit; index++) {
                if (list.get(index) instanceof Map<?, ?> item) {
                    facts.add("  · " + item.get("theme") + "（" + item.get("host")
                            + "，" + item.get("startTime") + "）");
                }
            }
        }
        return facts;
    }

    /** 模型不可用时的兜底：把事实清单排成可读正文，保证功能不至于整段失败 */
    private String fallbackText(Period period, Map<String, Object> stats) {
        StringBuilder builder = new StringBuilder();
        builder.append(period.range()).append(" 工作小结\n\n");
        // 正文只保留事实清单的文本，不调用模型，也不改变任何统计数字
        for (String fact : castFacts(stats.get("facts"))) {
            // 去掉每条事实开头的「- 」列表符：模板正文按段落排，不保留 Markdown 列表标记
            builder.append(fact.replaceFirst("^- ", "")).append('\n');
        }
        return builder.toString();
    }

    /** 取 stats 里的 facts 字段当字符串列表用；类型不对就返回空列表，避免 ClassCastException 打断正文生成 */
    @SuppressWarnings("unchecked")
    private List<String> castFacts(Object raw) {
        // stats 里的 facts 在异常降级路径下可能为 null 或别的类型，这里统一兜成空列表，避免强转失败
        return raw instanceof List<?> list ? (List<String>) list : List.of();
    }

    // ==================== 工具方法 ====================

    /** 参与人可能是 JSON 字符串也可能是数组，两种都要能判断 */
    private boolean containsUser(Object raw, Long userId) {
        // 参与人没填时是 null，空数组文本是 "[]"，两种都直接判否，否则会把所有人都算成参会
        if (raw == null) return false;
        String text = raw.toString();
        if (text.isBlank() || "[]".equals(text)) return false;
        // 已经是 List 就不用再解析 JSON，逐元素转字符串比较，兼容 userId 存成 Long 或 String
        if (raw instanceof List<?> list) {
            return list.stream().anyMatch(item -> String.valueOf(userId).equals(String.valueOf(item)));
        }
        try {
            // 数据库里 participant_ids 多存成 JSON 数组文本，交给 fastjson 解析比手写字符串切分可靠
            List<?> list = com.alibaba.fastjson2.JSON.parseArray(text);
            return list.stream().anyMatch(item -> String.valueOf(userId).equals(String.valueOf(item)));
        } catch (Exception exception) {
            // 脏数据不是合法 JSON 时退化成子串包含：宁可多算一场会议，也不要漏掉本人
            return text.contains(String.valueOf(userId));
        }
    }

    /** 会议起止时间可能是 LocalDateTime、Timestamp、Date 或「yyyy-MM-dd HH:mm:ss」字符串，统一转成 LocalDateTime 再相减 */
    private java.time.LocalDateTime toLocalDateTime(Object value) {
        // 驱动直接返回 LocalDateTime 时原样使用，不做多余转换
        if (value instanceof java.time.LocalDateTime local) return local;
        // Timestamp 是 JDBC 最常见的返回类型，转 LocalDateTime 不丢日期时间
        if (value instanceof java.sql.Timestamp timestamp) return timestamp.toLocalDateTime();
        // java.util.Date 走系统默认时区转换，兼容老代码或 JSON 反序列化出来的日期
        if (value instanceof java.util.Date date) {
            return java.time.LocalDateTime.ofInstant(date.toInstant(), java.time.ZoneId.systemDefault());
        }
        // 字符串形如「yyyy-MM-dd HH:mm:ss」，把空格换成 T 才能被 LocalDateTime.parse 接受
        return java.time.LocalDateTime.parse(value.toString().replace(' ', 'T'));
    }

    /** 数字展示：整数去掉 .0，小数保留两位，避免周报里出现「请假 0.0 天」这种半成品写法 */
    private String num(Object value) {
        if (value instanceof Number number) {
            double amount = number.doubleValue();
            // 整数值去掉小数尾巴（0.0 → 0），周报里不出现「请假 0.0 天」这种半成品写法
            return amount == Math.rint(amount) ? String.valueOf((long) amount)
                    // 非整数保留两位并四舍五入，12.345 显示成 12.35
                    : String.valueOf(Math.round(amount * 100) / 100.0);
        }
        return Objects.toString(value, "0");
    }

    /** COUNT 回来是 Long、SUM 回来是 BigDecimal，统一转 long 参与累加；解析失败按 0 */
    private long number(Object value) {
        // Number 覆盖 Long/BigDecimal/Integer 等驱动返回值，直接取 long 不经过字符串
        if (value instanceof Number n) return n.longValue();
        // 字符串分支兼容少数驱动把数字当字符串返回；解析失败按 0，避免一个脏值打断整份统计
        try { return Long.parseLong(String.valueOf(value).trim()); }
        catch (Exception exception) { return 0L; }
    }

    /** 金额、天数、时长转 double，并保留两位小数，避免 12.340000000000001 这种浮点尾巴进入周报 */
    private double decimal(Object value) {
        // SUM 在没有匹配行时返回 null，不是 Number 就按 0，避免拆箱 NPE
        if (value instanceof Number n) return Math.round(n.doubleValue() * 100) / 100.0;
        return 0D;
    }

    /** 供控制器做参数校验：未知周期不报错，按本周处理，但告知前端实际使用的周期 */
    public Map<String, Object> periodInfo(String code) {
        // 与 resolve 共用同一套解析：前端传错周期时这里也会落到本周，保证展示和实际统计一致
        Period period = resolve(code);
        Map<String, Object> info = new LinkedHashMap<>();
        // 键 periodCode 实际生效的周期编码、label 标题、range 可读区间、start/end 起止日、days 天数
        info.put("periodCode", period.code());
        info.put("label", period.label);
        info.put("range", period.range());
        info.put("start", period.start().format(DAY));
        info.put("end", period.end().format(DAY));
        info.put("days", period.days());
        return info;
    }
}
