package com.oacloud.system.service.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.api.ai.AiClient;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.service.MeetingService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 【演示功能7·线上会议】会议助手实现：会议创建/冲突检测/邀请/线上入会。
 * 数据表：aoa_meeting（会议主表，含 meeting_mode OFFLINE/ONLINE 与 meeting_no 会议号）、
 * aoa_meeting_invite（参会邀请）、aoa_meeting_room（物理会议室）。
 * 线上会议口径：不占会议室、不做冲突检测、免审批，创建即生效并自动生成会议号。
 *
 * 两条关键设计：
 *   1) 状态派生而非存库——库里只存 PLANNED/CANCELLED，进行中/已结束由当前时间实时推算，
 *      省掉定时刷库，也不会出现"状态更新延迟"；
 *   2) 强制结束就是改 end_time——各端每秒比对结束时间，改完自动离场，不需要推送通道。
 */
@Service
@RequiredArgsConstructor
public class MeetingServiceImpl implements MeetingService {

    private final JdbcTemplate jdbcTemplate;
    private final PermissionGuard permissionGuard;
    private final AiClient aiClient;

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 【演示功能7·新建会议】创建会议：线上会议（meetingMode=ONLINE 或不选会议室）
     * 免审批、创建即生效，自动生成会议号并给参会人写邀请；线下会议需校验会议室与时间冲突。
     * 主表 aoa_meeting，邀请记录 aoa_meeting_invite。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> createMeeting(Long requesterId, Map<String, Object> params) {
        permissionGuard.require(requesterId, "meeting:assistant");

        Long roomId = toLong(params.get("roomId"));
        String theme = str(params.get("theme"));
        Long hostUserId = toLong(params.get("hostUserId"));
        String startTime = str(params.get("startTime"));
        String endTime = str(params.get("endTime"));
        List<Long> participantIds = parseParticipantIdsStrict(params.get("participantIds"));

        // 线上会议：不占物理会议室，所以没有房间、不做冲突检测、免审批，创建即生效
        boolean online = roomId == null || "ONLINE".equalsIgnoreCase(str(params.get("meetingMode")));

        if (theme.isBlank() || startTime.isBlank() || endTime.isBlank()) {
            throw new BusinessException("主题、开始/结束时间必填");
        }
        // 主持人与参会人必须回库核验：AI 可能把姓名臆造成 123456 这类编号，
        // 不校验就会创建成功、但邀请记录写给不存在的人，实际参会人永远收不到通知。
        if (hostUserId == null) hostUserId = requesterId;
        validateMeetingUsers(Collections.singletonList(hostUserId), "主持人");
        validateMeetingUsers(participantIds, "参会人");
        if (!online) {
            validateRoom(roomId);
            List<Map<String, Object>> conflicts = findConflicts(roomId, startTime, endTime, null);
            if (!conflicts.isEmpty()) {
                throw new BusinessException("该时间段与 " + conflicts.size() + " 个会议冲突：" + conflicts.get(0).get("theme"));
            }
        }

        String participantsJson = participantIds.isEmpty() ? "[]" : JSON.toJSONString(participantIds);
        String meetingNo = online ? generateMeetingNo() : null;
        jdbcTemplate.update(
                "INSERT INTO aoa_meeting(room_id, meeting_no, meeting_mode, theme, host_user_id, participant_ids, " +
                        "start_time, end_time, status, create_by, create_time) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                roomId, meetingNo, online ? "ONLINE" : "OFFLINE", theme, hostUserId, participantsJson,
                startTime, endTime, "PLANNED", requesterId, new Date());
        Long meetingId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        if (online) saveInvites(meetingId, participantIds, hostUserId);
        return detail(requesterId, meetingId);
    }

