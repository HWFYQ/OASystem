package com.oacloud.system.service.impl;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.service.AuditService;
import com.oacloud.system.service.MeetingRoomService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class MeetingRoomServiceImpl implements MeetingRoomService {

    private static final int MAX_PAGE_SIZE = 100;

    private final JdbcTemplate jdbcTemplate;
    private final PermissionGuard permissionGuard;
    private final AuditService auditService;

    @Override
    public List<Map<String, Object>> list(Long requesterId) {
        permissionGuard.require(requesterId, "meeting:room:read");
        return jdbcTemplate.queryForList("SELECT meeting_room_id AS roomId, room_name AS roomName, " +
                "room_code AS roomCode, capacity, room_type AS roomType, location, floor_no AS floorNo, " +
                "manager_name AS managerName, contact_phone AS contactPhone, " +
                "available_status AS availableStatus, devices, allow_booking AS allowBooking, " +
                "need_approval AS needApproval, image_url AS imageUrl, remark " +
                "FROM aoa_meeting_room WHERE is_deleted=0 AND available_status='NORMAL' AND allow_booking=1 " +
                "ORDER BY capacity, room_name");
    }

    @Override
    public PageResult<Map<String, Object>> page(long current, long size, String roomName, String roomType,
                                                   String availableStatus, Long requesterId) {
        permissionGuard.require(requesterId, "meeting:room:read");
        long normalizedCurrent = Math.max(1, current);
        long normalizedSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        QueryParts query = query(roomName, roomType, availableStatus);
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM aoa_meeting_room r " + query.where(),
                Long.class, query.args().toArray());
        List<Object> pageArgs = new ArrayList<>(query.args());
        pageArgs.add((normalizedCurrent - 1) * normalizedSize);
        pageArgs.add(normalizedSize);
        List<Map<String, Object>> records = jdbcTemplate.queryForList(selectSql() + query.where() +
                " ORDER BY r.meeting_room_id DESC LIMIT ?, ?", pageArgs.toArray());
        return PageResult.of(records, total == null ? 0L : total, normalizedCurrent, normalizedSize);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(Map<String, Object> payload, Long requesterId) {
        permissionGuard.require(requesterId, "meeting:room:create");
        String roomName = requiredText(payload, "roomName", "会议室名称");
        String roomCode = requiredText(payload, "roomCode", "会议室编码");
        int capacity = integer(payload, "capacity");
        if (capacity <= 0 || capacity > 9999) throw new BusinessException("坐席数需在 1-9999 之间");
        if (exists("SELECT COUNT(*) FROM aoa_meeting_room WHERE room_code=?", roomCode)) {
            throw new BusinessException("会议室编码已存在");
        }
        jdbcTemplate.update("INSERT INTO aoa_meeting_room " +
                        "(room_name, room_code, capacity, room_type, location, floor_no, manager_name, contact_phone, " +
                        "available_status, devices, allow_booking, need_approval, image_url, remark, create_by, update_by) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                roomName, roomCode, capacity, roomType(payload), text(payload, "location"), text(payload, "floorNo"),
                text(payload, "managerName"), text(payload, "contactPhone"),
                availableStatus(payload), devices(payload), boolInt(payload, "allowBooking"),
                boolInt(payload, "needApproval"), text(payload, "imageUrl"), text(payload, "remark"),
                requesterId, requesterId);
        Long id = jdbcTemplate.queryForObject("SELECT meeting_room_id FROM aoa_meeting_room WHERE room_code=?", Long.class, roomCode);
        log(requesterId, "新增会议室", "create", id);
        return find(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> update(Long id, Map<String, Object> payload, Long requesterId) {
        permissionGuard.require(requesterId, "meeting:room:update");
        requireRoom(id);
        String roomName = requiredText(payload, "roomName", "会议室名称");
        String roomCode = text(payload, "roomCode");
        int capacity = integer(payload, "capacity");
        if (capacity <= 0 || capacity > 9999) throw new BusinessException("坐席数需在 1-9999 之间");
        if (roomCode != null && exists("SELECT COUNT(*) FROM aoa_meeting_room WHERE room_code=? AND meeting_room_id<>?", roomCode, id)) {
            throw new BusinessException("会议室编码已存在");
        }
        jdbcTemplate.update("UPDATE aoa_meeting_room SET " +
                        "room_name=?, room_code=COALESCE(NULLIF(?,''),room_code), capacity=?, room_type=?, location=?, floor_no=?, " +
                        "manager_name=?, contact_phone=?, available_status=?, devices=?, allow_booking=?, " +
                        "need_approval=?, image_url=?, remark=?, update_by=? " +
                        "WHERE meeting_room_id=? AND is_deleted=0",
                roomName, roomCode, capacity, roomType(payload), text(payload, "location"), text(payload, "floorNo"),
                text(payload, "managerName"), text(payload, "contactPhone"),
                availableStatus(payload), devices(payload), boolInt(payload, "allowBooking"),
                boolInt(payload, "needApproval"), text(payload, "imageUrl"), text(payload, "remark"),
                requesterId, id);
        log(requesterId, "编辑会议室", "update", id);
        return find(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id, Long requesterId) {
        permissionGuard.require(requesterId, "meeting:room:delete");
        requireRoom(id);
        jdbcTemplate.update("UPDATE aoa_meeting_room SET is_deleted=1, update_by=? WHERE meeting_room_id=?", requesterId, id);
        log(requesterId, "删除会议室", "delete", id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void batchDelete(List<Long> ids, Long requesterId) {
        permissionGuard.require(requesterId, "meeting:room:delete");
        if (ids == null || ids.isEmpty()) throw new BusinessException("请选择要删除的会议室");
        for (Long id : ids) if (id != null) jdbcTemplate.update("UPDATE aoa_meeting_room SET is_deleted=1, update_by=? WHERE meeting_room_id=?", requesterId, id);
        log(requesterId, "批量删除会议室", "batch-delete", ids.size());
    }

    @Override
    public byte[] export(String roomName, String roomType, String availableStatus, Long requesterId) {
        permissionGuard.require(requesterId, "meeting:room:export");
        QueryParts query = query(roomName, roomType, availableStatus);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(selectSql() + query.where() + " ORDER BY r.meeting_room_id DESC LIMIT 10000", query.args().toArray());
        StringBuilder csv = new StringBuilder("\uFEFF会议室名称,会议室编码,坐席数,会议室类型,会议室位置,负责人,联系方式,可用状态,会议设备,允许预定,需审批,备注\r\n");
        for (Map<String, Object> row : rows) {
            csv.append(csv(row.get("roomName"))).append(',').append(csv(row.get("roomCode"))).append(',')
                    .append(csv(row.get("capacity"))).append(',').append(csv(row.get("roomType"))).append(',')
                    .append(csv(row.get("location"))).append(',').append(csv(row.get("managerName"))).append(',')
                    .append(csv(row.get("contactPhone"))).append(',').append(csv(statusLabel(row.get("availableStatus")))).append(',')
                    .append(csv(row.get("devices"))).append(',').append(csv(yesNo(row.get("allowBooking")))).append(',')
                    .append(csv(yesNo(row.get("needApproval")))).append(',').append(csv(row.get("remark"))).append("\r\n");
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public List<Map<String, Object>> listDevices(Long roomId, Long requesterId) {
        permissionGuard.require(requesterId, "meeting:room:read");
        requireRoom(roomId);
        return jdbcTemplate.queryForList(
                "SELECT device_id AS deviceId, room_id AS roomId, device_type AS deviceType, " +
                        "device_name AS deviceName, total_count AS totalCount, abnormal_count AS abnormalCount, " +
                        "status, remark FROM aoa_meeting_room_device " +
                        "WHERE room_id=? AND is_deleted=0 ORDER BY device_id", roomId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> saveDevices(Long roomId, List<Map<String, Object>> devices, Long requesterId) {
        permissionGuard.require(requesterId, "meeting:room:update");
        requireRoom(roomId);
        // 整份覆盖：先把旧台账软删，再按传入清单重建，省去逐条比对
        jdbcTemplate.update("UPDATE aoa_meeting_room_device SET is_deleted=1, update_by=? WHERE room_id=? AND is_deleted=0",
                requesterId, roomId);
        if (devices != null) {
            for (Map<String, Object> item : devices) {
                String deviceType = trim(text(item, "deviceType"));
                if (deviceType == null) continue;
                int total = Math.max(1, intOf(item, "totalCount"));
                int abnormal = Math.min(total, Math.max(0, intOf(item, "abnormalCount")));
                String status = ("ABNORMAL".equalsIgnoreCase(text(item, "status")) || abnormal > 0) ? "ABNORMAL" : "NORMAL";
                jdbcTemplate.update("INSERT INTO aoa_meeting_room_device " +
                                "(room_id, device_type, device_name, total_count, abnormal_count, status, remark, create_by, update_by) " +
                                "VALUES (?,?,?,?,?,?,?,?,?)",
                        roomId, deviceType, trim(text(item, "deviceName")), total, abnormal, status,
                        trim(text(item, "remark")), requesterId, requesterId);
            }
        }
        log(requesterId, "更新会议室设备", "update", roomId);
        return listDevices(roomId, requesterId);
    }

    @Override
    public List<Map<String, Object>> deviceSummary(Long requesterId) {
        permissionGuard.require(requesterId, "meeting:room:read");
        return jdbcTemplate.queryForList(
                "SELECT d.device_type AS deviceType, COUNT(DISTINCT d.room_id) AS roomCount, " +
                        "COALESCE(SUM(d.total_count), 0) AS totalCount, COALESCE(SUM(d.abnormal_count), 0) AS abnormalCount " +
                        "FROM aoa_meeting_room_device d JOIN aoa_meeting_room r ON r.meeting_room_id = d.room_id " +
                        "WHERE d.is_deleted=0 AND r.is_deleted=0 " +
                        "GROUP BY d.device_type ORDER BY totalCount DESC, d.device_type");
    }

    private String selectSql() {
        return "SELECT r.meeting_room_id AS roomId, r.room_name AS roomName, r.room_code AS roomCode, " +
                "r.capacity, r.room_type AS roomType, r.location, r.floor_no AS floorNo, r.manager_name AS managerName, " +
                "r.contact_phone AS contactPhone, r.available_status AS availableStatus, r.devices, " +
                "r.allow_booking AS allowBooking, r.need_approval AS needApproval, r.image_url AS imageUrl, " +
                "r.remark, r.create_time AS createTime, r.update_time AS updateTime " +
                "FROM aoa_meeting_room r ";
    }

    private QueryParts query(String roomName, String roomType, String availableStatus) {
        StringBuilder where = new StringBuilder("WHERE ");
        List<String> clauses = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        clauses.add("r.is_deleted=0");
        if (trim(roomName) != null) { clauses.add("r.room_name LIKE ?"); args.add("%" + roomName + "%"); }
        if (trim(roomType) != null) { clauses.add("r.room_type=?"); args.add(roomType); }
        if (trim(availableStatus) != null) { clauses.add("r.available_status=?"); args.add(availableStatus.toUpperCase(Locale.ROOT)); }
        where.append(String.join(" AND ", clauses));
        return new QueryParts(where.toString(), args);
    }

    private record QueryParts(String where, List<Object> args) {}

    private Map<String, Object> find(Long id) {
        return jdbcTemplate.queryForMap(selectSql() + "WHERE r.meeting_room_id=? AND r.is_deleted=0", id);
    }

    private void requireRoom(Long id) {
        if (id == null || !exists("SELECT COUNT(*) FROM aoa_meeting_room WHERE meeting_room_id=? AND is_deleted=0", id)) {
            throw new BusinessException("会议室不存在");
        }
    }

    private boolean exists(String sql, Object... args) {
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return count != null && count > 0;
    }

    private String roomType(Map<String, Object> p) {
        String t = text(p, "roomType");
        return t == null ? "MEETING" : t;
    }

    private String availableStatus(Map<String, Object> p) {
        String s = text(p, "availableStatus");
        if ("NORMAL".equalsIgnoreCase(s) || "MAINTENANCE".equalsIgnoreCase(s)) {
            return s.toUpperCase(Locale.ROOT);
        }
        return "NORMAL";
    }

    private String devices(Map<String, Object> p) {
        Object v = p == null ? null : p.get("devices");
        if (v == null) return null;
        if (v instanceof String s) return s.isBlank() ? null : s.trim();
        if (v instanceof List<?> list) return list.isEmpty() ? null : String.join(",", list.stream().map(String::valueOf).toList());
        return String.valueOf(v);
    }

    private String requiredText(Map<String, Object> p, String k, String label) {
        String v = trim(text(p, k));
        if (v == null) throw new BusinessException(label + "不能为空");
        return v;
    }

    private String text(Map<String, Object> p, String k) {
        Object v = p == null ? null : p.get(k);
        return v == null ? null : String.valueOf(v);
    }

    private String trim(String v) { return v == null || v.isBlank() ? null : v.trim(); }

    private int integer(Map<String, Object> p, String k) {
        Object v = p == null ? null : p.get(k);
        if (v == null || String.valueOf(v).isBlank()) return 0;
        try { return Integer.parseInt(String.valueOf(v)); } catch (Exception e) { throw new BusinessException(k + "必须是整数"); }
    }

    /** 设备数量：缺省按 1 件算 */
    private int intOf(Map<String, Object> p, String k) {
        Object v = p == null ? null : p.get(k);
        if (v == null || String.valueOf(v).isBlank()) return 1;
        try { return Integer.parseInt(String.valueOf(v)); } catch (Exception e) { throw new BusinessException(k + "必须是整数"); }
    }

    private int boolInt(Map<String, Object> p, String k) {
        Object v = p == null ? null : p.get(k);
        return Boolean.TRUE.equals(v) || "true".equalsIgnoreCase(String.valueOf(v)) || "1".equals(String.valueOf(v)) || "是".equals(String.valueOf(v)) ? 1 : 0;
    }

    private String statusLabel(Object v) {
        if (v == null) return "正常";
        return "MAINTENANCE".equalsIgnoreCase(String.valueOf(v)) ? "维修中" : "正常";
    }

    private String yesNo(Object v) {
        if (v == null) return "否";
        String s = String.valueOf(v);
        if ("1".equals(s) || "true".equalsIgnoreCase(s) || Boolean.TRUE.toString().equalsIgnoreCase(s)) return "是";
        if (v instanceof Number n && n.intValue() == 1) return "是";
        return "否";
    }

    private String csv(Object value) {
        String s = value == null ? "" : String.valueOf(value);
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    private void log(Long userId, String title, String model, Object id) {
        auditService.logOperation(userId, null, title, "meeting-room", model, null, null, null, 1, "{\"target\":\"" + id + "\"}");
    }
}
