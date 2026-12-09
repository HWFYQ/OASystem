package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.alert.AlertPushDispatcher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 经营预警。
 *
 * <p>驾驶舱要人主动打开才看得到，预警是把该看的东西送到责任人面前。
 * 生成规则全部按项目聚合——一个项目五笔逾期，责任人收到的是"该项目逾期 5 笔共 X 元"一条，
 * 而不是五条刷屏。刷屏的结果是没人看。</p>
 *
 * <p><b>幂等</b>：唯一键 (biz_date, alert_type, target_id, receiver_id)。
 * 定时任务重跑、手动点十次"立即生成"，当天都只有一条，金额会刷新成最新的。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmAlertService {

    private final JdbcTemplate jdbcTemplate;
    private final AlertPushDispatcher dispatcher;
    private final com.oacloud.rdm.sheet.client.AiInternalClient aiInternalClient;

    /* ==================== 生成 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> generate(Long operatorId) {
        LocalDate bizDate = LocalDate.now();
        int created = 0;

        created += genUnbilled(bizDate);
        created += genOverdue(bizDate);
        created += genOverspend(bizDate);
        created += genPaymentPending(bizDate);
        created += genRetentionDue(bizDate);

        Integer total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_risk_alert WHERE biz_date = ?", Integer.class, bizDate);
        Integer pending = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_risk_alert WHERE biz_date = ? AND status = 'PENDING'",
                Integer.class, bizDate);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("bizDate", bizDate.toString());
        data.put("created", created);
        data.put("total", total);
        data.put("pending", pending);
        log.info("经营预警生成：日期 {}，新增/刷新 {} 条，当日共 {} 条，未处理 {} 条",
                bizDate, created, total, pending);
        return data;
    }

    /**
     * 把今日 BLOCK 级预警推给 AI 事件触发器（登记幂等，AI 侧异步分析后通知责任人）。
     * 生成与推送的既有流程不受影响：AI 不可用只打日志，预警照样入库、照样推送。
     */
    public int dispatchAiTriggers() {
        List<Map<String, Object>> blocks = jdbcTemplate.queryForList(
                "SELECT alert_id, title, content, amount, project_id, receiver_id, receiver_name "
                        + "FROM rdm_risk_alert WHERE biz_date = CURDATE() AND alert_level='BLOCK' "
                        + "AND status='PENDING' AND receiver_id > 0");
        int ok = 0;
        for (Map<String, Object> alert : blocks) {
            long alertId = ((Number) alert.get("alert_id")).longValue();
            long receiver = ((Number) alert.get("receiver_id")).longValue();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("alertId", alertId);
            payload.put("content", alert.get("content"));
            payload.put("amount", alert.get("amount"));
            payload.put("projectId", alert.get("project_id"));
            payload.put("receiverName", alert.get("receiver_name"));
            if (aiInternalClient.registerTrigger(receiver, "ALERT_BLOCK", "alert:" + alertId,
                    String.valueOf(alert.get("title")), payload)) {
                ok++;
            }
        }
        if (!blocks.isEmpty()) {
            log.info("BLOCK 预警事件已推送 AI 触发器：{}/{} 条", ok, blocks.size());
        }
        return ok;
    }

    /* ==================== 推送 ==================== */

    /**
     * 把今天还没通知过的预警推到责任人。
     *
     * <p>和 generate 分成两个方法、两次事务，是因为推送要发 HTTP。
     * 把 HTTP 塞进生成事务里，一旦对方接口慢（5 秒超时 × 2 个通道），
     * 数据库锁就白占十几秒，而这段时间别人连预警列表都刷不出来。</p>
     *
     * <p>按人聚合，每人一条。同一个人三条预警发三条消息，第二天他就把这个机器人屏蔽了。</p>
     */
    public Map<String, Object> pushDaily() {
        Map<String, Object> data = new LinkedHashMap<>();
        if (!dispatcher.anyEnabled()) {
            data.put("skipped", true);
            data.put("reason", "未启用外部通道（oa.rdm.alert.channel=none）");
            return data;
        }

        /*
         * 捞今日全部待处理，具体推哪些通道在循环里按差集算：
         * push_channel 是已推通道的集合（INBOX,WECOM），谁缺补谁。
         * 之前只捞"从没推过外部通道"的，早上配了企微、中午加钉钉，
         * 已推过的预警就永远不会补推到钉钉——换通道即断链。
         */
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT a.alert_id, a.receiver_id, a.receiver_name, a.alert_level,
                       a.alert_type, a.title, a.amount, a.push_channel, u.user_mobile
                FROM rdm_risk_alert a
                LEFT JOIN aoa_user u ON u.user_id = a.receiver_id
                WHERE a.biz_date = CURDATE() AND a.status = 'PENDING' AND a.receiver_id > 0
                ORDER BY a.receiver_id, FIELD(a.alert_level, 'BLOCK', 'WARN'), a.amount DESC
                """);

        if (rows.isEmpty()) {
            data.put("pushed", 0);
            data.put("note", "今日没有待推送的预警");
            return data;
        }

        Map<Long, List<Map<String, Object>>> byReceiver = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Long receiverId = lng(row.get("receiver_id"));
            if (receiverId == null) continue;
            byReceiver.computeIfAbsent(receiverId, k -> new ArrayList<>()).add(row);
        }

        List<String> enabledCodes = dispatcher.enabledCodes();
        int successPeople = 0;
        int failedPeople = 0;
        for (Map.Entry<Long, List<Map<String, Object>>> entry : byReceiver.entrySet()) {
            List<Map<String, Object>> items = entry.getValue();
            Map<String, Object> first = items.get(0);

            /* 已推过的通道集合（"INBOX,WECOM" → {INBOX, WECOM}），只推缺的那部分 */
            java.util.Set<String> already = new java.util.LinkedHashSet<>();
            String existing = str(first.get("push_channel"));
            if (existing != null && !existing.isBlank()) {
                for (String c : existing.split(",")) already.add(c.trim());
            }
            List<String> need = enabledCodes.stream()
                    .filter(c -> !already.contains(c)).toList();
            if (need.isEmpty()) continue;

            String mobile = str(first.get("user_mobile"));
            String message = buildMessage(items);
            List<String> mobiles = (mobile == null || mobile.isBlank()) ? List.of() : List.of(mobile);

            AlertPushDispatcher.PushResult result =
                    dispatcher.push(message, mobiles, false, need);

            List<Long> ids = new ArrayList<>();
            for (Map<String, Object> item : items) ids.add(lng(item.get("alert_id")));

            /* push_channel 写并集（已推 + 本次成功），失败通道单独记 push_error */
            if (result.anySuccess()) {
                successPeople++;
                java.util.Set<String> union = new java.util.LinkedHashSet<>(already);
                union.addAll(result.getSucceeded());
                updatePushResult(ids, String.join(",", union), null);
            } else {
                failedPeople++;
            }
            if (result.getError() != null) {
                updatePushResult(ids, null, truncate(result.getError(), 300));
            }
        }

        if (successPeople == 0 && failedPeople == 0) {
            data.put("pushed", 0);
            data.put("note", "今日预警均已推送，无待补推通道");
            return data;
        }

        data.put("pushed", successPeople);
        data.put("failed", failedPeople);
        data.put("alertCount", rows.size());
        log.info("经营预警推送：成功 {} 人、失败 {} 人，涉及 {} 条预警",
                successPeople, failedPeople, rows.size());
        return data;
    }

    private void updatePushResult(List<Long> alertIds, String channel, String error) {
        if (alertIds.isEmpty()) return;
        String in = String.join(",", alertIds.stream().map(String::valueOf).toList());
        if (channel != null) {
            jdbcTemplate.update("""
                    UPDATE rdm_risk_alert
                    SET push_channel = ?, push_time = NOW(), push_error = NULL
                    WHERE alert_id IN (%s)
                    """.formatted(in), channel);
        } else {
            jdbcTemplate.update("""
                    UPDATE rdm_risk_alert SET push_error = ? WHERE alert_id IN (%s)
                    """.formatted(in), error);
        }
    }

    /**
     * 群里的消息文案。
     *
     * <p>默认不带金额——预警金额是项目经营数据，推到群里等于全组可见，
     * 谁的项目欠了 67 万这种事不该由机器人广播。群里只给"该去处理了"，
     * 明细留在系统里，点进去才看得到。</p>
     */
    private String buildMessage(List<Map<String, Object>> items) {
        StringBuilder sb = new StringBuilder();
        sb.append("【经营预警】").append(LocalDate.now().toString(), 5, 10)
                .append("　你有 ").append(items.size()).append(" 条待处理\n");

        int shown = 0;
        for (Map<String, Object> item : items) {
            if (shown >= 5) {
                sb.append("· …等 ").append(items.size()).append(" 条\n");
                break;
            }
            sb.append("· ");
            if ("BLOCK".equals(str(item.get("alert_level")))) {
                sb.append("[必须处理] ");
            }
            sb.append(str(item.get("title")));
            if (dispatcher.includeAmount()) {
                sb.append("（").append(plain(dec(item.get("amount")))).append(" 元）");
            }
            sb.append("\n");
            shown++;
        }

        sb.append("\n到「研发管理 → 经营预警」查看明细并处理");
        return sb.toString();
    }

    private static String truncate(String v, int max) {
        if (v == null) return null;
        return v.length() <= max ? v : v.substring(0, max);
    }

    /** 签了合同却没建应收：这笔收入不会自己出现在账上 */
    private int genUnbilled(LocalDate bizDate) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT p.project_id, p.project_name, p.manager_user_id,
                       u.user_realname,
                       (p.contract_amount + p.change_amount) - IFNULL(r.total, 0) AS gap
                FROM rdm_project p
                LEFT JOIN aoa_user u ON u.user_id = p.manager_user_id
                LEFT JOIN (SELECT project_id, SUM(amount) AS total FROM rdm_receivable
                           WHERE status <> 'CANCELLED' GROUP BY project_id) r ON r.project_id = p.project_id
                WHERE p.status <> 'CLOSED' AND p.manager_user_id IS NOT NULL
                  AND (p.contract_amount + p.change_amount) - IFNULL(r.total, 0) > 0.01
                """);
        int n = 0;
        for (Map<String, Object> row : rows) {
            BigDecimal gap = dec(row.get("gap"));
            upsert(bizDate, "UNBILLED", "BLOCK",
                    "有合同额没有建应收",
                    "项目「" + row.get("project_name") + "」有 " + plain(gap)
                            + " 元已签约但没建应收，收入不会自己出现在账上，去应收台账补单",
                    gap, lng(row.get("project_id")), lng(row.get("manager_user_id")),
                    str(row.get("user_realname")), "MANAGER", "/rdm/receivable");
            n++;
        }
        return n;
    }

    /** 逾期未收：按项目聚合，责任人一眼看到自己项目被欠多少 */
    private int genOverdue(LocalDate bizDate) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT r.project_id, p.project_name, p.manager_user_id, u.user_realname,
                       SUM(r.amount - r.received_amount) AS amt,
                       COUNT(*) AS cnt,
                       MAX(DATEDIFF(CURDATE(), r.due_date)) AS max_days
                FROM rdm_receivable r
                JOIN rdm_project p ON p.project_id = r.project_id
                LEFT JOIN aoa_user u ON u.user_id = p.manager_user_id
                WHERE r.status <> 'CANCELLED' AND r.due_date < CURDATE()
                  AND r.amount > r.received_amount
                GROUP BY r.project_id, p.project_name, p.manager_user_id, u.user_realname
                """);
        int n = 0;
        for (Map<String, Object> row : rows) {
            BigDecimal amt = dec(row.get("amt"));
            Object days = row.get("max_days");
            upsert(bizDate, "OVERDUE", "BLOCK",
                    "项目「" + row.get("project_name") + "」有逾期未收款",
                    "共 " + row.get("cnt") + " 笔，最长逾期 " + days + " 天，未收 " + plain(amt)
                            + " 元。按金额排优先级去催",
                    amt, lng(row.get("project_id")), lng(row.get("manager_user_id")),
                    str(row.get("user_realname")), "MANAGER", "/rdm/receivable");
            n++;
        }
        return n;
    }

    /** 超预算 */
    private int genOverspend(LocalDate bizDate) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT p.project_id, p.project_name, p.manager_user_id, u.user_realname,
                       c.cost - p.target_cost_total AS over_amt
                FROM rdm_project p
                JOIN (SELECT project_id, SUM(amount) AS cost FROM rdm_cost_ledger
                      WHERE status = 'NORMAL' GROUP BY project_id) c ON c.project_id = p.project_id
                LEFT JOIN aoa_user u ON u.user_id = p.manager_user_id
                WHERE p.target_cost_total > 0 AND c.cost > p.target_cost_total AND p.status <> 'CLOSED'
                """);
        int n = 0;
        for (Map<String, Object> row : rows) {
            BigDecimal over = dec(row.get("over_amt"));
            upsert(bizDate, "OVERSPEND", "WARN",
                    "项目「" + row.get("project_name") + "」已超预算",
                    "超支 " + plain(over) + " 元，需要说明原因或调整目标成本",
                    over, lng(row.get("project_id")), lng(row.get("manager_user_id")),
                    str(row.get("user_realname")), "MANAGER", "/rdm/cost");
            n++;
        }
        return n;
    }

    /** 已核准未执行的付款：这批钱马上要出，先让人知道 */
    private int genPaymentPending(LocalDate bizDate) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT c.project_id, p.project_name, p.manager_user_id, u.user_realname,
                       SUM(IFNULL(pay.approve_amount, pay.apply_amount)) AS amt,
                       COUNT(*) AS cnt
                FROM rdm_payment pay
                JOIN rdm_contract c ON c.contract_id = pay.contract_id
                JOIN rdm_project p ON p.project_id = c.project_id
                LEFT JOIN aoa_user u ON u.user_id = p.manager_user_id
                WHERE pay.status IN ('APPROVING','APPROVED')
                GROUP BY c.project_id, p.project_name, p.manager_user_id, u.user_realname
                """);
        int n = 0;
        for (Map<String, Object> row : rows) {
            BigDecimal amt = dec(row.get("amt"));
            upsert(bizDate, "PAYMENT_PENDING", "WARN",
                    "项目「" + row.get("project_name") + "」有付款待执行",
                    "共 " + row.get("cnt") + " 笔、合计 " + plain(amt)
                            + " 元付款未执行，执行后才计成本，别让毛利一直虚高",
                    amt, lng(row.get("project_id")), lng(row.get("manager_user_id")),
                    str(row.get("user_realname")), "MANAGER", "/rdm/contract-perf");
            n++;
        }
        return n;
    }

    /** 质保金 90 天内到期 */
    private int genRetentionDue(LocalDate bizDate) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT r.project_id, p.project_name, p.manager_user_id, u.user_realname,
                       SUM(r.amount - r.received_amount) AS amt, MIN(r.due_date) AS due
                FROM rdm_receivable r
                JOIN rdm_project p ON p.project_id = r.project_id
                LEFT JOIN aoa_user u ON u.user_id = p.manager_user_id
                WHERE r.receivable_type = 'RETENTION' AND r.status <> 'CANCELLED'
                  AND r.amount > r.received_amount
                  AND r.due_date BETWEEN CURDATE() AND DATE_ADD(CURDATE(), INTERVAL 90 DAY)
                GROUP BY r.project_id, p.project_name, p.manager_user_id, u.user_realname
                """);
        int n = 0;
        for (Map<String, Object> row : rows) {
            BigDecimal amt = dec(row.get("amt"));
            upsert(bizDate, "RETENTION_DUE", "WARN",
                    "项目「" + row.get("project_name") + "」质保金即将到期",
                    "到期日 " + row.get("due") + "，金额 " + plain(amt) + " 元，到期才有依据去要",
                    amt, lng(row.get("project_id")), lng(row.get("manager_user_id")),
                    str(row.get("user_realname")), "MANAGER", "/rdm/settlement");
            n++;
        }
        return n;
    }

    /**
     * 写一条预警。唯一键冲突时刷新金额与文案，但不动 status——
     * 已经处理掉的预警不会因为第二天重算又跳回"未处理"。
     */
    private void upsert(LocalDate bizDate, String type, String level, String title, String content,
                        BigDecimal amount, Long projectId, Long receiverId, String receiverName,
                        String role, String route) {
        jdbcTemplate.update("""
                INSERT INTO rdm_risk_alert
                  (biz_date, alert_type, alert_level, title, content, amount, project_id,
                   target_type, target_id, receiver_id, receiver_name, receiver_role, route,
                   push_channel, push_time)
                VALUES (?,?,?,?,?,?,?, 'PROJECT', ?, ?, ?, ?, ?, 'INBOX', NOW())
                ON DUPLICATE KEY UPDATE
                  alert_level = VALUES(alert_level),
                  title = VALUES(title),
                  content = VALUES(content),
                  amount = VALUES(amount),
                  receiver_name = VALUES(receiver_name)
                """,
                bizDate, type, level, title, content, amount, projectId,
                projectId == null ? 0L : projectId,
                receiverId == null ? 0L : receiverId,
                receiverName, role, route);
    }

    /* ==================== 查询 ==================== */

    public List<Map<String, Object>> myAlerts(Long userId, String status) {
        StringBuilder sql = new StringBuilder("""
                SELECT a.*, p.project_name
                FROM rdm_risk_alert a
                LEFT JOIN rdm_project p ON p.project_id = a.project_id
                WHERE a.receiver_id = ?
                """);
        List<Object> args = new ArrayList<>();
        args.add(userId);
        if (status != null && !status.isBlank()) {
            sql.append(" AND a.status = ?");
            args.add(status);
        }
        sql.append(" ORDER BY FIELD(a.alert_level,'BLOCK','WARN'), a.amount DESC, a.alert_id DESC");
        return decorate(jdbcTemplate.queryForList(sql.toString(), args.toArray()));
    }

    public List<Map<String, Object>> list(String status, Long projectId, String level) {
        StringBuilder sql = new StringBuilder("""
                SELECT a.*, p.project_name
                FROM rdm_risk_alert a
                LEFT JOIN rdm_project p ON p.project_id = a.project_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) { sql.append(" AND a.status = ?"); args.add(status); }
        if (projectId != null) { sql.append(" AND a.project_id = ?"); args.add(projectId); }
        if (level != null && !level.isBlank()) { sql.append(" AND a.alert_level = ?"); args.add(level); }
        sql.append(" ORDER BY a.biz_date DESC, FIELD(a.alert_level,'BLOCK','WARN'), a.amount DESC");
        return decorate(jdbcTemplate.queryForList(sql.toString(), args.toArray()));
    }

    public Map<String, Object> summary(Long userId) {
        Map<String, Object> mine = jdbcTemplate.queryForMap("""
                SELECT COUNT(*) AS total,
                       IFNULL(SUM(CASE WHEN status = 'PENDING' THEN 1 ELSE 0 END), 0) AS pending,
                       IFNULL(SUM(CASE WHEN status = 'PENDING' AND alert_level = 'BLOCK' THEN 1 ELSE 0 END), 0) AS blockPending,
                       IFNULL(SUM(CASE WHEN status = 'PENDING' THEN amount ELSE 0 END), 0) AS pendingAmount
                FROM rdm_risk_alert WHERE receiver_id = ?
                """, userId);
        Map<String, Object> all = jdbcTemplate.queryForMap("""
                SELECT COUNT(*) AS total,
                       IFNULL(SUM(CASE WHEN status = 'PENDING' THEN 1 ELSE 0 END), 0) AS pending
                FROM rdm_risk_alert WHERE biz_date = CURDATE()
                """);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("myTotal", mine.get("total"));
        data.put("myPending", mine.get("pending"));
        data.put("myBlockPending", mine.get("blockPending"));
        data.put("myPendingAmount", mine.get("pendingAmount"));
        data.put("todayTotal", all.get("total"));
        data.put("todayPending", all.get("pending"));
        return data;
    }

    /* ==================== 处理 ==================== */

    /**
     * 处理预警。
     *
     * <p>只允许两种流向：HANDLED（真解决了）和 IGNORED（确认不用管）。
     * 不做"一键全部已读"——预警的意义是逼人做判断，
     * 全读会把没处理的问题一起藏起来，月底还是对不上账。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void handle(Long alertId, Long userId, String status, String remark) {
        if (!"HANDLED".equals(status) && !"IGNORED".equals(status)) {
            throw new BusinessException("处理结果只能是 HANDLED 或 IGNORED");
        }
        Map<String, Object> row;
        try {
            row = jdbcTemplate.queryForMap("SELECT * FROM rdm_risk_alert WHERE alert_id = ?", alertId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("预警不存在：" + alertId);
        }
        if (!"PENDING".equals(str(row.get("status")))) {
            throw new BusinessException("该预警已处理过，不能重复处理");
        }
        if ("IGNORED".equals(status) && (remark == null || remark.isBlank())) {
            throw new BusinessException("忽略预警必须写明原因，否则下次没人知道为什么放过");
        }
        jdbcTemplate.update("""
                UPDATE rdm_risk_alert
                SET status = ?, handle_by = ?, handle_time = NOW(), handle_remark = ?
                WHERE alert_id = ? AND status = 'PENDING'
                """, status, userId, remark, alertId);
    }

    /* ==================== 内部 ==================== */

    private List<Map<String, Object>> decorate(List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            r.put("typeText", switch (str(r.get("alert_type"))) {
                case "UNBILLED" -> "未建应收";
                case "OVERDUE" -> "逾期未收";
                case "OVERSPEND" -> "超预算";
                case "PAYMENT_PENDING" -> "待执行付款";
                case "RETENTION_DUE" -> "质保到期";
                default -> str(r.get("alert_type"));
            });
            r.put("levelText", "BLOCK".equals(str(r.get("alert_level"))) ? "必须处理" : "知情即可");
            r.put("statusText", switch (str(r.get("status"))) {
                case "PENDING" -> "待处理";
                case "HANDLED" -> "已处理";
                case "IGNORED" -> "已忽略";
                default -> str(r.get("status"));
            });
            Object amount = r.get("amount");
            r.put("amountText", amount == null ? "0.00" : plain(dec(amount)));
        }
        return rows;
    }

    private String plain(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v).trim();
    }

    private static Long lng(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return null;
        if (v instanceof Number n) return n.longValue();
        try {
            return Long.valueOf(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static BigDecimal dec(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return BigDecimal.ZERO;
        if (v instanceof BigDecimal b) return b;
        if (v instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        try {
            return new BigDecimal(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }
}