    /**
     * 修改会议：未传的字段沿用原值（部分更新语义）。
     * 改时间/房间后要重新做冲突检测；录音与转写文本按"传了才改"处理，避免普通编辑把历史录音清空。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> updateMeeting(Long requesterId, Long meetingId, Map<String, Object> params) {
        permissionGuard.require(requesterId, "meeting:assistant");
        Map<String, Object> exist = findById(meetingId);
        if (exist == null || "CANCELLED".equals(exist.get("status"))) {
            throw new BusinessException("会议不存在或已取消");
        }

        Long roomId = params.containsKey("roomId") ? toLong(params.get("roomId")) : toLong(exist.get("room_id"));
        String theme = params.containsKey("theme") ? str(params.get("theme")) : str(exist.get("theme"));
        Long hostUserId = params.containsKey("hostUserId") ? toLong(params.get("hostUserId")) : toLong(exist.get("host_user_id"));
        String startTime = params.containsKey("startTime") ? str(params.get("startTime")) : str(exist.get("start_time"));
        String endTime = params.containsKey("endTime") ? str(params.get("endTime")) : str(exist.get("end_time"));
        List<Long> participantIds = params.containsKey("participantIds") ? parseParticipantIdsStrict(params.get("participantIds"))
                : parseLongList(exist.get("participant_ids"));

        // 修改会议同样核验：不能把参会人改成不存在的用户编号
        validateMeetingUsers(Collections.singletonList(hostUserId), "主持人");
        validateMeetingUsers(participantIds, "参会人");

        List<Map<String, Object>> conflicts = findConflicts(roomId, startTime, endTime, meetingId);
        if (!conflicts.isEmpty()) {
            throw new BusinessException("该时间段与 " + conflicts.size() + " 个会议冲突：" + conflicts.get(0).get("theme"));
        }

        // 录音路径与转写文本按"传了才改"处理，避免普通编辑会议时把历史录音清空
        StringBuilder sql = new StringBuilder(
                "UPDATE aoa_meeting SET room_id=?, theme=?, host_user_id=?, participant_ids=?, start_time=?, end_time=?");
        List<Object> args = new ArrayList<>(Arrays.asList(
                roomId, theme, hostUserId, JSON.toJSONString(participantIds), startTime, endTime));
        if (params.containsKey("recordFile")) {
            sql.append(", record_file=?");
            args.add(str(params.get("recordFile")));
        }
        if (params.containsKey("transcriptText")) {
            sql.append(", transcript_text=?");
            args.add(str(params.get("transcriptText")));
        }
        sql.append(" WHERE meeting_id=? AND is_deleted=0");
        args.add(meetingId);
        jdbcTemplate.update(sql.toString(), args.toArray());
        return detail(requesterId, meetingId);
    }

    /** 取消会议：主持人本人可取消；其他人仍需 meeting:assistant 管理权限。只改 status 为 CANCELLED，数据保留可追溯。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelMeeting(Long requesterId, Long meetingId) {
        Map<String, Object> exist = findById(meetingId);
        if (exist == null) throw new BusinessException("会议不存在");
        if ("CANCELLED".equals(String.valueOf(exist.get("status")))) throw new BusinessException("会议已取消");
        Long hostUserId = toLong(exist.get("host_user_id"));
        // 主持人可以取消自己主持的会议；非主持人仍走原来的会议管理权限校验
        if (requesterId == null || !requesterId.equals(hostUserId)) {
            permissionGuard.require(requesterId, "meeting:assistant");
        }
        if ("ENDED".equals(deriveStatus(exist.get("status"), exist.get("start_time"), exist.get("end_time")))) {
            throw new BusinessException("会议已结束，不能取消");
        }
        int rows = jdbcTemplate.update(
                "UPDATE aoa_meeting SET status='CANCELLED' WHERE meeting_id=? AND is_deleted=0 AND status!='CANCELLED'",
                meetingId);
        if (rows == 0) throw new BusinessException("会议不存在或已取消");
    }

    /**
     * 会议分页列表：动态拼 WHERE 条件，状态筛选走 derivedStatusWhere 的时间比较而非直接比字段。
     */
    @Override
    public PageResult<Map<String, Object>> page(Long requesterId, Long current, Long size,
                                                 Long roomId, String status, String keyword,
                                                 String startDate, String endDate, String meetingMode) {
        permissionGuard.require(requesterId, "meeting:assistant");
        long cur = Math.max(1, current == null ? 1 : current);
        long ps = Math.min(Math.max(1, size == null ? 10 : size), 100);

        StringBuilder where = new StringBuilder("WHERE m.is_deleted=0");
        List<Object> args = new ArrayList<>();
        if (roomId != null) { where.append(" AND m.room_id=?"); args.add(roomId); }
        if (status != null && !status.isBlank()) { where.append(derivedStatusWhere(status, args)); }
        if (meetingMode != null && !meetingMode.isBlank()) { where.append(" AND m.meeting_mode=?"); args.add(meetingMode); }
        if (keyword != null && !keyword.isBlank()) { where.append(" AND m.theme LIKE ?"); args.add("%" + keyword + "%"); }
        if (startDate != null && !startDate.isBlank()) { where.append(" AND DATE(m.start_time)>=?"); args.add(startDate); }
        if (endDate != null && !endDate.isBlank()) { where.append(" AND DATE(m.end_time)<=?"); args.add(endDate); }

        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM aoa_meeting m " + where, Long.class, args.toArray());
        args.add((cur - 1) * ps);
        args.add(ps);
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
                "SELECT m.meeting_id AS meetingId, m.room_id AS roomId, m.theme, m.host_user_id AS hostUserId, " +
                        "m.participant_ids AS participantIds, m.start_time AS startTime, m.end_time AS endTime, " +
                        "m.status, m.minutes_content AS minutesContent, m.action_items AS actionItems, " +
                        "m.raw_minutes AS rawMinutes, m.record_file AS recordFile, m.transcript_text AS transcriptText, " +
                        "m.meeting_no AS meetingNo, m.meeting_mode AS meetingMode, " +
                        "r.room_name AS roomName, u.user_realname AS hostName " +
                        "FROM aoa_meeting m LEFT JOIN aoa_meeting_room r ON m.room_id=r.meeting_room_id " +
                        "LEFT JOIN aoa_user u ON u.user_id=m.host_user_id " + where +
                        " ORDER BY m.start_time DESC LIMIT ?,?", args.toArray());
        return PageResult.of(enrich(records), total == null ? 0L : total, cur, ps);
    }

    /**
     * 会议室时间冲突检测：区间重叠判断。
     * 条件 (start < 传入end AND end > 传入start) OR (start >= 传入start AND start < 传入end)
     * 覆盖"包含、被包含、左交、右交"四种重叠形态；excludeMeetingId 用于改会时排除自身。
     */
    @Override
    public List<Map<String, Object>> findConflicts(Long roomId, String startTime, String endTime, Long excludeMeetingId) {
        if (roomId == null || startTime == null || endTime == null) return Collections.emptyList();
        StringBuilder sql = new StringBuilder(
                "SELECT meeting_id AS meetingId, theme, start_time AS startTime, end_time AS endTime " +
                        "FROM aoa_meeting WHERE room_id=? AND is_deleted=0 AND status!='CANCELLED' " +
                        "AND ((start_time<? AND end_time>?) OR (start_time>=? AND start_time<?))");
        List<Object> args = new ArrayList<>(Arrays.asList(roomId, endTime, startTime, startTime, endTime));
        if (excludeMeetingId != null) { sql.append(" AND meeting_id!=?"); args.add(excludeMeetingId); }
        sql.append(" ORDER BY start_time");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    /**
     * 管理员治理：全部线上会议台账。
     * 只给「看」的能力，不含开会、派任务、生成纪要等任何业务动作。
     */
    @Override
    public PageResult<Map<String, Object>> adminLivePage(Long requesterId, Long current, Long size,
                                                          String keyword, String status) {
        permissionGuard.require(requesterId, "meeting:live:read");
        long cur = Math.max(1, current == null ? 1 : current);
        long ps = Math.min(Math.max(1, size == null ? 10 : size), 100);

        StringBuilder where = new StringBuilder(
                "FROM aoa_meeting m LEFT JOIN aoa_user u ON u.user_id=m.host_user_id " +
                        "WHERE m.is_deleted=0 AND m.meeting_mode='ONLINE'");
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) { where.append(derivedStatusWhere(status.trim(), args)); }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (m.theme LIKE ? OR m.meeting_no LIKE ?)");
            args.add("%" + keyword.trim() + "%");
            args.add("%" + keyword.trim() + "%");
        }

        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) " + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add((cur - 1) * ps);
        pageArgs.add(ps);
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
                "SELECT m.meeting_id AS meetingId, m.meeting_no AS meetingNo, m.theme, " +
                        "m.host_user_id AS hostUserId, u.user_realname AS hostName, " +
                        "m.start_time AS startTime, m.end_time AS endTime, m.status, " +
                        "CASE WHEN COALESCE(m.record_file,'')<>'' THEN 1 ELSE 0 END AS hasRecord, " +
                        "CASE WHEN COALESCE(m.transcript_text,'')<>'' THEN 1 ELSE 0 END AS hasTranscript, " +
                        "CASE WHEN COALESCE(m.minutes_content,'')<>'' THEN 1 ELSE 0 END AS hasMinutes " +
                        where + " ORDER BY m.start_time DESC LIMIT ?,?", pageArgs.toArray());
        return PageResult.of(enrich(records), total == null ? 0L : total, cur, ps);
    }

    /**
     * 强制结束：把 end_time 提前到当前时刻。
     * 各端每秒都在比对结束时间，改完所有人立刻自动离场，不需要额外的推送通道。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void endMeetingNow(Long requesterId, Long meetingId) {
        permissionGuard.require(requesterId, "meeting:live:manage");
        int rows = jdbcTemplate.update(
                "UPDATE aoa_meeting SET end_time=? WHERE meeting_id=? AND is_deleted=0 AND status!='CANCELLED'",
                Timestamp.valueOf(LocalDateTime.now().withNano(0)), meetingId);
        if (rows == 0) throw new BusinessException("会议不存在或已取消");
    }

    @Override
    public Map<String, Object> detail(Long requesterId, Long meetingId) {
        // 治理角色（meeting:live:read）也要能看详情里的录音/纪要，业务角色走原来的 meeting:assistant
        if (!permissionGuard.hasPermission(requesterId, "meeting:assistant")
                && !permissionGuard.hasPermission(requesterId, "meeting:live:read")) {
            throw new BusinessException("权限不足：meeting:assistant");
        }
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
                "SELECT m.meeting_id AS meetingId, m.room_id AS roomId, m.theme, m.host_user_id AS hostUserId, " +
                        "m.participant_ids AS participantIds, m.start_time AS startTime, m.end_time AS endTime, " +
                        "m.status, m.minutes_content AS minutesContent, m.action_items AS actionItems, " +
                        "m.raw_minutes AS rawMinutes, m.record_file AS recordFile, m.transcript_text AS transcriptText, " +
                        "m.meeting_no AS meetingNo, m.meeting_mode AS meetingMode, " +
                        "r.room_name AS roomName " +
                        "FROM aoa_meeting m LEFT JOIN aoa_meeting_room r ON m.room_id=r.meeting_room_id " +
                        "WHERE m.meeting_id=? AND m.is_deleted=0", meetingId);
        if (records.isEmpty()) throw new BusinessException("会议不存在");
        return enrich(records).get(0);
    }

    /**
     * 生成会议纪要：优先用会议转写文本，其次用手写记录，都没有就用主题+时间兜底。
     * 调用 AI 模块的 /internal/generate 接口，再解析出待办事项存库。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> generateMinutes(Long requesterId, Long meetingId, String rawText) {
        permissionGuard.require(requesterId, "meeting:assistant");
        Map<String, Object> meeting = findById(meetingId);
        if (meeting == null) throw new BusinessException("会议不存在");

        // 有转写文本时优先用它当纪原料（比手写 raw_minutes 完整），其次才是手写记录
        String text;
        if (rawText != null && !rawText.isBlank()) {
            text = rawText;
        } else {
            String transcript = str(meeting.get("transcript_text"));
            text = transcript.isBlank() ? str(meeting.get("raw_minutes")) : transcript;
        }
        if (text.isBlank()) {
            text = "会议主题：" + meeting.get("theme") + "，时间：" + meeting.get("start_time") + " 到 " + meeting.get("end_time");
        }

        String prompt = "你是一名专业的会议助理。请根据以下会议内容整理一份结构化会议纪要，并提取待办事项。\n" +
                "输出格式要求：\n" +
                "1. 会议摘要：用 3-5 句话总结会议要点；\n" +
                "2. 决议事项：用条目列出；\n" +
                "3. 待办事项：每条用「@执行人 任务内容（截止日期）」格式；\n\n" +
                "会议内容：\n" + text;

        R<Map<String, Object>> r = aiClient.generate(requesterId, Map.of(
                "systemPrompt", "你是一个专业的会议助理，只输出会议纪要，不输出解释。",
                "userPrompt", prompt));
        if (r.getCode() != 200 || r.getData() == null) {
            throw new BusinessException("AI 生成纪要失败：" + (r.getMsg() == null ? "未知错误" : r.getMsg()));
        }
        // /api/ai/internal/generate 返回的字段是 text（见 AiInternalController#generate），
        // 之前这里读的是 content，永远取不到值，导致纪要 100% 抛「AI 未返回有效纪要内容」。
        // 保留 content 兜底，兼容以后接口字段调整。
        String generated = str(r.getData().get("text"));
        if (generated.isBlank()) {
            generated = str(r.getData().get("content"));
        }
        if (generated.isBlank()) {
            throw new BusinessException("AI 未返回有效纪要内容");
        }

        List<Map<String, Object>> actionItems = parseActionItems(generated, str(meeting.get("start_time")));
        jdbcTemplate.update(
                "UPDATE aoa_meeting SET raw_minutes=?, minutes_content=?, action_items=? WHERE meeting_id=?",
                text, generated, actionItems.isEmpty() ? "[]" : JSON.toJSONString(actionItems), meetingId);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("minutesContent", generated);
        result.put("actionItems", actionItems);
        return result;
    }

    /** 日程视图：某一天的所有会议室 + 当天会议，前端画成时间轴。 */
    @Override
    public Map<String, Object> timeline(String date, Long requesterId) {
        permissionGuard.require(requesterId, "meeting:assistant");
        String day = normalizeDate(date);

        List<Map<String, Object>> rooms = jdbcTemplate.queryForList(
                "SELECT meeting_room_id AS roomId, room_name AS roomName, room_code AS roomCode, capacity, " +
                        "room_type AS roomType, location, floor_no AS floorNo, available_status AS availableStatus " +
                        "FROM aoa_meeting_room WHERE is_deleted=0 " +
                        "ORDER BY (floor_no IS NULL), floor_no DESC, room_name");

        List<Map<String, Object>> meetings = jdbcTemplate.queryForList(
                "SELECT m.meeting_id AS meetingId, m.room_id AS roomId, m.theme, m.host_user_id AS hostUserId, " +
                        "u.user_realname AS hostName, m.start_time AS startTime, m.end_time AS endTime, m.status, " +
                        "m.meeting_no AS meetingNo, m.meeting_mode AS meetingMode, " +
                        "m.minutes_content AS minutesContent, m.participant_ids AS participantIds " +
                        "FROM aoa_meeting m LEFT JOIN aoa_user u ON u.user_id = m.host_user_id " +
                        "WHERE m.is_deleted=0 AND m.status<>'CANCELLED' AND DATE(m.start_time)=? " +
                        "ORDER BY m.start_time", day);
        for (Map<String, Object> row : meetings) {
            row.put("status", deriveStatus(row.get("status"), row.get("startTime"), row.get("endTime")));
            row.put("hasMinutes", !str(row.get("minutesContent")).isBlank());
            row.put("participantCount", toLongList(row.get("participantIds")).size());
            row.remove("participantIds");
            row.remove("minutesContent");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("date", day);
        result.put("rooms", rooms);
        result.put("meetings", meetings);
        return result;
    }

    /** 当天所有冲突会议对：自连接 aoa_meeting，用 a.meeting_id<b.meeting_id 保证每对只出现一次。 */
    @Override
    public List<Map<String, Object>> conflictPairs(String date, Long requesterId) {
        permissionGuard.require(requesterId, "meeting:assistant");
        String day = normalizeDate(date);
        return jdbcTemplate.queryForList(
                "SELECT r.meeting_room_id AS roomId, r.room_name AS roomName, " +
                        "a.meeting_id AS firstMeetingId, a.theme AS firstTheme, a.start_time AS firstStartTime, a.end_time AS firstEndTime, " +
                        "b.meeting_id AS secondMeetingId, b.theme AS secondTheme, b.start_time AS secondStartTime, b.end_time AS secondEndTime " +
                        "FROM aoa_meeting a JOIN aoa_meeting b ON a.room_id=b.room_id AND a.meeting_id<b.meeting_id " +
                        "JOIN aoa_meeting_room r ON r.meeting_room_id=a.room_id " +
                        "WHERE a.is_deleted=0 AND b.is_deleted=0 AND a.status<>'CANCELLED' AND b.status<>'CANCELLED' " +
                        "AND DATE(a.start_time)=? AND a.start_time<b.end_time AND b.start_time<a.end_time " +
                        "ORDER BY a.start_time", day);
    }

    /** 未来 24 小时的会议：附带是否进行中、还有几分钟开始，供首页"即将开始"卡片使用。 */
    @Override
    public List<Map<String, Object>> upcoming(Long requesterId) {
        permissionGuard.require(requesterId, "meeting:assistant");
        LocalDateTime now = LocalDateTime.now();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT m.meeting_id AS meetingId, m.theme, m.room_id AS roomId, r.room_name AS roomName, r.capacity, " +
                        "m.start_time AS startTime, m.end_time AS endTime, m.host_user_id AS hostUserId, " +
                        "u.user_realname AS hostName, m.participant_ids AS participantIds, " +
                        "m.meeting_no AS meetingNo, m.meeting_mode AS meetingMode, " +
                        "m.minutes_content AS minutesContent " +
                        "FROM aoa_meeting m LEFT JOIN aoa_meeting_room r ON r.meeting_room_id=m.room_id " +
                        "LEFT JOIN aoa_user u ON u.user_id=m.host_user_id " +
                        "WHERE m.is_deleted=0 AND m.status='PLANNED' AND m.end_time>=NOW() " +
                        "AND m.start_time<=DATE_ADD(NOW(), INTERVAL 1 DAY) ORDER BY m.start_time LIMIT 20");
        for (Map<String, Object> row : rows) {
            LocalDateTime start = parseTime(row.get("startTime"));
            LocalDateTime end = parseTime(row.get("endTime"));
            List<Long> participants = toLongList(row.get("participantIds"));
            row.put("participantCount", participants.size());
            row.put("hasMinutes", !str(row.get("minutesContent")).isBlank());
            row.put("ongoing", start != null && end != null && !now.isBefore(start) && now.isBefore(end));
            row.put("minutesToStart", start == null ? null : ChronoUnit.MINUTES.between(now, start));
            row.remove("participantIds");
            row.remove("minutesContent");
        }
        return rows;
    }

    /* =============== 线上会议邀请 =============== */

    /**
     * 我的线上会议列表：主持 + 受邀两类都返回。
     * 主持人不写邀请记录，所以用 host_user_id=? OR i.user_id=? 两条条件合并。
     */
    @Override
    public List<Map<String, Object>> myInvites(Long userId) {
        // 我主持的会议也要出现在自己的「线上参会」列表里（主持人不写邀请记录，用 host_user_id 判定）
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT m.meeting_id AS meetingId, m.meeting_no AS meetingNo, m.theme, " +
                        "m.start_time AS startTime, m.end_time AS endTime, m.status, " +
                        "i.status AS inviteStatus, u.user_realname AS hostName, " +
                        "(m.host_user_id=?) AS isHost " +
                        "FROM aoa_meeting m " +
                        "LEFT JOIN aoa_meeting_invite i ON i.meeting_id=m.meeting_id AND i.user_id=? " +
                        "LEFT JOIN aoa_user u ON u.user_id = m.host_user_id " +
                        "WHERE m.is_deleted=0 AND m.status<>'CANCELLED' " +
                        "AND m.meeting_mode='ONLINE' AND m.end_time>=NOW() " +
                        "AND (m.host_user_id=? OR i.user_id=?) " +
                        "ORDER BY m.start_time",
                userId, userId, userId, userId);
        for (Map<String, Object> row : rows) {
            row.put("status", deriveStatus(row.get("status"), row.get("startTime"), row.get("endTime")));
        }
        return rows;
    }

    /**
     * 按会议号解析会议（入会入口）：只认线上会议。
     * 同时兼容旧的 "M{会议ID}" 写法，老链接不会失效。
     */
    @Override
    public Map<String, Object> resolveByNo(String meetingNo, Long requesterId) {
        if (meetingNo == null || meetingNo.isBlank()) return null;
        String no = meetingNo.trim();
        // 兼容旧格式 M{会议ID}
        java.util.regex.Matcher legacy = java.util.regex.Pattern.compile("^M(\\d+)$").matcher(no);
        List<Map<String, Object>> list = jdbcTemplate.queryForList(
                "SELECT m.meeting_id AS meetingId, m.meeting_no AS meetingNo, m.theme, m.status, " +
                        "m.host_user_id AS hostUserId, u.user_realname AS hostName, " +
                        "m.start_time AS startTime, m.end_time AS endTime " +
                        "FROM aoa_meeting m LEFT JOIN aoa_user u ON u.user_id=m.host_user_id " +
                        "WHERE m.is_deleted=0 AND m.status<>'CANCELLED' AND m.meeting_mode='ONLINE' AND " +
                        (legacy.matches() ? "m.meeting_id=?" : "m.meeting_no=?"),
                legacy.matches() ? (Object) Long.valueOf(legacy.group(1)) : no);
        if (list.isEmpty()) return null;
        Map<String, Object> row = list.get(0);
        row.put("status", deriveStatus(row.get("status"), row.get("startTime"), row.get("endTime")));
        Object hostUserId = row.get("hostUserId");
        row.put("isHost", requesterId != null && requesterId.equals(
                hostUserId instanceof Number n ? n.longValue() : hostUserId));
        return row;
    }

    /** 未读邀请数：首页红点用。只统计未结束、未取消的线上会议邀请。 */
    @Override
    public int inviteUnreadCount(Long userId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_meeting_invite i JOIN aoa_meeting m ON m.meeting_id = i.meeting_id " +
                        "WHERE i.user_id=? AND i.status='PENDING' AND m.is_deleted=0 AND m.status<>'CANCELLED' " +
                        "AND m.meeting_mode='ONLINE' AND m.end_time>=NOW()", Integer.class, userId);
        return count == null ? 0 : count;
    }

    /**
     * 未结束的线上会议数：与 myInvites 同一口径（主持或受邀、未取消、end_time>=NOW()），
     * 但只返回数量给侧栏与页签做角标。LEFT JOIN 后按会议去重，避免同一人多条邀请记录被重复计数。
     */
    @Override
    public int activeLiveCount(Long userId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT m.meeting_id) FROM aoa_meeting m " +
                        "LEFT JOIN aoa_meeting_invite i ON i.meeting_id=m.meeting_id AND i.user_id=? " +
                        "WHERE m.is_deleted=0 AND m.status<>'CANCELLED' " +
                        "AND m.meeting_mode='ONLINE' AND m.end_time>=NOW() " +
                        "AND (m.host_user_id=? OR i.user_id=?)", Integer.class, userId, userId, userId);
        return count == null ? 0 : count;
    }

    /** 标记邀请已读：只把 PENDING 改成 READ，重复调用无副作用。 */
    @Override
    public void readInvite(Long userId, Long meetingId) {
        jdbcTemplate.update(
                "UPDATE aoa_meeting_invite SET status='READ' WHERE meeting_id=? AND user_id=? AND status='PENDING'",
                meetingId, userId);
    }

    /* =============== 私有方法 =============== */

    /**
     * 生成线上会议号：OA-年月日-6位随机（字符表去掉 I/O/0/1 等易混淆项，方便口头转述）。
     * 靠 meeting_no 唯一索引兜底，撞号最多重试 5 次。
     */
    private String generateMeetingNo() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom random = new SecureRandom();
        String day = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        for (int attempt = 0; attempt < 5; attempt++) {
            StringBuilder no = new StringBuilder("OA-").append(day).append("-");
            for (int i = 0; i < 6; i++) no.append(chars.charAt(random.nextInt(chars.length())));
            Integer exists = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM aoa_meeting WHERE meeting_no=?", Integer.class, no.toString());
            if (exists == null || exists == 0) return no.toString();
        }
        // 极端的兜底：随机 UUID 片段，保证不撞已有号
        return "OA-" + day + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
    }

    /**
     * 校验会议主持人/参会人必须是 aoa_user 里真实存在的在职账号。
     * 这是邀请链路的前置闸门：只有真实 userId 才可能写入 aoa_meeting_invite，
     * 避免模型编造 123456、789012 这类编号后，会议创建成功但没人收到通知。
     */
    private void validateMeetingUsers(List<Long> userIds, String label) {
        if (userIds == null || userIds.isEmpty()) return;
        List<Long> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return;
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Long> found = jdbcTemplate.queryForList(
                "SELECT user_id FROM aoa_user WHERE user_id IN (" + placeholders + ") "
                        + "AND account_status='ACTIVE' AND user_isoffice=1",
                Long.class, ids.toArray());
        if (found.size() != ids.size()) {
            List<Long> missing = new ArrayList<>(ids);
            missing.removeAll(found);
            throw new BusinessException(label + "不存在或不是在职账号："
                    + missing.stream().map(String::valueOf).collect(Collectors.joining("、"))
                    + "。请从通讯录重新选择真实用户，不要使用编造的用户编号");
        }
    }

    /** 给受邀参会人写邀请记录（主持人自己不需要邀请，跳过） */
    private void saveInvites(Long meetingId, List<Long> participantIds, Long hostUserId) {
        if (participantIds == null || participantIds.isEmpty()) return;
        for (Long uid : participantIds) {
            if (uid == null || (hostUserId != null && uid.equals(hostUserId))) continue;
            jdbcTemplate.update(
                    "INSERT INTO aoa_meeting_invite(meeting_id, user_id, status) VALUES(?,?,'PENDING') " +
                            "ON DUPLICATE KEY UPDATE update_time=NOW()", meetingId, uid);
        }
    }

    private String normalizeDate(String date) {
        return date == null || date.isBlank() ? LocalDate.now().toString() : date.trim().substring(0, Math.min(10, date.trim().length()));
    }

    private LocalDateTime parseTime(Object value) {
        if (value == null) return null;
        if (value instanceof Timestamp ts) return ts.toLocalDateTime();
        if (value instanceof LocalDateTime ldt) return ldt;
        try {
            return LocalDateTime.parse(String.valueOf(value).replace(' ', 'T'));
        } catch (Exception e) {
            return null;
        }
    }

    private Map<String, Object> findById(Long meetingId) {
        List<Map<String, Object>> list = jdbcTemplate.queryForList(
                "SELECT * FROM aoa_meeting WHERE meeting_id=? AND is_deleted=0", meetingId);
        return list.isEmpty() ? null : list.get(0);
    }

    /** 会议室可用性校验：状态正常且允许预约，两条都满足才能下单。 */
    private void validateRoom(Long roomId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_meeting_room WHERE meeting_room_id=? AND available_status='NORMAL' AND allow_booking=1",
                Integer.class, roomId);
        if (count == null || count == 0) throw new BusinessException("会议室不可用或不存在");
    }

    /** 列表结果统一加工：参会人 JSON 转 List、待办 JSON 转对象、状态改派生值。 */
    private List<Map<String, Object>> enrich(List<Map<String, Object>> records) {
        for (Map<String, Object> row : records) {
            row.put("participantIds", parseLongList(row.get("participantIds")));
            row.put("actionItems", parseActionItemsJson(row.get("actionItems")));
            row.put("status", deriveStatus(row.get("status"), row.get("startTime"), row.get("endTime")));
        }
        return records;
    }

    /**
     * 派生状态：开始前 PLANNED（已预约）→ 进行中 ONGOING → 结束后 ENDED。
     * 数据库 status 只存 PLANNED / CANCELLED，展示状态按当前时间实时推导，
     * 不需要定时任务刷库，所有端每次查询看到的都是最新状态。
     * CANCELLED 等人工设置的状态不覆盖。
     */
    private String deriveStatus(Object status, Object startTime, Object endTime) {
        if (status != null && !"PLANNED".equals(status.toString())) return status.toString();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime start = parseTime(startTime);
        LocalDateTime end = parseTime(endTime);
        if (start != null && now.isBefore(start)) return "PLANNED";
        if (end != null && !now.isBefore(end)) return "ENDED";
        return "ONGOING";
    }

    /** 按派生状态筛选：PLANNED/ONGOING/ENDED 用时间比较，其他值（CANCELLED）仍按字段精确匹配 */
    private String derivedStatusWhere(String status, List<Object> args) {
        return switch (status) {
            case "PLANNED" -> " AND m.status='PLANNED' AND m.start_time>NOW()";
            case "ONGOING" -> " AND m.status='PLANNED' AND m.start_time<=NOW() AND m.end_time>=NOW()";
            case "ENDED" -> " AND m.status='PLANNED' AND m.end_time<NOW()";
            default -> {
                args.add(status);
                yield " AND m.status=?";
            }
        };
    }

    /** 从 AI 生成的纪要文本里抽待办：只挑含 @ / 待办 / TODO / 任务 关键字的行，并去掉行首的项目符号。 */
    private List<Map<String, Object>> parseActionItems(String minutes, String meetingStartTime) {
        List<Map<String, Object>> items = new ArrayList<>();
        // 匹配「@执行人 任务内容（截止日期）」或「- [ ] 任务 @执行人」等格式
        java.util.regex.Pattern p = java.util.regex.Pattern.compile(
                "([@@]?)([^：:（\\(]+?)[）\\)]?\\s*([^@\\n]+?)(?=(@|\\n|$))");
        // 简化：按行匹配包含 @ 或 "待办" 的行
        String[] lines = minutes.split("\\n");
        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty()) continue;
            if (line.contains("@") || line.contains("待办") || line.contains("TODO") || line.contains("任务")) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("content", line.replaceAll("^\\s*[-•\\d\\.]+\\s*", ""));
                item.put("ownerUserId", null);
                item.put("deadline", null);
                items.add(item);
            }
        }
        return items;
    }

    /** 数据库里的 action_items 是 JSON 字符串，转成 List 供前端渲染；解析失败返回空列表而不是抛错。 */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> parseActionItemsJson(Object value) {
        if (value == null) return new ArrayList<>();
        try {
            JSONArray arr = JSON.parseArray(value.toString());
            List<Map<String, Object>> list = new ArrayList<>();
            for (int i = 0; i < arr.size(); i++) list.add((Map<String, Object>) arr.getJSONObject(i));
            return list;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /** 宽松地把任意入参（List / JSON 数组字符串）转成 Long 列表，非法元素直接丢弃。 */
    /**
     * 参会人编号严格解析：传进来必须是一组真实数字 userId。
     * 与通用 toLongList 的区别是遇到姓名、空串等非数字时直接报错，
     * 不能静默丢弃后创建一场"没有参会人、也没人收到邀请"的会议。
     */
    private List<Long> parseParticipantIdsStrict(Object value) {
        if (value == null) return new ArrayList<>();
        List<?> raw;
        try {
            raw = value instanceof List<?> list ? list : JSON.parseArray(value.toString());
        } catch (Exception e) {
            throw new BusinessException("参会人必须是真实 userId，不能传姓名或文本；请先查询通讯录后再创建会议");
        }
        if (raw == null) return new ArrayList<>();
        List<Long> ids = new ArrayList<>();
        for (Object item : raw) {
            Long id = toLong(item);
            if (id == null) {
                throw new BusinessException("参会人「" + item + "」不是真实 userId；请先查询通讯录，禁止编造用户编号");
            }
            if (!ids.contains(id)) ids.add(id);
        }
        return ids;
    }

    private List<Long> toLongList(Object value) {
        if (value == null) return new ArrayList<>();
        if (value instanceof List<?> list) {
            return list.stream().map(this::toLong).filter(Objects::nonNull).collect(Collectors.toList());
        }
        try {
            JSONArray arr = JSON.parseArray(value.toString());
            List<Long> result = new ArrayList<>();
            for (int i = 0; i < arr.size(); i++) result.add(arr.getLong(i));
            return result;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private List<Long> parseLongList(Object value) {
        return toLongList(value);
    }

    private Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).longValue();
        try {
            return Long.valueOf(value.toString());
        } catch (Exception e) {
            return null;
        }
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}