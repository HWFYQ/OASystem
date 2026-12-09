package com.oacloud.attendance.service.impl;

import com.alibaba.fastjson2.JSON;
import com.oacloud.api.notice.NoticeClient;
import com.oacloud.attendance.entity.AttendanceSetting;
import com.oacloud.attendance.service.AttendService;
import com.oacloud.attendance.service.FaceManageService;
import com.oacloud.attendance.service.FaceService;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 人脸底库管理实现（人事侧）
 *
 * <p>与既有"打卡记录/打卡统计/定位核验"同一套做法：人、部门、岗位的关联一律在 SQL 里一次查完，
 * 覆盖率、通过率、是否需要重录这类结论全部在后端算好再下发，前端不做任何业务判断。</p>
 *
 * <p>参与考勤的员工口径沿用 AttendServiceImpl：在职(user_isoffice=1)、账号可用(ACTIVE)、非系统管理员。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FaceManageServiceImpl implements FaceManageService {

    private final JdbcTemplate jdbcTemplate;
    private final PermissionGuard permissionGuard;
    private final FaceService faceService;
    private final AttendService attendService;
    private final NoticeClient noticeClient;

    /** 通知类型：404 紧急通知 —— 未录脸会直接打卡失败，必须用员工会看到的类型 */
    private static final long NOTICE_TYPE_URGENT = 404L;
    /** 通知状态：41 已发布 */
    private static final long NOTICE_STATUS_PUBLISHED = 41L;
    /** 名单默认分页大小 */
    private static final int MAX_SIZE = 200;

    @Override
    public Map<String, Object> summary(Long requesterId) {
        permissionGuard.require(requesterId, READ_PERMISSION);

        String attendanceJoin = attendanceJoin();
        String currentAlgorithm = faceService.algorithm();

        Long totalEmployees = countBy(attendanceJoin + " WHERE " + attendScopeSql(), List.of());
        Long enrolledCount = countBy(attendanceJoin + " WHERE " + attendScopeSql() + " AND f.id IS NOT NULL", List.of());
        Long staleCount = countBy(attendanceJoin + " WHERE " + attendScopeSql() + " AND " + staleSql(),
                List.of(currentAlgorithm));

        long total = totalEmployees == null ? 0 : totalEmployees;
        long enrolled = enrolledCount == null ? 0 : enrolledCount;
        long missing = Math.max(total - enrolled, 0);
        long stale = staleCount == null ? 0 : staleCount;

        // 今日人脸校验情况：通过率、以及因为没录脸被挡下的次数（后者是人事最关心的）
        Map<String, Object> today = jdbcTemplate.queryForMap(
                "SELECT COUNT(*) todayCount, " +
                        "COALESCE(SUM(CASE WHEN verified = 1 THEN 1 ELSE 0 END), 0) todayPassCount, " +
                        "COALESCE(SUM(CASE WHEN verified = 0 AND COALESCE(message, '') LIKE '%未录入%' THEN 1 ELSE 0 END), 0) todayNoFaceCount " +
                        "FROM aoa_attendance_face_log WHERE attend_date = ?",
                Date.valueOf(LocalDate.now()));
        long todayCount = longValue(today.get("todayCount"));
        long todayPassCount = longValue(today.get("todayPassCount"));
        long todayNoFaceCount = longValue(today.get("todayNoFaceCount"));

        AttendanceSetting setting = attendService.getAttendanceSetting();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("totalEmployees", total);
        data.put("enrolledCount", enrolled);
        data.put("missingCount", missing);
        data.put("staleCount", stale);
        // 百分比与迷你图用的 0~1 比例都在这里算好，前端不做任何换算
        data.put("coveragePercent", percent(enrolled, total));
        data.put("coverageRatio", ratio(enrolled, total));
        data.put("missingRatio", ratio(missing, total));
        data.put("staleRatio", ratio(stale, total));
        data.put("todayCount", todayCount);
        data.put("todayPassCount", todayPassCount);
        data.put("todayNoFaceCount", todayNoFaceCount);
        data.put("todayPassPercent", percent(todayPassCount, todayCount));
        data.put("todayPassRatio", ratio(todayPassCount, todayCount));
        data.put("todayNoFaceRatio", ratio(todayNoFaceCount, todayCount));
        data.put("currentProvider", faceService.provider());
        data.put("currentAlgorithm", currentAlgorithm);
        data.put("faceEnabled", setting.getFaceEnabled() != null ? setting.getFaceEnabled() : 0);
        data.put("faceRequireEnroll", setting.getFaceRequireEnroll() != null ? setting.getFaceRequireEnroll() : 0);
        data.put("faceLivenessEnabled", setting.getFaceLivenessEnabled() != null ? setting.getFaceLivenessEnabled() : 0);
        data.put("faceThreshold", setting.getFaceThreshold() != null ? setting.getFaceThreshold() : BigDecimal.ZERO);
        return data;
    }

    @Override
    public PageResult<Map<String, Object>> list(long current, long size, Long deptId, Long userId,
                                                String userName, String status, Long requesterId) {
        permissionGuard.require(requesterId, READ_PERMISSION);

        long pageSize = Math.min(Math.max(size, 1), MAX_SIZE);
        long pageNo = Math.max(current, 1);
        String join = attendanceJoin();
        String scope = attendScopeSql()
                + optionalFilter(deptId, userId, userName)
                + statusFilter(status, faceService.algorithm());
        List<Object> args = new ArrayList<>(filterArgs(deptId, userId, userName));
        if ("stale".equalsIgnoreCase(status)) {
            args.add(faceService.algorithm());
        }

        Long totalRows = countBy(join + " WHERE " + scope, args);
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(pageSize);
        pageArgs.add((pageNo - 1) * pageSize);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT u.user_id userId, u.user_name userName, " +
                        "COALESCE(u.user_realname, u.user_name) realName, " +
                        "COALESCE(d.dept_name, '-') deptName, " +
                        "COALESCE(p.name, '-') positionName, " +
                        "CASE WHEN f.id IS NULL THEN 0 ELSE 1 END enrolled, " +
                        "f.algorithm algorithm, f.provider provider, " +
                        "f.fail_count failCount, f.last_fail_time lastFailTime, " +
                        "f.create_time enrolledAt, " +
                        "v.last_verified_at lastVerifiedAt, v.last_similarity lastSimilarity " +
                        join + " WHERE " + scope + " ORDER BY enrolled ASC, d.dept_name, u.user_id LIMIT ? OFFSET ?",
                pageArgs.toArray());

        String currentAlgorithm = faceService.algorithm();
        rows.forEach(row -> row.put("needRenew", needRenew(row, currentAlgorithm)));
        return PageResult.of(rows, totalRows == null ? 0L : totalRows, pageNo, pageSize);
    }

    @Override
    public PageResult<Map<String, Object>> logs(long current, long size, Long userId, String userName,
                                                LocalDate startDate, LocalDate endDate, String result, Long requesterId) {
        permissionGuard.require(requesterId, READ_PERMISSION);

        long pageSize = Math.min(Math.max(size, 1), MAX_SIZE);
        long pageNo = Math.max(current, 1);
        StringBuilder where = new StringBuilder(" WHERE 1 = 1 ");
        List<Object> args = new ArrayList<>();
        if (userId != null) {
            where.append("AND l.user_id = ? ");
            args.add(userId);
        }
        if (StringUtils.hasText(userName)) {
            where.append("AND (u.user_name LIKE ? OR u.user_realname LIKE ?) ");
            args.add("%" + userName.trim() + "%");
            args.add("%" + userName.trim() + "%");
        }
        // 默认只看最近七天，避免一上来就扫全表
        LocalDate from = startDate != null ? startDate : LocalDate.now().minusDays(6);
        LocalDate to = endDate != null ? endDate : LocalDate.now();
        where.append("AND l.attend_date BETWEEN ? AND ? ");
        args.add(Date.valueOf(from));
        args.add(Date.valueOf(to));
        if ("pass".equalsIgnoreCase(result)) {
            where.append("AND l.verified = 1 ");
        } else if ("fail".equalsIgnoreCase(result)) {
            where.append("AND COALESCE(l.verified, 0) = 0 ");
        }

        String join = "FROM aoa_attendance_face_log l " +
                "JOIN aoa_user u ON u.user_id = l.user_id " +
                "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id ";
        Long totalRows = countBy(join + where, args);
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(pageSize);
        pageArgs.add((pageNo - 1) * pageSize);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT l.log_id logId, l.user_id userId, " +
                        "COALESCE(u.user_realname, u.user_name) realName, " +
                        "COALESCE(d.dept_name, '-') deptName, " +
                        "l.attend_date attendDate, l.punch_type punchType, " +
                        "COALESCE(l.verified, 0) verified, l.similarity similarity, l.threshold threshold, " +
                        "l.liveness liveness, l.quality quality, l.provider provider, " +
                        "l.elapsed_ms elapsedMs, l.message message, l.ip ip, l.create_time createTime " +
                        join + where + "ORDER BY l.log_id DESC LIMIT ? OFFSET ?",
                pageArgs.toArray());
        return PageResult.of(rows, totalRows == null ? 0L : totalRows, pageNo, pageSize);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> remind(List<Long> userIds, String note, Long requesterId) {
        permissionGuard.require(requesterId, MANAGE_PERMISSION);
        List<Map<String, Object>> targets = pendingTargets(userIds);
        if (targets.isEmpty()) {
            throw new BusinessException("没有需要催录的员工");
        }
        List<Long> ids = targets.stream().map(row -> ((Number) row.get("userId")).longValue()).toList();
        String title = "【人脸打卡】请尽快完成人脸录入";
        String content = buildRemindContent(targets, note);

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("noticeTitle", title);
        params.put("noticeContent", content);
        params.put("typeId", NOTICE_TYPE_URGENT);
        params.put("statusId", NOTICE_STATUS_PUBLISHED);
        params.put("noticeUrgent", true);
        params.put("targetUserIds", ids);

        boolean sent = false;
        try {
            R<Void> result = noticeClient.publishNotice(requesterId, params);
            sent = result != null && result.isSuccess();
        } catch (Exception exception) {
            log.error("人脸催录通知下发失败", exception);
        }
        writeAudit(requesterId, "发送人脸录入催办通知", "/api/attendance/face/manage/remind",
                JSON.toJSONString(Map.of("targetUserIds", ids, "sent", sent)));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("targetCount", ids.size());
        data.put("targetUserIds", ids);
        data.put("sent", sent);
        return data;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> reset(List<Long> userIds, Long requesterId) {
        permissionGuard.require(requesterId, MANAGE_PERMISSION);
        List<Long> ids = normalizeUserIds(userIds);
        if (ids.isEmpty()) {
            throw new BusinessException("请选择要重置的员工");
        }
        int affected = resetFaces(ids, requesterId);
        if (affected == 0) {
            throw new BusinessException("所选员工均没有人脸底库，无需重置");
        }
        writeAudit(requesterId, "重置人脸底库（要求员工重新录入）", "/api/attendance/face/manage/reset",
                JSON.toJSONString(Map.of("userIds", ids, "affected", affected)));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("affected", affected);
        data.put("userIds", ids);
        return data;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> remove(List<Long> userIds, Long requesterId) {
        permissionGuard.require(requesterId, MANAGE_PERMISSION);
        List<Long> ids = normalizeUserIds(userIds);
        if (ids.isEmpty()) {
            throw new BusinessException("请选择要删除人脸的员工");
        }
        int affected = 0;
        for (Long userId : ids) {
            faceService.delete(userId);
            affected++;
        }
        writeAudit(requesterId, "删除人脸底库", "/api/attendance/face/manage/remove",
                JSON.toJSONString(Map.of("userIds", ids, "affected", affected)));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("affected", affected);
        data.put("userIds", ids);
        return data;
    }

    // ==================== SQL 组装 ====================

    /**
     * 名单主表：一张子表 v 负责带出"最近一次校验时间与相似度"，避免主查询里塞相关子查询。
     * f 只关联启用中的底库，停用(status=0)的一律按"未录入"处理 —— 这正是 reset 想要的效果。
     */
    private String attendanceJoin() {
        return "FROM aoa_user u " +
                "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
                "LEFT JOIN aoa_position p ON p.position_id = u.position_id " +
                "LEFT JOIN aoa_role_ r ON r.role_id = u.role_id " +
                "LEFT JOIN aoa_user_face f ON f.user_id = u.user_id AND COALESCE(f.status, 1) = 1 " +
                "LEFT JOIN (SELECT l.user_id, MAX(l.create_time) last_verified_at, " +
                "(SELECT l2.similarity FROM aoa_attendance_face_log l2 " +
                "WHERE l2.user_id = l.user_id AND l2.verified = 1 " +
                "ORDER BY l2.create_time DESC LIMIT 1) last_similarity " +
                "FROM aoa_attendance_face_log l GROUP BY l.user_id) v ON v.user_id = u.user_id ";
    }

    /** 参与考勤的员工：在职、账号可用、非系统管理员 */
    private String attendScopeSql() {
        return "u.user_isoffice = 1 AND u.account_status = 'ACTIVE' AND COALESCE(r.role_code, '') <> 'SYS_ADMIN' ";
    }

    private String optionalFilter(Long deptId, Long userId, String userName) {
        StringBuilder sql = new StringBuilder();
        if (deptId != null) sql.append("AND u.dept_id = ? ");
        if (userId != null) sql.append("AND u.user_id = ? ");
        if (StringUtils.hasText(userName)) {
            sql.append("AND (u.user_name LIKE ? OR u.user_realname LIKE ?) ");
        }
        return sql.toString();
    }

    private List<Object> filterArgs(Long deptId, Long userId, String userName) {
        List<Object> args = new ArrayList<>();
        if (deptId != null) args.add(deptId);
        if (userId != null) args.add(userId);
        if (StringUtils.hasText(userName)) {
            String keyword = "%" + userName.trim() + "%";
            args.add(keyword);
            args.add(keyword);
        }
        return args;
    }

    private String statusFilter(String status, String currentAlgorithm) {
        if ("enrolled".equalsIgnoreCase(status)) return "AND f.id IS NOT NULL ";
        if ("missing".equalsIgnoreCase(status)) return "AND f.id IS NULL ";
        if ("stale".equalsIgnoreCase(status)) return "AND " + staleSql();
        return "";
    }

    /** 算法换了 -> 旧特征失效 -> 必须重录 */
    private String staleSql() {
        return "f.id IS NOT NULL AND COALESCE(f.algorithm, '') <> ? ";
    }

    private Long countBy(String sql, List<Object> args) {
        String countSql = "SELECT COUNT(*) " + sql.substring(sql.indexOf("FROM"));
        if (args == null || args.isEmpty()) {
            return jdbcTemplate.queryForObject(countSql, Long.class);
        }
        return jdbcTemplate.queryForObject(countSql, Long.class, args.toArray());
    }

    // ==================== 小工具 ====================

    /** 催录目标：传了 ids 就按 ids，没传就自动挑出全部未录入 / 需重录的员工 */
    private List<Map<String, Object>> pendingTargets(List<Long> userIds) {
        String join = attendanceJoin();
        String scope = attendScopeSql()
                + "AND (f.id IS NULL OR COALESCE(f.algorithm, '') <> ?) ";
        List<Object> args = new ArrayList<>();
        args.add(faceService.algorithm());
        if (userIds != null && !userIds.isEmpty()) {
            StringBuilder in = new StringBuilder("AND u.user_id IN (");
            for (int i = 0; i < userIds.size(); i++) {
                in.append(i == 0 ? "?" : ", ?");
                args.add(userIds.get(i));
            }
            scope = scope + in.append(") ");
        }
        return jdbcTemplate.queryForList(
                "SELECT u.user_id userId, COALESCE(u.user_realname, u.user_name) realName, " +
                        "COALESCE(d.dept_name, '-') deptName " + join + "WHERE " + scope +
                        "ORDER BY d.dept_name, u.user_id", args.toArray());
    }

    private String buildRemindContent(List<Map<String, Object>> targets, String note) {
        StringBuilder content = new StringBuilder();
        content.append("<p>当前考勤规则开启了人脸打卡，以下同事还没有完成人脸录入（或录入的算法版本已过期），")
                .append("打卡会被系统拒绝：</p><ul>");
        targets.forEach(target -> content.append("<li>")
                .append(target.get("realName")).append("（").append(target.get("deptName")).append("）</li>"));
        content.append("</ul><p>请打开「考勤日程 → 考勤打卡」，在页面中的人脸区域完成录入，")
                .append("全程只在本地浏览器算特征，不会上传照片。</p>");
        if (StringUtils.hasText(note)) {
            content.append("<p>备注：").append(note.trim()).append("</p>");
        }
        return content.toString();
    }

    private boolean needRenew(Map<String, Object> row, String currentAlgorithm) {
        Object enrolled = row.get("enrolled");
        boolean hasFace = enrolled != null && ((Number) enrolled).intValue() == 1;
        if (!hasFace) return false;
        String algorithm = row.get("algorithm") == null ? "" : String.valueOf(row.get("algorithm"));
        return !algorithm.equalsIgnoreCase(currentAlgorithm);
    }

    private List<Long> normalizeUserIds(List<Long> userIds) {
        if (userIds == null) return List.of();
        return userIds.stream().filter(id -> id != null && id > 0).distinct().toList();
    }

    /** 批量停用：按人数展开 IN 占位符，一次更新 */
    private int resetFaces(List<Long> ids, Long requesterId) {
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(requesterId);
        args.addAll(ids);
        return jdbcTemplate.update(
                "UPDATE aoa_user_face SET status = 0, fail_count = 0, last_fail_time = NULL, " +
                        "update_by = ?, update_time = NOW() WHERE user_id IN (" + placeholders + ")",
                args.toArray());
    }

    private int percent(long numerator, long denominator) {
        if (denominator <= 0) return 0;
        return (int) Math.round(numerator * 100.0 / denominator);
    }

    /** 迷你图用的 0~1 比例，保留 4 位小数，避免下发一长串浮点尾巴 */
    private double ratio(long numerator, long denominator) {
        if (denominator <= 0) return 0D;
        double value = (double) numerator / denominator;
        return Math.round(Math.min(1D, Math.max(0D, value)) * 10000D) / 10000D;
    }

    private long longValue(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private void writeAudit(Long requesterId, String title, String url, String extra) {
        jdbcTemplate.update(
                "INSERT INTO aoa_audit(audit_type,user_id,user_name,title,model,url,status,extra,create_time) " +
                        "SELECT 'OPERATION', user_id, user_name, ?, 'attendance', ?, 1, ?, NOW() " +
                        "FROM aoa_user WHERE user_id = ?",
                title, url, extra, requesterId);
    }
}
