package com.oacloud.rdm.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 经营驾驶舱。
 *
 * <p>这个服务不做"把各表数字加起来"这么简单的事，它要回答三个老板真正关心的问题：</p>
 * <ol>
 *   <li><b>公司现在赚多少</b>——但要区分"签了多少"和"确认了多少"。
 *       手里 673 万合同，会计上确认 658 万，差的那 15 万是签了变更却没建应收的，
 *       这部分收入永远不会自己冒出来，必须有人去补单。</li>
 *   <li><b>钱收回来多少</b>——回款率的分母用已确认收入，不用合同额，
 *       否则未确认的那部分会把回款率压低，看着像客户赖账，其实是自己没开票。</li>
 *   <li><b>该先管哪个项目</b>——按毛利、回款、预算、逾期、状态五维打分，
 *       分数低的排前面。分数是个粗糙工具，但比"凭印象"靠谱。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmCockpitService {

    private final JdbcTemplate jdbcTemplate;

    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    /* ==================== 总览 ==================== */

    public Map<String, Object> overview() {
        /* 项目维度拿合同额：rdm_contract 还有分包合同，混在一起会把成本算成收入 */
        Map<String, Object> p = jdbcTemplate.queryForMap("""
                SELECT IFNULL(SUM(contract_amount), 0) AS contract_base,
                       IFNULL(SUM(change_amount), 0) AS change_total,
                       IFNULL(SUM(contract_amount + change_amount), 0) AS contract_total,
                       IFNULL(SUM(target_cost_total), 0) AS budget_total,
                       COUNT(*) AS project_count,
                       SUM(CASE WHEN status IN ('ACTIVE','SETTLING') THEN 1 ELSE 0 END) AS active_count
                FROM rdm_project
                """);

        Map<String, Object> r = jdbcTemplate.queryForMap("""
                SELECT IFNULL(SUM(amount), 0) AS total,
                       IFNULL(SUM(received_amount), 0) AS received,
                       IFNULL(SUM(CASE WHEN due_date < CURDATE() AND amount > received_amount
                                       THEN amount - received_amount ELSE 0 END), 0) AS overdue,
                       IFNULL(SUM(CASE WHEN receivable_type = 'RETENTION' THEN amount - received_amount ELSE 0 END), 0) AS retention
                FROM rdm_receivable WHERE status <> 'CANCELLED'
                """);

        BigDecimal cost = nz(jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(amount),0) FROM rdm_cost_ledger WHERE status = 'NORMAL'", BigDecimal.class));

        Map<String, Object> payable = jdbcTemplate.queryForMap("""
                SELECT IFNULL(SUM(amount), 0) AS total,
                       IFNULL(SUM(amount * retention_rate), 0) AS retention
                FROM rdm_contract WHERE contract_type IN ('SUBCONTRACT','PURCHASE','LEASE')
                """);
        BigDecimal paid = nz(jdbcTemplate.queryForObject("""
                SELECT IFNULL(SUM(IFNULL(approve_amount, apply_amount)), 0) FROM rdm_payment WHERE status = 'PAID'
                """, BigDecimal.class));

        /* 提成负债：已经批下来但还没发出去的钱，是真金白银的欠款 */
        BigDecimal commissionLiability = nz(jdbcTemplate.queryForObject("""
                SELECT IFNULL(SUM(GREATEST(pool_amount - released_amount, 0)), 0)
                FROM rdm_commission_pool WHERE status IN ('APPROVED','PAID')
                """, BigDecimal.class));

        Integer members = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT user_id) FROM rdm_project_member", Integer.class);

        BigDecimal contractTotal = nz(dec(p.get("contract_total")));
        BigDecimal receivableTotal = nz(dec(r.get("total")));
        BigDecimal received = nz(dec(r.get("received")));
        BigDecimal gross = contractTotal.subtract(cost);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("contractBase", nz(dec(p.get("contract_base"))));
        data.put("changeTotal", nz(dec(p.get("change_total"))));
        data.put("contractTotal", contractTotal);
        data.put("receivableTotal", receivableTotal);
        /* 签了但没建应收的部分，收入确认的缺口 */
        data.put("unbilled", contractTotal.subtract(receivableTotal).max(BigDecimal.ZERO));
        data.put("receivedTotal", received);
        data.put("receiveRate", rate(received, receivableTotal));
        data.put("overdueAmount", nz(dec(r.get("overdue"))));
        data.put("overdueRate", rate(nz(dec(r.get("overdue"))), receivableTotal));
        data.put("costTotal", cost);
        data.put("grossProfit", gross);
        data.put("grossRate", rate(gross, contractTotal));
        /* 会计口径：只拿已确认的收入去配比全部成本，可能比合同毛利小一截 */
        data.put("recognizedGross", receivableTotal.subtract(cost));
        data.put("budgetTotal", nz(dec(p.get("budget_total"))));
        data.put("budgetUsage", rate(cost, nz(dec(p.get("budget_total")))));
        data.put("payableTotal", nz(dec(payable.get("total"))));
        data.put("paidTotal", paid);
        data.put("payableBalance", nz(dec(payable.get("total"))).subtract(paid));
        data.put("retentionReceivable", nz(dec(r.get("retention"))));
        data.put("retentionPayable", nz(dec(payable.get("retention"))));
        data.put("commissionLiability", commissionLiability);
        data.put("projectCount", p.get("project_count"));
        data.put("activeCount", p.get("active_count"));
        data.put("memberCount", members);
        data.put("perCapitaRevenue", members != null && members > 0
                ? contractTotal.divide(BigDecimal.valueOf(members), 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO);
        return data;
    }

    /* ==================== 项目健康度 ==================== */

    /**
     * 项目健康度。评分规则是显式的、可解释的：
     * 毛利倒挂扣 40，毛利率低于 10% 扣 20、低于 20% 扣 10；
     * 回款率低于 20% 扣 25、低于 40% 扣 15、低于 60% 扣 5；
     * 超预算扣 20，有逾期扣 10，挂起扣 15。
     *
     * <p>分数只是排序工具，不替代判断——每个扣分项都会以标签形式显示出来，
     * 让人看到"为什么分低"，而不是只有一个莫名其妙的数字。</p>
     */
    public List<Map<String, Object>> projects() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT p.project_id, p.project_code, p.project_name, p.status,
                       p.contract_amount + p.change_amount AS revenue,
                       p.contract_amount AS contract_base,
                       p.change_amount,
                       p.target_cost_total AS budget,
                       IFNULL(c.cost, 0) AS cost,
                       IFNULL(r.total, 0) AS receivable_total,
                       IFNULL(r.received, 0) AS received,
                       IFNULL(r.overdue, 0) AS overdue,
                       IFNULL(m.members, 0) AS members
                FROM rdm_project p
                LEFT JOIN (SELECT project_id, SUM(amount) AS cost FROM rdm_cost_ledger
                           WHERE status = 'NORMAL' GROUP BY project_id) c ON c.project_id = p.project_id
                LEFT JOIN (SELECT project_id, SUM(amount) AS total, SUM(received_amount) AS received,
                                  SUM(CASE WHEN due_date < CURDATE() AND amount > received_amount
                                           THEN amount - received_amount ELSE 0 END) AS overdue
                           FROM rdm_receivable WHERE status <> 'CANCELLED'
                           GROUP BY project_id) r ON r.project_id = p.project_id
                LEFT JOIN (SELECT project_id, COUNT(DISTINCT user_id) AS members
                           FROM rdm_project_member GROUP BY project_id) m ON m.project_id = p.project_id
                ORDER BY p.project_id
                """);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            BigDecimal revenue = nz(dec(row.get("revenue")));
            BigDecimal cost = nz(dec(row.get("cost")));
            BigDecimal budget = nz(dec(row.get("budget")));
            BigDecimal receivable = nz(dec(row.get("receivable_total")));
            BigDecimal received = nz(dec(row.get("received")));
            BigDecimal overdue = nz(dec(row.get("overdue")));
            BigDecimal gross = revenue.subtract(cost);
            BigDecimal grossRate = rate(gross, revenue);
            BigDecimal receiveRate = rate(received, receivable);
            int members = row.get("members") == null ? 0 : ((Number) row.get("members")).intValue();
            String status = str(row.get("status"));

            List<Map<String, Object>> tags = new ArrayList<>();
            int score = 100;

            if (gross.compareTo(BigDecimal.ZERO) < 0) {
                score -= 40;
                tags.add(tag("LOSS", "毛利倒挂", "block"));
            } else if (grossRate.compareTo(new BigDecimal("0.10")) < 0) {
                score -= 20;
                tags.add(tag("LOW_MARGIN", "毛利率不足 10%", "warn"));
            } else if (grossRate.compareTo(new BigDecimal("0.20")) < 0) {
                score -= 10;
                tags.add(tag("THIN_MARGIN", "毛利率偏低", "warn"));
            }

            if (receivable.compareTo(BigDecimal.ZERO) > 0) {
                if (receiveRate.compareTo(new BigDecimal("0.20")) < 0) {
                    score -= 25;
                    tags.add(tag("LOW_RECEIPT", "回款率不足 20%", "block"));
                } else if (receiveRate.compareTo(new BigDecimal("0.40")) < 0) {
                    score -= 15;
                    tags.add(tag("SLOW_RECEIPT", "回款偏慢", "warn"));
                } else if (receiveRate.compareTo(new BigDecimal("0.60")) < 0) {
                    score -= 5;
                }
            }

            if (budget.compareTo(BigDecimal.ZERO) > 0 && cost.compareTo(budget) > 0) {
                score -= 20;
                tags.add(tag("OVER_BUDGET", "已超预算", "block"));
            }

            if (overdue.compareTo(BigDecimal.ZERO) > 0) {
                score -= 10;
                tags.add(tag("OVERDUE", "有逾期款", "warn"));
            }

            /*
             * 挂起扣 25：收入和团队同时停摆，比单纯逾期更该被看见。
             * 只扣 15 的话，一个"没逾期、毛利率还行"的挂起项目会排到最后，
             * 而它恰恰是最需要有人做决定（继续还是终止）的那个。
             */
            if ("SUSPENDED".equals(status)) {
                score -= 25;
                tags.add(tag("SUSPENDED", "已挂起", "warn"));
            }

            /* 签了变更却没建应收：收入永远不会自己出现，必须有人去补 */
            BigDecimal unbilled = revenue.subtract(receivable).max(BigDecimal.ZERO);
            if (unbilled.compareTo(BigDecimal.ZERO) > 0) {
                tags.add(tag("UNBILLED", "未建应收 " + plain(unbilled), "warn"));
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("projectId", row.get("project_id"));
            item.put("projectCode", row.get("project_code"));
            item.put("projectName", row.get("project_name"));
            item.put("status", status);
            item.put("statusText", projectStatusText(status));
            item.put("revenue", revenue);
            item.put("cost", cost);
            item.put("budget", budget);
            item.put("budgetUsage", rate(cost, budget));
            item.put("grossProfit", gross);
            item.put("grossRate", grossRate);
            item.put("receivableTotal", receivable);
            item.put("received", received);
            item.put("receiveRate", receiveRate);
            item.put("overdue", overdue);
            item.put("unbilled", unbilled);
            item.put("members", members);
            item.put("perCapita", members > 0
                    ? revenue.divide(BigDecimal.valueOf(members), 2, RoundingMode.HALF_UP) : BigDecimal.ZERO);
            item.put("healthScore", Math.max(score, 0));
            item.put("tags", tags);
            list.add(item);
        }
        list.sort((a, b) -> Integer.compare(
                ((Number) a.get("healthScore")).intValue(), ((Number) b.get("healthScore")).intValue()));
        return list;
    }

    /* ==================== 趋势 ==================== */

    /**
     * 近 N 个月的成本 / 回款 / 新增应收。
     *
     * <p>三条线放在一起看才有意义：成本先发生、收入按里程碑确认、回款再滞后一步。
     * 如果成本线一直高于收入线，说明项目在垫钱做。</p>
     */
    public Map<String, Object> trend(int months) {
        int n = months <= 0 ? 6 : Math.min(months, 12);
        YearMonth now = YearMonth.now();
        List<String> labels = new ArrayList<>();
        for (int i = n - 1; i >= 0; i--) labels.add(now.minusMonths(i).format(MONTH_FMT));
        String from = now.minusMonths(n - 1).atDay(1).toString();

        Map<String, BigDecimal> costMap = toMonthMap(jdbcTemplate.queryForList("""
                SELECT DATE_FORMAT(occur_date, '%Y-%m') AS m, SUM(amount) AS amt
                FROM rdm_cost_ledger WHERE status = 'NORMAL' AND occur_date >= ?
                GROUP BY m
                """, from));
        Map<String, BigDecimal> receivedMap = toMonthMap(jdbcTemplate.queryForList("""
                SELECT DATE_FORMAT(actual_date, '%Y-%m') AS m, SUM(amount) AS amt
                FROM rdm_fund WHERE direction = 'IN' AND status = 'RECEIVED' AND actual_date >= ?
                GROUP BY m
                """, from));
        Map<String, BigDecimal> revenueMap = toMonthMap(jdbcTemplate.queryForList("""
                SELECT DATE_FORMAT(create_time, '%Y-%m') AS m, SUM(amount) AS amt
                FROM rdm_receivable WHERE status <> 'CANCELLED' AND create_time >= ?
                GROUP BY m
                """, from));

        List<BigDecimal> costSeries = new ArrayList<>();
        List<BigDecimal> receivedSeries = new ArrayList<>();
        List<BigDecimal> revenueSeries = new ArrayList<>();
        for (String label : labels) {
            costSeries.add(costMap.getOrDefault(label, BigDecimal.ZERO));
            receivedSeries.add(receivedMap.getOrDefault(label, BigDecimal.ZERO));
            revenueSeries.add(revenueMap.getOrDefault(label, BigDecimal.ZERO));
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("labels", labels);
        data.put("cost", costSeries);
        data.put("received", receivedSeries);
        data.put("revenue", revenueSeries);
        return data;
    }

    private Map<String, BigDecimal> toMonthMap(List<Map<String, Object>> rows) {
        Map<String, BigDecimal> map = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            map.put(str(row.get("m")), nz(dec(row.get("amt"))));
        }
        return map;
    }

    /* ==================== 质保金到期日历 ==================== */

    public Map<String, Object> retentionCalendar(int months) {
        int n = months <= 0 ? 6 : Math.min(months, 12);
        YearMonth now = YearMonth.now();
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < n; i++) labels.add(now.plusMonths(i).format(MONTH_FMT));

        Map<String, BigDecimal> recvMap = new LinkedHashMap<>();
        Map<String, BigDecimal> payMap = new LinkedHashMap<>();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT DATE_FORMAT(due_date, '%Y-%m') AS m, direction, SUM(amount) AS amt
                FROM rdm_retention WHERE status = 'HOLD' AND due_date IS NOT NULL
                GROUP BY m, direction
                """);
        for (Map<String, Object> row : rows) {
            String m = str(row.get("m"));
            BigDecimal amt = nz(dec(row.get("amt")));
            if ("RECEIVE".equals(str(row.get("direction")))) recvMap.put(m, amt);
            else payMap.put(m, amt);
        }

        List<BigDecimal> recvSeries = new ArrayList<>();
        List<BigDecimal> paySeries = new ArrayList<>();
        BigDecimal totalRecv = BigDecimal.ZERO;
        for (String label : labels) {
            BigDecimal r = recvMap.getOrDefault(label, BigDecimal.ZERO);
            recvSeries.add(r);
            totalRecv = totalRecv.add(r);
            paySeries.add(payMap.getOrDefault(label, BigDecimal.ZERO));
        }

        /*
         * 还没批准决算的项目不会有质保金台账。这里用应收里的质保单兜底，
         * 否则日历会是空的，看着像"公司没有质保金"，其实是流程还没走到。
         */
        if (totalRecv.compareTo(BigDecimal.ZERO) == 0) {
            List<Map<String, Object>> pending = jdbcTemplate.queryForList("""
                    SELECT DATE_FORMAT(due_date, '%Y-%m') AS m, SUM(amount - received_amount) AS amt
                    FROM rdm_receivable
                    WHERE receivable_type = 'RETENTION' AND status <> 'CANCELLED'
                      AND amount > received_amount AND due_date IS NOT NULL
                    GROUP BY m
                    """);
            Map<String, BigDecimal> pendMap = new LinkedHashMap<>();
            for (Map<String, Object> row : pending) pendMap.put(str(row.get("m")), nz(dec(row.get("amt"))));
            recvSeries.clear();
            totalRecv = BigDecimal.ZERO;
            for (String label : labels) {
                BigDecimal r = pendMap.getOrDefault(label, BigDecimal.ZERO);
                recvSeries.add(r);
                totalRecv = totalRecv.add(r);
            }
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("labels", labels);
        data.put("receivable", recvSeries);
        data.put("payable", paySeries);
        data.put("totalReceivable", totalRecv);
        return data;
    }

    /* ==================== 人员毛利贡献 ==================== */

    /**
     * 人员维度毛利贡献。这里刻意分成两个口径，因为它们是两件事：
     *
     * <ul>
     *   <li><b>执行贡献</b>：项目毛利 × 本人工时 / 项目总工时。
     *       衡量"这个人在项目里出了多少力"，可跨项目比较。</li>
     *   <li><b>管理贡献</b>：他担任项目经理的项目毛利之和。
     *       衡量"这个人管的盘子赚了多少钱"，与他自己记多少工时无关。</li>
     * </ul>
     *
     * <p>只看执行贡献，PM 会因为少记工时显得没价值；只看管理贡献，
     * 一个挂名 PM 会白拿所有荣誉。两个都给才看得出真实情况：
     * 李伟管着毛利 140 万的项目，自己只投入 6.5 小时——这既可能是合理分工，
     * 也可能是挂名，需要人去判断。</p>
     *
     * <p>分摊用工时占比，与提成分配同一口径，避免两套账。</p>
     */
    public Map<String, Object> people() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT w.project_id, w.user_id, u.user_realname, r.role_name,
                       SUM(w.hours) AS hours,
                       p.project_name,
                       (p.contract_amount + p.change_amount) AS revenue,
                       p.manager_user_id,
                       IFNULL(c.cost, 0) AS cost,
                       IFNULL(t.total_hours, 0) AS project_hours
                FROM rdm_worklog w
                JOIN rdm_project p ON p.project_id = w.project_id
                LEFT JOIN aoa_user u ON u.user_id = w.user_id
                LEFT JOIN aoa_role_ r ON r.role_id = u.role_id
                LEFT JOIN (SELECT project_id, SUM(amount) AS cost FROM rdm_cost_ledger
                           WHERE status = 'NORMAL' GROUP BY project_id) c ON c.project_id = w.project_id
                LEFT JOIN (SELECT project_id, SUM(hours) AS total_hours FROM rdm_worklog
                           GROUP BY project_id) t ON t.project_id = w.project_id
                GROUP BY w.project_id, w.user_id, u.user_realname, r.role_name,
                         p.project_name, p.contract_amount, p.change_amount, p.manager_user_id,
                         c.cost, t.total_hours
                """);

        Map<Long, Map<String, Object>> acc = new LinkedHashMap<>();
        Map<Long, java.util.Set<Long>> managedSeen = new LinkedHashMap<>();

        for (Map<String, Object> row : rows) {
            Long userId = lng(row.get("user_id"));
            if (userId == null) continue;
            Long projectId = lng(row.get("project_id"));
            BigDecimal hours = nz(dec(row.get("hours")));
            BigDecimal projectHours = nz(dec(row.get("project_hours")));
            BigDecimal revenue = nz(dec(row.get("revenue")));
            BigDecimal cost = nz(dec(row.get("cost")));
            BigDecimal gross = revenue.subtract(cost);

            BigDecimal share = projectHours.compareTo(BigDecimal.ZERO) > 0
                    ? hours.divide(projectHours, 6, RoundingMode.HALF_UP) : BigDecimal.ZERO;

            Map<String, Object> p = acc.computeIfAbsent(userId, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("userId", k);
                m.put("userName", row.get("user_realname"));
                m.put("roleName", row.get("role_name") == null ? "成员" : row.get("role_name"));
                m.put("hours", BigDecimal.ZERO);
                m.put("projectCount", 0);
                m.put("allocRevenue", BigDecimal.ZERO);
                m.put("allocCost", BigDecimal.ZERO);
                m.put("allocGross", BigDecimal.ZERO);
                m.put("managedGross", BigDecimal.ZERO);
                m.put("managedCount", 0);
                m.put("managedProjects", new ArrayList<String>());
                return m;
            });

            p.put("hours", nz(dec(p.get("hours"))).add(hours));
            p.put("projectCount", ((Number) p.get("projectCount")).intValue() + 1);
            p.put("allocRevenue", nz(dec(p.get("allocRevenue"))).add(revenue.multiply(share)));
            p.put("allocCost", nz(dec(p.get("allocCost"))).add(cost.multiply(share)));
            p.put("allocGross", nz(dec(p.get("allocGross"))).add(gross.multiply(share)));

            /* 管理贡献按项目去重，否则 PM 在同一项目记多行工时会重复累加 */
            if (userId.equals(lng(row.get("manager_user_id")))) {
                java.util.Set<Long> seen = managedSeen.computeIfAbsent(userId, k -> new java.util.HashSet<>());
                if (projectId != null && seen.add(projectId)) {
                    p.put("managedGross", nz(dec(p.get("managedGross"))).add(gross));
                    p.put("managedCount", ((Number) p.get("managedCount")).intValue() + 1);
                    @SuppressWarnings("unchecked")
                    List<String> names = (List<String>) p.get("managedProjects");
                    names.add(str(row.get("project_name")));
                }
            }
        }

        /*
         * 光从工时表出发会漏掉一种人：只负责管理、不记工时的项目经理。
         * 张宏管着项目1，但一行工时都没有——他的管理贡献必须单独补进来，
         * 否则"这个 PM 管的盘子赚了多少"根本查不到，而这正是要回答的问题。
         */
        List<Map<String, Object>> managers = jdbcTemplate.queryForList("""
                SELECT p.project_id, p.project_name, p.manager_user_id,
                       u.user_realname, r.role_name,
                       (p.contract_amount + p.change_amount) AS revenue,
                       IFNULL(c.cost, 0) AS cost
                FROM rdm_project p
                LEFT JOIN aoa_user u ON u.user_id = p.manager_user_id
                LEFT JOIN aoa_role_ r ON r.role_id = u.role_id
                LEFT JOIN (SELECT project_id, SUM(amount) AS cost FROM rdm_cost_ledger
                           WHERE status = 'NORMAL' GROUP BY project_id) c ON c.project_id = p.project_id
                WHERE p.manager_user_id IS NOT NULL
                """);
        for (Map<String, Object> row : managers) {
            Long userId = lng(row.get("manager_user_id"));
            Long projectId = lng(row.get("project_id"));
            if (userId == null || projectId == null) continue;
            BigDecimal gross = nz(dec(row.get("revenue"))).subtract(nz(dec(row.get("cost"))));

            Map<String, Object> p = acc.get(userId);
            if (p == null) {
                /* 纯管理者：没有工时，执行贡献为 0，只有管理贡献 */
                p = new LinkedHashMap<>();
                p.put("userId", userId);
                p.put("userName", row.get("user_realname"));
                p.put("roleName", row.get("role_name") == null ? "项目经理" : row.get("role_name"));
                p.put("hours", BigDecimal.ZERO);
                p.put("projectCount", 0);
                p.put("allocRevenue", BigDecimal.ZERO);
                p.put("allocCost", BigDecimal.ZERO);
                p.put("allocGross", BigDecimal.ZERO);
                p.put("managedGross", BigDecimal.ZERO);
                p.put("managedCount", 0);
                p.put("managedProjects", new ArrayList<String>());
                acc.put(userId, p);
            }
            java.util.Set<Long> seen = managedSeen.computeIfAbsent(userId, k -> new java.util.HashSet<>());
            if (seen.add(projectId)) {
                p.put("managedGross", nz(dec(p.get("managedGross"))).add(gross));
                p.put("managedCount", ((Number) p.get("managedCount")).intValue() + 1);
                @SuppressWarnings("unchecked")
                List<String> names = (List<String>) p.get("managedProjects");
                names.add(str(row.get("project_name")));
            }
        }

        BigDecimal totalAlloc = BigDecimal.ZERO;
        for (Map<String, Object> m : acc.values()) {
            totalAlloc = totalAlloc.add(nz(dec(m.get("allocGross"))));
        }

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> m : acc.values()) {
            BigDecimal allocGross = nz(dec(m.get("allocGross"))).setScale(2, RoundingMode.HALF_UP);
            m.put("allocRevenue", nz(dec(m.get("allocRevenue"))).setScale(2, RoundingMode.HALF_UP));
            m.put("allocCost", nz(dec(m.get("allocCost"))).setScale(2, RoundingMode.HALF_UP));
            m.put("allocGross", allocGross);
            m.put("allocGrossRate", rate(allocGross, nz(dec(m.get("allocRevenue")))));
            m.put("managedGross", nz(dec(m.get("managedGross"))).setScale(2, RoundingMode.HALF_UP));
            m.put("grossShare", totalAlloc.compareTo(BigDecimal.ZERO) > 0
                    ? allocGross.divide(totalAlloc, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
            BigDecimal hours = nz(dec(m.get("hours")));
            m.put("hourlyGross", hours.compareTo(BigDecimal.ZERO) > 0
                    ? allocGross.divide(hours, 2, RoundingMode.HALF_UP) : BigDecimal.ZERO);
            list.add(m);
        }
        list.sort((a, b) -> nz(dec(b.get("allocGross"))).compareTo(nz(dec(a.get("allocGross")))));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("people", list);
        data.put("totalAllocGross", totalAlloc.setScale(2, RoundingMode.HALF_UP));
        data.put("peopleCount", list.size());
        return data;
    }

    /* ==================== 待办提醒 ==================== */

    /**
     * 把"数据"变成"结论"：最多返回 5 条今天值得看一眼的事。
     * 每条都带金额和该做什么，而不是只有一个红色感叹号。
     */
    public List<Map<String, Object>> alerts() {
        List<Map<String, Object>> list = new ArrayList<>();

        BigDecimal unbilled = nz(jdbcTemplate.queryForObject("""
                SELECT IFNULL(SUM((p.contract_amount + p.change_amount) -
                       IFNULL((SELECT SUM(r.amount) FROM rdm_receivable r
                               WHERE r.project_id = p.project_id AND r.status <> 'CANCELLED'), 0)), 0)
                FROM rdm_project p
                WHERE (p.contract_amount + p.change_amount) >
                      IFNULL((SELECT SUM(r.amount) FROM rdm_receivable r
                              WHERE r.project_id = p.project_id AND r.status <> 'CANCELLED'), 0)
                """, BigDecimal.class));
        if (unbilled.compareTo(BigDecimal.ZERO) > 0) {
            list.add(alert("UNBILLED", "有合同额没有建应收", "block",
                    "已签约 " + plain(unbilled) + " 元还没确认收入，去应收台账补单，否则回款率会被高估",
                    unbilled, "/rdm/receivable"));
        }

        Map<String, Object> worst = null;
        try {
            worst = jdbcTemplate.queryForMap("""
                    SELECT receivable_code, project_id, amount - received_amount AS outstanding,
                           DATEDIFF(CURDATE(), due_date) AS overdue_days
                    FROM rdm_receivable
                    WHERE status <> 'CANCELLED' AND due_date < CURDATE() AND amount > received_amount
                    ORDER BY (amount - received_amount) DESC LIMIT 1
                    """);
        } catch (Exception ignored) {
            /* 没有逾期就不用提醒 */
        }
        if (worst != null) {
            BigDecimal amt = nz(dec(worst.get("outstanding")));
            list.add(alert("OVERDUE", "最大一笔逾期未收", "block",
                    worst.get("receivable_code") + " 逾期 " + worst.get("overdue_days")
                            + " 天，未收 " + plain(amt) + " 元，优先催这笔", amt, "/rdm/receivable"));
        }

        Map<String, Object> over = null;
        try {
            over = jdbcTemplate.queryForMap("""
                    SELECT p.project_id, p.project_name,
                           IFNULL(c.cost, 0) - p.target_cost_total AS overspend
                    FROM rdm_project p
                    JOIN (SELECT project_id, SUM(amount) AS cost FROM rdm_cost_ledger
                          WHERE status = 'NORMAL' GROUP BY project_id) c ON c.project_id = p.project_id
                    WHERE p.target_cost_total > 0 AND c.cost > p.target_cost_total
                    ORDER BY overspend DESC LIMIT 1
                    """);
        } catch (Exception ignored) {
            /* 没有超支 */
        }
        if (over != null) {
            BigDecimal amt = nz(dec(over.get("overspend")));
            list.add(alert("OVERSPEND", "有项目超出预算", "warn",
                    over.get("project_name") + " 超支 " + plain(amt) + " 元，需要说明原因", amt, "/rdm/cost"));
        }

        BigDecimal retentionDue = nz(jdbcTemplate.queryForObject("""
                SELECT IFNULL(SUM(amount), 0) FROM rdm_retention
                WHERE status = 'HOLD' AND direction = 'RECEIVE'
                  AND due_date BETWEEN CURDATE() AND DATE_ADD(CURDATE(), INTERVAL 90 DAY)
                """, BigDecimal.class));
        if (retentionDue.compareTo(BigDecimal.ZERO) > 0) {
            list.add(alert("RETENTION_DUE", "质保金 90 天内到期", "warn",
                    "有 " + plain(retentionDue) + " 元质保金即将到期，记得去要钱", retentionDue, "/rdm/settlement"));
        }

        BigDecimal pendingPayment = nz(jdbcTemplate.queryForObject("""
                SELECT IFNULL(SUM(IFNULL(approve_amount, apply_amount)), 0) FROM rdm_payment
                WHERE status IN ('APPROVING','APPROVED')
                """, BigDecimal.class));
        if (pendingPayment.compareTo(BigDecimal.ZERO) > 0) {
            list.add(alert("PAYMENT_PENDING", "待执行付款", "warn",
                    "有 " + plain(pendingPayment) + " 元付款已核准未执行，执行后才计成本", pendingPayment, "/rdm/contract-perf"));
        }

        if (list.isEmpty()) {
            list.add(alert("OK", "暂无异常", "pass", "账面没有需要立即处理的问题", BigDecimal.ZERO, null));
        }
        return list.stream().limit(5).toList();
    }

    /* ==================== 工具 ==================== */

    private Map<String, Object> tag(String code, String text, String level) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("text", text);
        m.put("level", level);
        return m;
    }

    private Map<String, Object> alert(String code, String title, String level, String message,
                                      BigDecimal amount, String route) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("title", title);
        m.put("level", level);
        m.put("message", message);
        m.put("amount", amount);
        m.put("route", route);
        return m;
    }

    private String plain(BigDecimal v) {
        return nz(v).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private BigDecimal rate(BigDecimal numerator, BigDecimal denominator) {
        if (denominator == null || denominator.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO;
        return nz(numerator).divide(denominator, 4, RoundingMode.HALF_UP);
    }

    private String projectStatusText(String s) {
        return switch (s == null ? "" : s) {
            case "ACTIVE" -> "进行中";
            case "SUSPENDED" -> "已挂起";
            case "SETTLING" -> "结算中";
            case "CLOSED" -> "已关闭";
            case "DONE" -> "已完成";
            default -> s;
        };
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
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
        if (v == null || String.valueOf(v).isBlank()) return null;
        if (v instanceof BigDecimal b) return b;
        if (v instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        try {
            return new BigDecimal(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
