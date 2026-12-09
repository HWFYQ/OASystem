package com.oacloud.screen.service.impl;

import com.oacloud.screen.support.ScreenKpi;
import com.oacloud.screen.support.ScreenNames;
import com.oacloud.screen.support.ScreenRange;
import com.oacloud.screen.support.ScreenWindow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 屏 5 · 系统治理（仅全组织数据范围可见）。
 *
 * <p>这一屏只呈现平台治理维度的指标：账号、角色、部门编制、系统操作量。
 * 刻意不含任何业务待办数据 —— 系统管理员只负责平台治理，不参与业务流程。</p>
 */
// @Component：注册为 Spring Bean（无接口，直接注入使用）
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@Component
@RequiredArgsConstructor
public class ScreenGovernanceLoader {

    /** aoa_audit.model → 中文名（大屏标签不铺英文） */
    private static final Map<String, String> MODULE_NAME = Map.ofEntries(
            Map.entry("system", "系统管理"),
            Map.entry("login", "登录认证"),
            Map.entry("user", "用户管理"),
            Map.entry("process", "流程管理"),
            Map.entry("task", "审批任务"),
            Map.entry("notice", "公告通知"),
            Map.entry("discuss", "讨论区"),
            Map.entry("file", "文件管理"),
            Map.entry("note", "便签"),
            Map.entry("address", "通讯录"),
            Map.entry("mail", "内部邮件"),
            Map.entry("attendance", "考勤管理"),
            Map.entry("office-supply", "办公用品"),
            Map.entry("meeting-room", "会议室"),
            Map.entry("setting", "参数设置"),
            Map.entry("ai", "AI 助手"),
            Map.entry("AI智能体", "AI 智能体"),
            Map.entry("AI工具箱", "AI 工具箱"));

    private final JdbcTemplate jdbcTemplate;

