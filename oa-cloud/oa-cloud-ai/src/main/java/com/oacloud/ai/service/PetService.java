package com.oacloud.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.ai.client.OaInternalClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 全局桌宠编排服务。
 *
 * <p>只做三件事：① 聚合各业务服务的待办/通知/日程数据给前端渲染；
 * ② 把用户的自然语言意图识别成结构化动作；③ 经用户确认后以"当前用户身份"调用业务接口并留审计。</p>
 *
 * <p>所有业务判断（提醒优先级、动作是否需确认、免打扰时段）都在后端，前端只渲染。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PetService {

    /** 直接读写桌宠偏好与行为日志表（aoa_pet_profile / aoa_pet_action_log） */
    private final JdbcTemplate jdbc;
    /** 业务服务内部客户端：聚合待办、通知等桌宠要展示的数据 */
    private final OaInternalClient client;
    /** 序列化：行为日志的 params_json 与返回给前端的行为参数 */
    private final ObjectMapper mapper = new ObjectMapper();

    /** 桌宠首页：聚合待办、通知、行为状态、建议动作 */
    public Map<String, Object> home(Long userId) {
        Map<String, Object> home = new LinkedHashMap<>();
        home.put("userId", userId);
        // profile：昵称/皮肤/音效/位置等偏好，库里没有会插一行默认值再返回
        home.put("profile", profile(userId));
        // serverTime：服务器当前时间，前端用它校准桌宠动画与倒计时，避免客户端时钟不准
        home.put("serverTime", LocalDateTime.now().toString());

        // 待办：流程 + 研发（失败降级为空，不影响面板渲染）
        List<Map<String, Object>> processTodos = safeList(() -> client.myTodoProcesses(userId, 5));
        List<Map<String, Object>> rdmRows = new ArrayList<>();
        int rdmTotal = 0;
        // 研发待办整体失败只记日志，桌宠照常用流程待办渲染，不能因为一个服务挂了就整页白屏
        try {
            Map<String, Object> work = client.rdmMyWork(userId);
            // 研发待办中心的 alert/deploy 是「全公司公共待办」（SQL 无 userId 过滤），
            // 在待办中心页面展示合理，但绝不能算进桌宠的「我的待办」，否则普通员工会背一身的告警。
            Set<String> publicGroups = Set.of("alert", "deploy");
            Object groups = work.get("groups");
            if (groups instanceof List<?> gl) {
                for (Object g : gl) {
                    if (!(g instanceof Map<?, ?> gm)) continue;
                    String key = gm.get("key") == null ? "" : gm.get("key").toString();
                    if (publicGroups.contains(key)) continue;
                    Object cnt = gm.get("count");
                    // count 是这一组的总条数，可能比 rows 里的明细多，统计以 count 为准
                    if (cnt != null) rdmTotal += Integer.parseInt(cnt.toString());
                    if (gm.get("rows") instanceof List<?> rows) {
                        for (Object r : rows) if (r instanceof Map<?, ?> rm) {
                            Map<String, Object> row = new LinkedHashMap<>();
                            // 业务主键：点击卡片跳详情用
                            row.put("id", rm.get("id"));
                            // 标题：研发待办/预警的名称
                            row.put("name", rm.get("name"));
                            // 原始状态编码：前端按语义色渲染
                            row.put("status", rm.get("status"));
                            // 状态中文：直接显示，不在前端做映射
                            row.put("statusText", rm.get("statusText"));
                            // 所属分组标题：如"研发项目""预警提醒"
                            row.put("group", gm.get("title"));
                            // 跳转链接：由 rdm 服务给出，前端直接跳
                            row.put("link", gm.get("link"));
                            rdmRows.add(row);
                        }
                    }
                }
            }
            // 不再用 work.total 兜底：那个 total 同样包含公共告警，会把数字带偏
        } catch (Exception e) {
            log.warn("桌宠查询研发待办失败 userId={} reason={}", userId, e.getMessage());
        }

        // 前端只认统一结构：type 区分来源（PROCESS 流程 / RDM 研发）、id 主键、name 标题、statusText 状态文案、link 跳转地址
        List<Map<String, Object>> topTodos = new ArrayList<>();
        for (Map<String, Object> t : processTodos) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("type", "PROCESS");
            row.put("id", t.get("processId"));
            row.put("name", t.get("processName"));
            row.put("statusText", t.get("statusText"));
            row.put("applicant", t.get("applicant"));
            // link 直接拼前端路由，点待办能带 detail 参数跳到流程详情
            row.put("link", "/process/myTodo?detail=" + t.get("processId"));
            row.put("urgeCount", t.get("urgeCount"));
            topTodos.add(row);
        }
        // 研发待办只取前 5 条展示，超出的部分靠角标数字体现，面板不堆长列表
        for (Map<String, Object> r : rdmRows.subList(0, Math.min(5, rdmRows.size()))) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("type", "RDM");
            row.put("id", r.get("id"));
            row.put("name", r.get("name"));
            row.put("statusText", r.get("statusText"));
            row.put("group", r.get("group"));
            row.put("link", r.get("link") == null ? "/rdm/dashboard" : r.get("link"));   // 没给链接就退回研发看板
            topTodos.add(row);
        }

        // 流程待办总数单独走计数接口：列表只取前 5 条，用列表长度当总数会少算
        int processTodoCount = safeInt(() -> client.myTodoCount(userId));
        // todoCount 是流程 + 研发的合计，角标显示总数；两个分项单独给，前端可做细分
        home.put("todoCount", processTodoCount + rdmTotal);
        home.put("processTodoCount", processTodoCount);
        home.put("rdmTodoCount", rdmTotal);
        home.put("todos", topTodos);

        // 通知未读数 + 最近通知（OA 仪表盘替代"余额展示"）
        long unread = safeLong(() -> client.noticeUnreadCount(userId));
        home.put("unreadNotice", unread);
        // 通知只取最近 3 条，详细列表交给通知中心
        home.put("notices", safeList(() -> client.noticeList(userId, 3)));

        // 宠物行为状态：后端决定，前端只切动画
        Map<String, Object> profile = profile(userId);
        boolean quiet = inQuietTime(profile);
        home.put("quiet", quiet);
        int todoCount = processTodoCount + rdmTotal;
        // 两套视图：state/bubble 按免打扰时段算；awakeState/awakeBubble 假设不受免打扰影响。
        // 前端手动唤醒时取后者，避免标题说"有待办"、气泡却还是后端的"免打扰中"。
        String state = stateOf(quiet, !topTodos.isEmpty(), unread);
        String awakeState = stateOf(false, !topTodos.isEmpty(), unread);
        home.put("state", state);
        home.put("awakeState", awakeState);
        home.put("bubble", bubbleOf(state, todoCount, unread));
        home.put("awakeBubble", bubbleOf(awakeState, todoCount, unread));

        // 碎碎念：一句短提示，由后端根据数据生成
        home.put("murmur", murmurOf(userId, todoCount, unread));

        // 紧急催办只保留「我仍待审批」的流程：审批通过后 aoa_process_urge 历史不会删，气泡必须跟着待办消失。
        // 待办服务暂时不可用时传 null 表示不过滤，避免把历史催办误全隐藏。
        Set<Long> todoProcessIds = null;
        try {
            List<Map<String, Object>> mine = client.myTodoProcesses(userId, 500);
            todoProcessIds = new HashSet<>();
            for (Map<String, Object> t : mine) {
                Object pid = t.get("processId");
                if (pid != null) todoProcessIds.add(Long.valueOf(pid.toString()));
            }
        } catch (Exception e) {
            log.warn("桌宠查询待办编号用于催办过滤失败 userId={} reason={}", userId, e.getMessage());
        }
        // 紧急催办：按流程截止时间算优先级，气泡/动作/文案全由后端定，前端只渲染
        home.put("urgent", urgentOf(userId, todoProcessIds));
        return home;
    }

    /** 可视化日程：聚合待我审批的流程、我收到的任务与当月考勤，交给前端画时间线。 */
    public Map<String, Object> daymap(Long userId) {
        Map<String, Object> result = new LinkedHashMap<>();
        String today = LocalDate.now().toString();
        result.put("date", today);
        result.put("userId", userId);

        // 每条时间线片段统一成 time/title/type/status/link 五个字段，前端按 type 上不同颜色
        List<Map<String, Object>> segments = new ArrayList<>();
        for (Map<String, Object> t : safeList(() -> client.myTodoProcesses(userId, 20))) {
            Map<String, Object> seg = new LinkedHashMap<>();
            // 流程服务已格式化好 applyTimeStr 就直接用，没有则退回原始申请时间
            seg.put("time", t.get("applyTimeStr") == null ? t.get("applyTime") : t.get("applyTimeStr"));
            seg.put("title", t.get("processName"));
            seg.put("type", "PROCESS");
            seg.put("status", t.get("statusText"));
            seg.put("link", "/process/myTodo?detail=" + t.get("processId"));
            segments.add(seg);
        }
        // 我收到的任务：type=TASK，时间是任务创建时间，链接固定去「收到的任务」页
        for (Map<String, Object> t : safeList(() -> client.myReceivedTasks(userId, 20))) {
            Map<String, Object> seg = new LinkedHashMap<>();
            seg.put("time", t.get("createTime") == null ? "" : t.get("createTime").toString());
            seg.put("title", t.get("taskTitle"));
            seg.put("type", "TASK");
            seg.put("status", t.get("statusText"));
            seg.put("link", "/task/received");
            segments.add(seg);
        }
        int year = LocalDate.now().getYear(), month = LocalDate.now().getMonthValue();
        // 考勤按年月查整月记录，每个出勤日算一个片段，统一归到 ATTEND
        for (Map<String, Object> a : safeList(() -> client.monthAttendance(userId, year, month))) {
            Map<String, Object> seg = new LinkedHashMap<>();
            seg.put("time", a.get("attendDate"));
            seg.put("title", "考勤 · " + (a.get("attendStatusText") == null ? "已记录" : a.get("attendStatusText")));  // 三元：状态文案缺失时显示"已记录"
            seg.put("type", "ATTEND");
            seg.put("status", a.get("attendStatusText"));
            seg.put("link", "/attendance/records");
            segments.add(seg);
        }
        result.put("segments", segments);
        // summary：一句中文概述，三类片段各多少条，前端时间线上方展示
        result.put("summary", "今日 " + segments.size() + " 条活动：待审批 " 
                + segments.stream().filter(s -> "PROCESS".equals(s.get("type"))).count() + "，任务 "
                + segments.stream().filter(s -> "TASK".equals(s.get("type"))).count() + "，考勤 "
                + segments.stream().filter(s -> "ATTEND".equals(s.get("type"))).count());
        return result;
    }

    /** 意图识别：当前用规则匹配，后续可换成本地模型；返回结构化动作供前端弹确认卡片 */
    public Map<String, Object> intent(Long userId, String text) {
        // q：用户这句话去掉首尾空格；意图码默认 CHAT，命中下面的规则再覆盖
        String q = text == null ? "" : text.trim();
        Map<String, Object> intent = new LinkedHashMap<>();
        intent.put("raw", q);
        intent.put("intent", "CHAT");
        intent.put("needConfirm", false);
        // 返回结构固定四项：intent 意图码、needConfirm 是否弹确认卡、params 执行参数、display 展示文案
        intent.put("params", new LinkedHashMap<String, Object>());
        intent.put("display", "AI 问答");

        // 催办：识别"催办 + 数字"
        java.util.regex.Matcher urge = java.util.regex.Pattern
                // \d{3,} 只认 3 位以上的编号，避免把「催办一下」里夹带的个位数字当成流程号
                .compile(".*催办.*?(\\d{3,})").matcher(q);
        if (urge.matches()) {
            intent.put("intent", "URGE_PROCESS");
            // 催办会真的给别人发消息，必须弹确认卡让用户再点一次
            intent.put("needConfirm", true);
            intent.put("display", "催办流程 " + urge.group(1));
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("processId", Long.valueOf(urge.group(1)));
            p.put("content", "桌宠催办");
            intent.put("params", p);
            return intent;
        }
        // 下面几个判断是并列 if 而非 else-if：同时命中时后写的意图会覆盖前面的，日程优先级最高
        // 待办查询
        if (q.contains("待办") || q.contains("要审批") || q.contains("待审批")) {
            intent.put("intent", "QUERY_TODO");
            intent.put("display", "查询我的待办");
        }
        // 通知已读
        if (q.contains("已读") && q.contains("通知")) {
            intent.put("intent", "READ_NOTICE");
            // 批量标记已读属于写操作，同样要确认
            intent.put("needConfirm", true);
            intent.put("display", "全部通知标记已读");
        }
        // 日程
        if (q.contains("日程") || q.contains("今天做了") || q.contains("总结")) {
            intent.put("intent", "QUERY_DAYMAP");
            intent.put("display", "查看今日可视化日程");
        }
        return intent;
    }

    /** 执行确认后的动作，写审计日志 */
    public Map<String, Object> action(Long userId, String intentCode, Map<String, Object> params, boolean confirmed) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("intent", intentCode);
        // confirmed=false 表示用户在确认卡片上点了取消：只写一条 REJECT 审计，不调用任何业务接口
        // 审计参数依次是：用户、意图码、参数、是否已确认、结果（SUCCESS/FAIL/REJECT）、说明
        if (!confirmed) {
            audit(userId, intentCode, params, false, "REJECT", "用户取消");
            result.put("success", false);
            result.put("message", "已取消");
            return result;
        }
        boolean success;
        String message;
        try {
            // 动作白名单：只放行下面两种意图，其余一律走 default 拒绝，防止前端传任意动作名越权调用
            switch (intentCode == null ? "" : intentCode) {
                case "URGE_PROCESS" -> {
                    // 催办需要流程编号，params 可能为 null，先 toLong 兜一层再交给流程服务
                    Long pid = toLong(params == null ? null : params.get("processId"));
                    success = pid != null && client.urgeProcess(userId, pid,
                            params.get("content") == null ? null : params.get("content").toString());
                    message = success ? "催办已发出" : "催办失败（可能不是流程发起人）";
                }
                case "READ_NOTICE" -> {
                    // 逐条标记当前可见通知
                    int ok = 0;
                    for (Map<String, Object> n : safeList(() -> client.noticeList(userId, 20))) {
                        // 通知 id 有的接口叫 noticeId、有的叫 contentId，两个键都试
                        Object id = n.get("noticeId") == null ? n.get("contentId") : n.get("noticeId");
                        Long nid = toLong(id);
                        if (nid != null && client.markNoticeRead(userId, nid)) ok++;
                    }
                    // 一条都没标记成功也算失败，避免前端提示成功却显示「已标记 0 条」
                    success = ok > 0;
                    message = "已标记 " + ok + " 条通知为已读";
                }
                default -> {
                    success = false;
                    message = "暂不支持的动作：" + intentCode;
                }
            }
        } catch (Exception e) {
            // 业务异常统一转成失败结果返回，不把异常抛给前端
            success = false;
            message = "执行失败：" + e.getMessage();
            log.warn("桌宠动作执行失败 userId={} intent={} reason={}", userId, intentCode, e.getMessage());
        }
        // 执行完同样留审计：成功记 SUCCESS，失败记 FAIL
        audit(userId, intentCode, params, true, success ? "SUCCESS" : "FAIL", message);
        result.put("success", success);
        result.put("message", message);
        return result;
    }

    /** 读取偏好，不存在则按默认值落库一行 */
    public Map<String, Object> profile(Long userId) {
        // 一条 SQL 取全部偏好字段，? 是用户编号；有记录就直接返回这一行
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT pet_name,skin,enabled,sound_on,quiet_begin,quiet_end,pos_x,pos_y FROM aoa_pet_profile WHERE user_id=?", userId);
        if (!rows.isEmpty()) return rows.get(0);
        // INSERT IGNORE：靠 user_id 唯一键防重复，并发下也不会报错
        jdbc.update("INSERT IGNORE INTO aoa_pet_profile(user_id) VALUES(?)", userId);
        // 默认不启用免打扰：空时段让 inQuietTime 解析失败返回 false，桌宠保持正常模式
        // 键与库里列名一致：pet_name 昵称、skin 皮肤、enabled 是否启用、sound_on 音效、pos_x/pos_y 屏幕坐标
        return Map.of("pet_name", "小鲸", "skin", "dsh", "enabled", 1, "sound_on", 0,
                "quiet_begin", "", "quiet_end", "");
    }

    /** 更新偏好（只更新白名单字段，防止 SQL 注入与越权改 user_id） */
    public boolean saveProfile(Long userId, Map<String, Object> body) {
        if (body == null) return false;
        StringBuilder sql = new StringBuilder("UPDATE aoa_pet_profile SET ");
        List<Object> args = new ArrayList<>();
        // 逐个白名单字段拼 SET 片段：左边是前端 JSON 键（驼峰），右边是表列名（下划线），没传的字段不更新
        appendIfPresent(sql, args, body, "petName", "pet_name");
        appendIfPresent(sql, args, body, "skin", "skin");
        appendIfPresent(sql, args, body, "enabled", "enabled");
        appendIfPresent(sql, args, body, "soundOn", "sound_on");
        appendIfPresent(sql, args, body, "quietBegin", "quiet_begin");
        appendIfPresent(sql, args, body, "quietEnd", "quiet_end");
        appendIfPresent(sql, args, body, "posX", "pos_x");
        appendIfPresent(sql, args, body, "posY", "pos_y");
        // 一个字段都没传就当作保存成功，不执行空 UPDATE
        if (args.isEmpty()) return true;
        // appendIfPresent 每条都带尾随逗号，这里去掉最后一个，否则单字段更新会变成
        // "SET skin=?,  WHERE ..." 导致语法错误（保存静默失败）
        int tail = sql.length() - 2;
        if (tail > 0 && sql.charAt(tail) == ',') sql.setLength(tail);
        sql.append(" WHERE user_id=?");
        args.add(userId);
        // 先确保用户有偏好行，否则 UPDATE 影响 0 行会被误认为保存失败
        profile(userId); // 确保行存在
        jdbc.update(sql.toString(), args.toArray());
        return true;
    }

    /** 稍后提醒：只算出「再过几分钟再提醒」的时间点返回前端，不落库，也不改任何业务状态。 */
    public Map<String, Object> dismiss(Long userId, Integer minutes) {
        Map<String, Object> r = new LinkedHashMap<>();
        // minutes 没传默认 10 分钟；until 是本地时间字符串，前端按它重新弹气泡
        r.put("minutes", minutes == null ? 10 : minutes);
        r.put("until", LocalDateTime.now().plusMinutes(minutes == null ? 10 : minutes).toString());
        return r;
    }

    // ================= 内部工具 =================

    /** 判断当前是否处于免打扰时段：偏好里的 quiet_begin/quiet_end 是 HH:mm，解析失败按不在静默处理。 */
    private boolean inQuietTime(Map<String, Object> profile) {
        try {
            LocalTime now = LocalTime.now();
            LocalTime begin = LocalTime.parse(profile.get("quiet_begin").toString());
            LocalTime end = LocalTime.parse(profile.get("quiet_end").toString());
            // 开始晚于结束说明跨零点（如 22:00–08:00），此时「晚于开始」或「早于结束」都算静默
            if (begin.isAfter(end)) return !now.isBefore(begin) || now.isBefore(end);
            // 普通时段：现在落在 [开始, 结束) 这个左闭右开区间内
            return !now.isBefore(begin) && now.isBefore(end);
        } catch (Exception e) { return false; }
    }

    /** 状态优先级：sleep 免打扰 → remind 有待办 → working 有未读通知 → idle 空闲。 */
    private String stateOf(boolean quiet, boolean hasTodo, long unread) {
        if (quiet) return "sleep";
        if (hasTodo) return "remind";
        if (unread > 0) return "working";
        return "idle";
    }

    /** 按桌宠状态选气泡文案：sleep/remind/working 各有说法，其余状态按 idle 处理。 */
    private String bubbleOf(String state, int todoCount, long unread) {
        return switch (state) {
            case "sleep" -> "Zzz... 免打扰中";
            case "remind" -> "有 " + todoCount + " 件事等你处理哦";
            case "working" -> "你有 " + unread + " 条未读通知";
            default -> "我在，有什么要帮忙的？";
        };
    }

    /** 挑一句碎碎念：固定四句日常 + 按待办/未读动态追加，用用户编号取模保证同一用户每次看到同一句。 */
    private String murmurOf(Long userId, int todoCount, long unread) {
        List<String> pool = new ArrayList<>(List.of(
                "今天也要加油呀～",
                "记得喝水，别一直盯着屏幕。",
                "有事直接叫我，不用翻页面。",
                "我可以帮你催办、查待办、看日程。"
        ));
        // 有待办或未读时才追加对应句子，避免无关提醒刷屏
        if (todoCount > 0) pool.add("待办还有 " + todoCount + " 条，先挑紧急的办？");
        if (unread > 0) pool.add("铃铛里有 " + unread + " 条未读通知。");
        // floorMod 保证 userId 为负也不会越界，取模后文案稳定
        return pool.get(Math.floorMod(userId == null ? 0 : userId.intValue(), pool.size()));
    }

    /**
     * 紧急催办：按「流程截止时间 - 当前时刻」算优先级，看绝对剩余也看催办时的剩余比例，取更急的一档。
     * 截止时间口径：请假/出差/加班取 startTime（开始时间就是最晚审批时点），其余取 endTime 等结束类时间。
     * P0=已超时 / 剩余≤6 小时 / 剩余比例≤20%；P1=剩余≤24 小时 / 比例≤50%；P2=更宽松或无截止时间。
     * 排序：P0 优先 > 同级按最近催办时间倒序（新催办优先，不再按次数）。
     * 返回主催办（含 items 全部催办列表），null 表示没有针对我的催办。
     */
    private Map<String, Object> urgentOf(Long userId, Set<Long> todoProcessIds) {
        try {
            // 只看最近 7 天的催办：陈年催办一直挂在桌宠周围没有意义
            LocalDateTime weekAgo = LocalDateTime.now().minusDays(7);
            // aoa_process_urge 是催办表，to_user_id 是被催的人，from_user_id 是催办人
            // 两个 ? 按顺序对应 userId 和 weekAgo；LIMIT 50 防止极端数据把桌宠拖慢
            List<Map<String, Object>> urges = jdbc.queryForList(
                    "SELECT process_id, from_user_id, create_time FROM aoa_process_urge " +
                    "WHERE to_user_id=? AND create_time>=? ORDER BY create_time DESC LIMIT 50", userId, weekAgo);
            if (urges.isEmpty()) return null;

            // 按流程聚合：催办次数 + 最近催办人/时间
            // counts 每个流程被催次数、lastUrger 最近一个催办人、lastTime 最近一次催办时间
            // 上面 SQL 已按时间倒序，所以 putIfAbsent 留下的一定是最新的那条
            Map<Long, Integer> counts = new LinkedHashMap<>();
            Map<Long, Long> lastUrger = new LinkedHashMap<>();
            Map<Long, LocalDateTime> lastTime = new LinkedHashMap<>();
            for (Map<String, Object> u : urges) {
                Long pid = u.get("process_id") == null ? null : ((Number) u.get("process_id")).longValue();
                if (pid == null) continue;
                counts.merge(pid, 1, Integer::sum);   // merge：键不存在就先放 1，已存在则把旧值 +1（累计催办次数）
                lastUrger.putIfAbsent(pid, u.get("from_user_id") == null ? null : ((Number) u.get("from_user_id")).longValue());
                Object ts = u.get("create_time");
                if (ts instanceof java.sql.Timestamp t) lastTime.putIfAbsent(pid, t.toLocalDateTime());
            }
            // 催办历史不会因审批通过而删除，只保留仍在「待我审批」列表里的流程
            if (todoProcessIds != null) counts.keySet().removeIf(pid -> !todoProcessIds.contains(pid));
            if (counts.isEmpty()) return null;

            LocalDateTime now = LocalDateTime.now();
            List<Map<String, Object>> items = new ArrayList<>();
            for (Long pid : counts.keySet()) {
                // 逐条查流程主表拿标题与表单，? 是流程编号；查不到就跳过（流程可能已被删除）
                Map<String, Object> p = jdbc.queryForList(
                        "SELECT process_name, apply_time, form_json FROM aoa_process WHERE process_id=?", pid)
                        .stream().findFirst().orElse(null);
                if (p == null) continue;
                String pname = String.valueOf(p.get("process_name") == null ? "流程" : p.get("process_name"));
                LocalDateTime deadline = extractDeadline(p);
                LocalDateTime urgeAt = lastTime.getOrDefault(pid, now);

                String level = "P2";
                // 流程没有可解析的截止时间时，文案用这句兜底
                String deadlineText = "请尽快处理";
                if (deadline != null) {
                    long totalMin = java.time.Duration.between(urgeAt, deadline).toMinutes();
                    long leftMin = java.time.Duration.between(now, deadline).toMinutes();
                    // 两条口径取更急的那个：① 绝对剩余时间——明天早上要请的假，剩 20 小时就该催，
                    // 不能因为「催办时还剩 100%」被算成不紧急；② 相对进度——催得晚、剩余比例低同样升级
                    double ratio = totalMin <= 0 ? 0 : (double) leftMin / totalMin;
                    // 三个条件任一成立即升为 P0：leftMin<0 已超时；leftMin<=360 剩不到 6 小时（360 分钟）；ratio<=0.2 剩余比例不足 20%
                    if (leftMin < 0 || leftMin <= 360 || ratio <= 0.2) {
                        level = "P0";
                        // leftMin 为负说明已超时，取绝对值换算小时；Math.max(1,...) 避免显示「剩 0 小时」
                        deadlineText = leftMin < 0 ? ("已超时 " + (-leftMin / 60) + " 小时")
                                : leftMin < 60 ? ("距截止仅剩 " + Math.max(1, leftMin) + " 分钟")
                                : ("距截止仅剩 " + Math.max(1, leftMin / 60) + " 小时");
                    } else if (leftMin <= 1440 || ratio <= 0.5) {
                        level = "P1";
                        // 两个条件任一成立即降为 P1：leftMin<=1440 剩不到 24 小时（1440 分钟）；ratio<=0.5 剩余比例不足 50%
                        deadlineText = leftMin < 60 ? ("距截止约 " + Math.max(1, leftMin) + " 分钟")
                                : ("距截止约 " + (leftMin / 60) + " 小时");
                    } else {
                        // 1440 是一天的分钟数，剩余时间较长时按天显示更直观
                        deadlineText = "距截止 " + (leftMin / 1440) + " 天";
                    }
                }

                String urger = urgerName(lastUrger.get(pid));
                String bubble = switch (level) {
                    case "P0" -> "🔥 紧急催办：" + urger + "催你办【" + pname + "】，" + deadlineText + "！";
                    case "P1" -> urger + "催你办【" + pname + "】，" + deadlineText;
                    default -> urger + "催了【" + pname + "】，" + deadlineText;
                };
                String action = switch (level) {
                    // action 是桌宠动作白名单：angry 生气、wave 招手、remind 提醒，前端只认这三个值
                    case "P0" -> "angry";
                    case "P1" -> "wave";
                    default -> "remind";
                };
                // 围绕桌宠的小气泡文案：精练+可爱，完整信息放 bubble/tooltip
                // 流程标题去掉「-」后面的子标题再截 8 个字，小气泡放不下长标题
                String shortName = pname.replaceAll("-.*$", "").trim();
                if (shortName.length() > 8) shortName = shortName.substring(0, 8);
                String shortText = switch (level) {
                    case "P0" -> "🔥" + shortName + "催你啦";
                    case "P1" -> "⏰" + shortName + "快点哦";
                    default -> "💬" + shortName + "等你";
                };

                // 前端用的催办卡片字段：level 优先级、urges 催办人、deadlineText 截止说明、bubble 完整气泡、short 小气泡、action 动作
                Map<String, Object> row = new LinkedHashMap<>();
                // 紧急程度：P0/P1/P2，决定卡片颜色与排序
                row.put("level", level);
                // 流程编号：点卡片跳待办详情用
                row.put("processId", pid);
                // 流程标题：气泡里显示"XX 报销单"这类文字
                row.put("processName", pname);
                // 催办人姓名：命中的那条催办消息是谁发的
                row.put("urges", urger);
                // 催办次数：同一流程被催了几次，次数越多越急
                row.put("urgeCount", counts.get(pid));
                // 截止说明：如"已逾期 2 天"或"还剩 3 小时"
                row.put("deadlineText", deadlineText);
                // 跳转链接：直达待办详情弹窗
                row.put("link", "/process/myTodo?detail=" + pid);
                // 完整气泡文案：桌宠弹出时显示的长句
                row.put("bubble", bubble);
                // 短气泡文案：桌宠头顶的小标签（带 emoji）
                row.put("short", shortText);
                // 快捷动作：卡片上按钮要调的动作名（如"去处理"）
                row.put("action", action);
                // 最近一次催办时间：卡片右下角显示"3 分钟前"
                row.put("lastTime", urgeAt.toString());
                items.add(row);
            }
            if (items.isEmpty()) return null;

            // 主催办：全部里取最紧急的（决定桌宠动作/状态）
            // P0=0、P1=1、P2=2，数字越小越紧急，min 取到的那条当主催办
            Map<String, Object> main = items.stream()
                    .min((a, b) -> {
                        int la = "P0".equals(a.get("level")) ? 0 : ("P1".equals(a.get("level")) ? 1 : 2);
                        int lb = "P0".equals(b.get("level")) ? 0 : ("P1".equals(b.get("level")) ? 1 : 2);
                        return Integer.compare(la, lb);
                    }).orElse(items.get(0));

            // 展示给桌宠的：按最近催办时间倒序，只取最新 4 条围绕桌宠
            // 4 条是桌宠周围摆得下的上限，其余条数通过 total 提示
            items.sort((a, b) -> String.valueOf(b.get("lastTime")).compareTo(String.valueOf(a.get("lastTime"))));
            List<Map<String, Object>> latest = items.size() > 4 ? new ArrayList<>(items.subList(0, 4)) : items;

            Map<String, Object> result = new LinkedHashMap<>(main);
            result.put("items", latest);
            result.put("total", items.size());
            return result;
        } catch (Exception e) {
            log.warn("桌宠紧急催办计算失败 userId={} reason={}", userId, e.getMessage());
            return null;
        }
    }

    /** 催办人显示名：真实姓名优先，兜底登录名 */
    private String urgerName(Long uid) {
        // 查不到用户或姓名都为空时统一显示「同事」，不让界面出现空白
        if (uid == null) return "同事";
        try {
            List<Map<String, Object>> us = jdbc.queryForList("SELECT user_realname,user_name FROM aoa_user WHERE user_id=?", uid);
            if (!us.isEmpty()) {
                Object real = us.get(0).get("user_realname");
                Object login = us.get(0).get("user_name");
                return real != null && !real.toString().isBlank() ? real.toString()
                        : (login == null ? "同事" : login.toString());
            }
        } catch (Exception ignored) {}
        return "同事";
    }

    /** 从 form_json 提取截止时间：startTime / endTime / dueDate / dateRange 末尾；都没有用 apply_time+3天 */
    private LocalDateTime extractDeadline(Map<String, Object> proc) {
        try {
            Object fj = proc.get("form_json");
            if (fj != null) {
                // 表单可能已经是 Map，也可能是 JSON 字符串，统一转成 Map 再取值
                Map<?, ?> form = fj instanceof Map<?, ?> m ? m : mapper.readValue(fj.toString(), Map.class);
                // 请假/出差/加班这类「某个时刻开始」的申请，开始时间就是最晚审批时点：
                // 过了开始时间再批就没意义了。所以 startTime 排在最前，其余才是结束类时间。
                for (String key : List.of("startTime", "endTime", "dueDate", "deadline", "endDate")) {
                    Object v = form.get(key);
                    if (v != null && !v.toString().isBlank()) {
                        // 只取前 16 个字符（yyyy-MM-dd HH:mm），后面可能还带秒或时区
                        try { return LocalDateTime.parse(v.toString().replace('T', ' ').substring(0, 16), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")); }
                        catch (Exception ignored) {}
                    }
                }
                // 日期区间形如「2026-01-01 至 2026-01-05」，取「至」后面那段当截止时间
                Object range = form.get("dateRange");
                if (range != null && range.toString().contains("至")) {
                    String tail = range.toString().substring(range.toString().lastIndexOf("至") + 1).trim();
                    try { return LocalDateTime.parse(tail.substring(0, 16), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")); }
                    catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        Object at = proc.get("apply_time");
        // 表单里没有截止时间就按申请时间 +3 天估算，3 天是流程的默认处理时限
        if (at instanceof java.sql.Timestamp t) return t.toLocalDateTime().plusDays(3);
        return null;
    }

    /** 白名单式拼 SET：只有前端传了这个键才追加「列名=?,」，值按顺序进 args 占位符。 */
    private void appendIfPresent(StringBuilder sql, List<Object> args,
                                 Map<String, Object> body, String jsonKey, String column) {
        if (!body.containsKey(jsonKey)) return;
        sql.append(column).append("=?, ");
        args.add(body.get(jsonKey));
    }

    /** 把一次桌宠动作写入 aoa_pet_action_log：6 个 ? 依次是用户、意图、参数 JSON、是否确认（1/0）、结果、说明。 */
    private void audit(Long userId, String intent, Map<String, Object> params,
                       boolean confirmed, String result, String message) {
        try {
            // params 可能为 null，落库前统一成空对象 {}，保证 params_json 是合法 JSON
            // message 截到 490 字，防止超长文案把日志列撑爆导致写库失败
            jdbc.update("INSERT INTO aoa_pet_action_log(user_id,intent,params_json,confirmed,result,message) VALUES(?,?,?,?,?,?)",
                    userId, intent, mapper.writeValueAsString(params == null ? Map.of() : params),
                    confirmed ? 1 : 0, result, message == null ? "" : message.substring(0, Math.min(490, message.length())));
        } catch (Exception e) {
            // 审计失败只记日志，不能影响用户已经看到的执行结果
            log.warn("桌宠审计日志写入失败 userId={} intent={} reason={}", userId, intent, e.getMessage());
        }
    }

    /** 安全调用：任一业务服务超时或报错都降级成空列表，桌宠面板照常渲染（safeLong/safeInt 同理降级为 0）。 */
    private List<Map<String, Object>> safeList(java.util.function.Supplier<List<Map<String, Object>>> s) {
        try { return s.get(); }
        catch (Exception e) { log.warn("桌宠聚合数据失败 reason={}", e.getMessage()); return List.of(); }
    }

    /** 取 long 计数：接口超时或报错时降级为 0，桌宠面板照常显示。 */
    private long safeLong(java.util.function.LongSupplier s) {
        try { return s.getAsLong(); }
        catch (Exception e) { log.warn("桌宠计数失败 reason={}", e.getMessage()); return 0; }
    }

    /** 取 int 计数：接口超时或报错时降级为 0，与 safeList/safeLong 同一套降级策略。 */
    private int safeInt(java.util.function.IntSupplier s) {
        try { return s.getAsInt(); }
        catch (Exception e) { log.warn("桌宠计数失败 reason={}", e.getMessage()); return 0; }
    }

    /** 把接口返回的数字转成 Long：null 或不是数字都返回 null，交给上层按「没有值」处理。 */
    private Long toLong(Object o) {
        if (o == null) return null;
        try { return Long.valueOf(o.toString()); } catch (NumberFormatException e) { return null; }
    }
}