    public Map<String, Object> load(ScreenRange range) {
        ScreenWindow window = ScreenWindow.of(range);
        LocalDateTime from = window.start();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("generatedAt", LocalDateTime.now().toString());
        result.put("range", window.toMeta());

        // ---- 顶部指标 ----
        Map<String, Object> head = jdbcTemplate.queryForMap(
                "SELECT COUNT(*) userTotal, " +
                        " SUM(CASE WHEN user_isoffice = 1 THEN 1 ELSE 0 END) officeUsers, " +
                        " SUM(CASE WHEN account_status = 'ACTIVE' THEN 1 ELSE 0 END) activeAccounts, " +
                        " SUM(CASE WHEN account_status <> 'ACTIVE' OR account_status IS NULL THEN 1 ELSE 0 END) disabledAccounts, " +
                        " SUM(CASE WHEN user_lastlogintime >= CURDATE() THEN 1 ELSE 0 END) todayLogins, " +
                        " SUM(CASE WHEN user_lastlogintime >= DATE_SUB(NOW(), INTERVAL 7 DAY) THEN 1 ELSE 0 END) weekLogins " +
                        "FROM aoa_user");
        long deptCount = ScreenNames.lng(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM aoa_dept", Long.class));
        long roleCount = ScreenNames.lng(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM aoa_role_", Long.class));
        long userTotal = ScreenNames.lng(head.get("userTotal"));
        long officeUsers = ScreenNames.lng(head.get("officeUsers"));
        long todayLogins = ScreenNames.lng(head.get("todayLogins"));
        long disabledAccounts = ScreenNames.lng(head.get("disabledAccounts"));
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("userTotal", userTotal);
        summary.put("officeUsers", officeUsers);
        summary.put("activeAccounts", ScreenNames.lng(head.get("activeAccounts")));
        summary.put("disabledAccounts", disabledAccounts);
        summary.put("todayLogins", todayLogins);
        summary.put("weekLogins", ScreenNames.lng(head.get("weekLogins")));
        summary.put("deptCount", deptCount);
        summary.put("roleCount", roleCount);
        result.put("summary", summary);
        // 账号类指标是存量统计，不随时间维度变化，这里一并下发保证渲染口径统一
        result.put("kpi", ScreenKpi.list(
                ScreenKpi.of("userTotal", "用户总数", userTotal, "人"),
                ScreenKpi.of("officeUsers", "在职人数", officeUsers, "人"),
                ScreenKpi.of("todayLogins", "今日登录", todayLogins, "人"),
                ScreenKpi.of("disabledAccounts", "停用账号", disabledAccounts, "个")));

        // ---- 账号状态构成 ----
        List<Map<String, Object>> accountRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(account_status, 'UNKNOWN') code, COUNT(*) count " +
                        "FROM aoa_user GROUP BY account_status ORDER BY count DESC");
        List<Map<String, Object>> accountStatus = new ArrayList<>();
        for (Map<String, Object> row : accountRows) {
            String code = ScreenNames.str(row.get("code"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", "ACTIVE".equals(code) ? "正常" : "停用");
            item.put("value", ScreenNames.lng(row.get("count")));
            accountStatus.add(item);
        }
        result.put("accountStatus", accountStatus);

        // ---- 角色分布 ----
        List<Map<String, Object>> roleRows = jdbcTemplate.queryForList(
                "SELECT r.role_name name, COUNT(DISTINCT ur.user_id) count " +
                        "FROM aoa_user_role ur JOIN aoa_role_ r ON r.role_id = ur.role_id " +
                        "WHERE ur.is_active = 1 " +
                        "GROUP BY r.role_id, r.role_name ORDER BY count DESC");
        result.put("roleDistribution", toList(roleRows));

        // ---- 各部门编制 ----
        List<Map<String, Object>> deptRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(d.dept_name, '未分配') name, COUNT(u.user_id) count " +
                        "FROM aoa_user u LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
                        "GROUP BY d.dept_id, d.dept_name ORDER BY count DESC LIMIT 8");
        result.put("deptHeadcount", toList(deptRows));

        // ---- 系统操作量（按所选时间维度分桶） ----
        List<Map<String, Object>> trendRows = jdbcTemplate.queryForList(
                "SELECT " + window.labelExpr("a.create_time") + " label, COUNT(*) count " +
                        "FROM aoa_audit a WHERE a.create_time >= ? GROUP BY label", from);
        result.put("operationTrend", window.aligned(trendRows, "count"));

        // ---- 登录活跃趋势（按最后一次登录时间分桶） ----
        List<Map<String, Object>> loginRows = jdbcTemplate.queryForList(
                "SELECT " + window.labelExpr("user_lastlogintime") + " label, COUNT(*) count " +
                        "FROM aoa_user WHERE user_lastlogintime IS NOT NULL AND user_lastlogintime >= ? " +
                        "GROUP BY label", from);
        result.put("loginTrend", window.aligned(loginRows, "count"));

        // ---- 各模块操作量 TOP ----
        List<Map<String, Object>> moduleRows = jdbcTemplate.queryForList(
                "SELECT model code, COUNT(*) count FROM aoa_audit " +
                        "WHERE create_time >= ? GROUP BY model ORDER BY count DESC LIMIT 8", from);
        List<Map<String, Object>> modules = new ArrayList<>();
        for (Map<String, Object> row : ScreenNames.numbers(moduleRows, "count")) {
            String code = ScreenNames.str(row.get("code"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", MODULE_NAME.getOrDefault(code, code));
            item.put("value", ScreenNames.lng(row.get("count")));
            modules.add(item);
        }
        result.put("moduleDistribution", modules);

        // ---- 长期未登录账号：治理要盯的是「在职但 30 天没登过」这类僵尸账号 ----
        // 天数怎么表达（含从未登录的兜底）属于展示口径，后端直接算好文案，前端原样渲染
        List<Map<String, Object>> silentRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(NULLIF(u.user_realname, ''), u.user_name, CONCAT('用户', u.user_id)) name, " +
                        "  COALESCE(DATE_FORMAT(u.user_lastlogintime, '%Y-%m-%d'), '从未登录') lastLogin, " +
                        "  TIMESTAMPDIFF(DAY, u.user_lastlogintime, NOW()) idleDays " +
                        "FROM aoa_user u " +
                        "WHERE u.user_isoffice = 1 AND account_status = 'ACTIVE' " +
                        "  AND (u.user_lastlogintime IS NULL OR u.user_lastlogintime < DATE_SUB(NOW(), INTERVAL 30 DAY)) " +
                        "ORDER BY u.user_lastlogintime IS NULL DESC, u.user_lastlogintime ASC LIMIT 8");
        List<Map<String, Object>> silentUsers = new ArrayList<>();
        for (Map<String, Object> row : silentRows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", ScreenNames.str(row.get("name")));
            item.put("lastLogin", ScreenNames.str(row.get("lastLogin")));
            long idleDays = ScreenNames.lng(row.get("idleDays"));
            item.put("idleDays", idleDays);
            item.put("idleText", row.get("idleDays") == null ? "从未登录" : idleDays + " 天未登录");
            silentUsers.add(item);
        }
        result.put("silentUsers", silentUsers);

        return result;
    }

    private List<Map<String, Object>> toList(List<Map<String, Object>> rows) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : ScreenNames.numbers(rows, "count")) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", ScreenNames.str(row.get("name")));
            item.put("value", ScreenNames.lng(row.get("count")));
            list.add(item);
        }
        return list;
    }
}
