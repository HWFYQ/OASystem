package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 项目成本核算：人力费率、工时归集、间接费分摊、预算执行与毛利。
 *
 * <p>三条不可动摇的口径：</p>
 * <ol>
 *   <li><b>费率快照</b>：归集时把单价写进流水。费率后来涨了，历史成本不能跟着变；
 *       要改只能红冲重算，绝不 UPDATE 原值。</li>
 *   <li><b>归集幂等</b>：每条工时只入账一次，靠 {@code accrual_key} 唯一索引兜底，
 *       重复跑归集不会把成本翻倍。</li>
 *   <li><b>科目树聚合</b>：预算常编在一级科目（人力、云资源），成本可能记在二级
 *       （开发人力、云服务器）。对比前必须把成本向上汇总到预算所在层级，
 *       否则每个科目都显示"预算 0、超支 100%"。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmCostService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final com.oacloud.rdm.support.RdmSettlementGuard settlementGuard;

    /* ==================== 人力费率 ==================== */

    public List<Map<String, Object>> rates() {
        return jdbcTemplate.queryForList("""
                SELECT r.rate_id, r.scope_type, r.scope_id, r.rate_per_hour, r.cost_subject_id,
                       s.subject_name, r.valid_from, r.valid_to, r.remark,
                       CASE r.scope_type
                         WHEN 'USER'     THEN (SELECT user_realname FROM aoa_user WHERE user_id = r.scope_id)
                         WHEN 'POSITION' THEN (SELECT name FROM aoa_position WHERE position_id = r.scope_id)
                         WHEN 'ROLE'     THEN (SELECT role_name FROM aoa_role_ WHERE role_id = r.scope_id)
                         WHEN 'DEPT'     THEN (SELECT dept_name FROM aoa_dept WHERE dept_id = r.scope_id)
                       END AS scope_name
                FROM rdm_cost_rate r
                LEFT JOIN rdm_cost_subject s ON s.subject_id = r.cost_subject_id
                ORDER BY FIELD(r.scope_type, 'USER', 'POSITION', 'ROLE', 'DEPT'), r.scope_id, r.valid_from DESC
                """);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveRate(Long userId, Map<String, Object> p) {
        String scopeType = str(p.get("scopeType"));
        Long scopeId = lng(p.get("scopeId"));
        BigDecimal rate = dec(p.get("ratePerHour"));
        Long subjectId = lng(p.get("costSubjectId"));
        LocalDate validFrom = date(p.get("validFrom"));
        if (scopeType == null || scopeId == null) throw new BusinessException("费率适用范围不能为空");
        if (rate == null || rate.compareTo(BigDecimal.ZERO) < 0) throw new BusinessException("时薪必须大于等于 0");
        if (subjectId == null) throw new BusinessException("请选择归集的成本科目");
        if (validFrom == null) validFrom = LocalDate.now();
        jdbcTemplate.update("""
                INSERT INTO rdm_cost_rate (scope_type, scope_id, rate_per_hour, cost_subject_id,
                                           valid_from, valid_to, remark, create_by)
                VALUES (?,?,?,?,?,?,?,?)
                ON DUPLICATE KEY UPDATE rate_per_hour = VALUES(rate_per_hour),
                                        cost_subject_id = VALUES(cost_subject_id),
                                        valid_to = VALUES(valid_to),
                                        remark = VALUES(remark)
                """, scopeType, scopeId, rate, subjectId, validFrom, date(p.get("validTo")),
                str(p.get("remark")), userId);
        return jdbcTemplate.queryForObject(
                "SELECT rate_id FROM rdm_cost_rate WHERE scope_type = ? AND scope_id = ? AND valid_from = ?",
                Long.class, scopeType, scopeId, validFrom);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteRate(Long rateId) {
        jdbcTemplate.update("DELETE FROM rdm_cost_rate WHERE rate_id = ?", rateId);
    }

    /** 费率匹配优先级：按人 > 按岗位 > 按角色 > 按部门，同级取生效日最新的一条 */
    private RateTable rateTable(LocalDate day) {
        RateTable t = new RateTable();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT scope_type, scope_id, rate_per_hour, cost_subject_id
                FROM rdm_cost_rate
                WHERE valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?)
                ORDER BY valid_from ASC
                """, day, day);
        for (Map<String, Object> r : rows) {
            String type = str(r.get("scope_type"));
            Long id = lng(r.get("scope_id"));
            Rate rate = new Rate(dec(r.get("rate_per_hour")), lng(r.get("cost_subject_id")));
            /* 同一 scope 多条时，后写（生效更晚）覆盖先写 */
            switch (type == null ? "" : type) {
                case "USER" -> t.user.put(id, rate);
                case "POSITION" -> t.position.put(id, rate);
                case "ROLE" -> t.role.put(id, rate);
                case "DEPT" -> t.dept.put(id, rate);
                default -> { }
            }
        }
        return t;
    }

    /* ==================== 工时归集 ==================== */

    /**
     * 扫描未归集工时，按发生日的费率折算人工成本写入流水。
     *
     * @return 本次归集结果（条数、金额、因无费率跳过的明细）
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> accrueLabor(Long userId, LocalDate from, LocalDate to) {
        StringBuilder sql = new StringBuilder("""
                SELECT w.log_id, w.project_id, w.user_id, w.work_date, w.hours,
                       u.position_id, u.dept_id, u.role_id, u.user_realname
                FROM rdm_worklog w
                JOIN aoa_user u ON u.user_id = w.user_id
                LEFT JOIN rdm_cost_ledger l ON l.accrual_key = CONCAT('LABOR:', w.log_id)
                WHERE l.ledger_id IS NULL
                """);
        List<Object> args = new ArrayList<>();
        if (from != null) {
            sql.append(" AND w.work_date >= ?");
            args.add(from);
        }
        if (to != null) {
            sql.append(" AND w.work_date <= ?");
            args.add(to);
        }
        sql.append(" ORDER BY w.work_date, w.log_id");

        List<Map<String, Object>> logs = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        Map<LocalDate, RateTable> cache = new HashMap<>();
        int accrued = 0;
        BigDecimal amountSum = BigDecimal.ZERO;
        List<Map<String, Object>> skipped = new ArrayList<>();

        for (Map<String, Object> w : logs) {
            LocalDate day = date(w.get("work_date"));
            RateTable table = cache.computeIfAbsent(day, this::rateTable);
            Rate rate = table.resolve(lng(w.get("user_id")), lng(w.get("position_id")),
                    lng(w.get("role_id")), lng(w.get("dept_id")));
            if (rate == null || rate.hourly() == null) {
                /* 不静默跳过：无费率的人成本会永远偏低，必须让操作者看见 */
                Map<String, Object> miss = new LinkedHashMap<>();
                miss.put("logId", w.get("log_id"));
                miss.put("user", str(w.get("user_realname")));
                miss.put("date", String.valueOf(day));
                miss.put("hours", w.get("hours"));
                skipped.add(miss);
                continue;
            }
            BigDecimal hours = dec(w.get("hours"));
            if (hours == null || hours.compareTo(BigDecimal.ZERO) <= 0) continue;
            BigDecimal amount = hours.multiply(rate.hourly()).setScale(2, RoundingMode.HALF_UP);
            int n = jdbcTemplate.update("""
                    INSERT IGNORE INTO rdm_cost_ledger
                      (project_id, subject_id, amount, qty, unit_price, source_type, source_id,
                       occur_date, biz_period, accrual_key, status, remark, create_by)
                    VALUES (?,?,?,?,?, 'LABOR', ?, ?,?,?, 'NORMAL', '工时自动归集', ?)
                    """,
                    lng(w.get("project_id")), rate.subjectId(), amount, hours, rate.hourly(),
                    lng(w.get("log_id")), day, YearMonth.from(day).toString(),
                    "LABOR:" + w.get("log_id"), userId);
            if (n > 0) {
                accrued++;
                amountSum = amountSum.add(amount);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scanned", logs.size());
        result.put("accrued", accrued);
        result.put("amount", amountSum);
        result.put("skipped", skipped);
        log.info("工时归集完成：扫描 {} 条，归集 {} 条，金额 {}，无费率跳过 {} 条",
                logs.size(), accrued, amountSum, skipped.size());
        return result;
    }

    /* ==================== 成本流水 ==================== */

    public List<Map<String, Object>> ledger(Long projectId, Long subjectId, String period) {
        StringBuilder sql = new StringBuilder("""
                SELECT l.ledger_id, l.project_id, l.subject_id, s.subject_name, l.amount, l.qty,
                       l.unit_price, l.source_type, l.source_id, l.occur_date, l.biz_period,
                       l.status, l.reversed_by, l.is_allocated, l.remark, l.create_time,
                       u.user_realname AS create_name
                FROM rdm_cost_ledger l
                LEFT JOIN rdm_cost_subject s ON s.subject_id = l.subject_id
                LEFT JOIN aoa_user u ON u.user_id = l.create_by
                WHERE l.project_id = ?
                """);
        List<Object> args = new ArrayList<>();
        args.add(projectId);
        if (subjectId != null) {
            sql.append(" AND l.subject_id = ?");
            args.add(subjectId);
        }
        if (period != null && !period.isBlank()) {
            sql.append(" AND l.biz_period = ?");
            args.add(period);
        }
        sql.append(" ORDER BY l.occur_date DESC, l.ledger_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    /** 手工登记成本：外采、云资源、差旅、分包等没有系统来源的费用 */
    @Transactional(rollbackFor = Exception.class)
    public Long addLedger(Long userId, Long projectId, Map<String, Object> p) {
        scope.requireOperable(userId, projectId);
        /* 已结项决算的项目账面冻结，再记成本会让决算数变成假数 */
        settlementGuard.assertOpen(projectId);
        Long subjectId = lng(p.get("subjectId"));
        BigDecimal amount = dec(p.get("amount"));
        if (subjectId == null) throw new BusinessException("请选择成本科目");
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) throw new BusinessException("成本金额必须大于 0");
        LocalDate occur = date(p.get("occurDate"));
        if (occur == null) occur = LocalDate.now();
        String sourceType = str(p.get("sourceType"));
        if (sourceType == null) sourceType = "MANUAL";
        jdbcTemplate.update("""
                INSERT INTO rdm_cost_ledger
                  (project_id, subject_id, amount, qty, unit_price, source_type, source_id,
                   occur_date, biz_period, status, remark, create_by)
                VALUES (?,?,?,?,?,?,?,?,?, 'NORMAL', ?, ?)
                """,
                projectId, subjectId, amount, dec(p.get("qty")), dec(p.get("unitPrice")),
                sourceType, lng(p.get("sourceId")), occur, YearMonth.from(occur).toString(),
                str(p.get("remark")), userId);
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    /** 红冲：不物理删除，生成一条反向流水并把原流水标记为 REVERSED，保留可追溯 */
    @Transactional(rollbackFor = Exception.class)
    public void reverseLedger(Long userId, Long ledgerId, String reason) {
        Map<String, Object> row;
        try {
            row = jdbcTemplate.queryForMap("SELECT * FROM rdm_cost_ledger WHERE ledger_id = ?", ledgerId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("成本流水不存在：" + ledgerId);
        }
        Long projectId = lng(row.get("project_id"));
        scope.requireOperable(userId, projectId);
        settlementGuard.assertOpen(projectId);
        if ("REVERSED".equals(str(row.get("status")))) throw new BusinessException("该流水已红冲，不能重复操作");
        if ("REVERSE".equals(str(row.get("source_type")))) throw new BusinessException("红冲流水本身不能再红冲");
        BigDecimal amount = dec(row.get("amount"));
        jdbcTemplate.update("""
                INSERT INTO rdm_cost_ledger
                  (project_id, subject_id, amount, qty, unit_price, source_type, source_id,
                   occur_date, biz_period, status, reversed_by, remark, create_by)
                VALUES (?,?,?,?,?, 'REVERSE', ?, ?,?, 'NORMAL', ?, ?, ?)
                """,
                projectId, lng(row.get("subject_id")), amount.negate(), dec(row.get("qty")),
                dec(row.get("unit_price")), ledgerId, row.get("occur_date"), row.get("biz_period"),
                ledgerId, "红冲：" + (reason == null ? "" : reason), userId);
        jdbcTemplate.update("UPDATE rdm_cost_ledger SET status = 'REVERSED' WHERE ledger_id = ?", ledgerId);
    }

    /* ==================== 间接费分摊 ==================== */

    public List<Map<String, Object>> pools(String period) {
        StringBuilder sql = new StringBuilder("""
                SELECT p.pool_id, p.period, p.subject_id, s.subject_name, p.total_amount, p.status,
                       (SELECT COUNT(*) FROM rdm_cost_alloc a WHERE a.pool_id = p.pool_id) AS project_count
                FROM rdm_cost_pool p
                LEFT JOIN rdm_cost_subject s ON s.subject_id = p.subject_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (period != null && !period.isBlank()) {
            sql.append(" AND p.period = ?");
            args.add(period);
        }
        sql.append(" ORDER BY p.period DESC, p.pool_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long savePool(Long userId, Map<String, Object> p) {
        String period = str(p.get("period"));
        Long subjectId = lng(p.get("subjectId"));
        BigDecimal total = dec(p.get("totalAmount"));
        if (period == null || subjectId == null) throw new BusinessException("期间与科目不能为空");
        if (total == null || total.compareTo(BigDecimal.ZERO) <= 0) throw new BusinessException("池金额必须大于 0");
        jdbcTemplate.update("""
                INSERT INTO rdm_cost_pool (period, subject_id, total_amount, status, create_by)
                VALUES (?,?,?, 'OPEN', ?)
                ON DUPLICATE KEY UPDATE total_amount = VALUES(total_amount)
                """, period, subjectId, total, userId);
        return jdbcTemplate.queryForObject(
                "SELECT pool_id FROM rdm_cost_pool WHERE period = ? AND subject_id = ?",
                Long.class, period, subjectId);
    }

    /**
     * 按各项目本期人工工时占比把间接费摊到项目上。
     * 没有任何工时的期间不分摊——池子保持 OPEN 并报错，而不是拿 0 当分母算出一堆 0。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> allocate(Long userId, Long poolId) {
        Map<String, Object> pool;
        try {
            pool = jdbcTemplate.queryForMap("SELECT * FROM rdm_cost_pool WHERE pool_id = ?", poolId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("间接费池不存在：" + poolId);
        }
        String period = str(pool.get("period"));
        Long subjectId = lng(pool.get("subject_id"));
        BigDecimal total = dec(pool.get("total_amount"));
        if ("ALLOCATED".equals(str(pool.get("status")))) {
            throw new BusinessException("该期间已分摊，如需重算请先红冲分摊流水");
        }
        List<Map<String, Object>> hours = jdbcTemplate.queryForList("""
                SELECT project_id, SUM(hours) AS hours FROM rdm_worklog
                WHERE DATE_FORMAT(work_date, '%Y-%m') = ?
                GROUP BY project_id HAVING SUM(hours) > 0
                """, period);
        if (hours.isEmpty()) throw new BusinessException("该期间没有任何工时，无法按工时占比分摊");
        BigDecimal totalHours = hours.stream()
                .map(h -> nz(dec(h.get("hours"))))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalHours.compareTo(BigDecimal.ZERO) <= 0) throw new BusinessException("该期间工时合计为 0");

        BigDecimal allocated = BigDecimal.ZERO;
        List<Map<String, Object>> detail = new ArrayList<>();
        for (Map<String, Object> h : hours) {
            Long projectId = lng(h.get("project_id"));
            BigDecimal projectHours = nz(dec(h.get("hours")));
            BigDecimal amount = projectHours.multiply(total)
                    .divide(totalHours, 2, RoundingMode.HALF_UP);
            allocated = allocated.add(amount);
            jdbcTemplate.update("""
                    INSERT INTO rdm_cost_alloc (pool_id, project_id, hours, amount)
                    VALUES (?,?,?,?)
                    ON DUPLICATE KEY UPDATE hours = VALUES(hours), amount = VALUES(amount)
                    """, poolId, projectId, projectHours, amount);
            jdbcTemplate.update("""
                    INSERT IGNORE INTO rdm_cost_ledger
                      (project_id, subject_id, amount, qty, source_type, source_id,
                       occur_date, biz_period, is_allocated, accrual_key, status, remark, create_by)
                    VALUES (?,?,?,?, 'ALLOCATE', ?, LAST_DAY(?), ?, 1, ?, 'NORMAL', '间接费分摊', ?)
                    """,
                    projectId, subjectId, amount, projectHours, poolId, period + "-01", period,
                    "ALLOC:" + poolId + ":" + projectId, userId);
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("projectId", projectId);
            d.put("hours", projectHours);
            d.put("amount", amount);
            detail.add(d);
        }
        /* 尾差补到最后一条，保证分摊合计等于池金额 */
        BigDecimal diff = total.subtract(allocated);
        if (diff.compareTo(BigDecimal.ZERO) != 0 && !detail.isEmpty()) {
            Map<String, Object> last = detail.get(detail.size() - 1);
            Long lastProject = lng(last.get("projectId"));
            jdbcTemplate.update("""
                    UPDATE rdm_cost_ledger SET amount = amount + ?
                    WHERE accrual_key = ? AND status = 'NORMAL'
                    """, diff, "ALLOC:" + poolId + ":" + lastProject);
            last.put("amount", nz(dec(last.get("amount"))).add(diff));
        }
        jdbcTemplate.update("UPDATE rdm_cost_pool SET status = 'ALLOCATED' WHERE pool_id = ?", poolId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("poolId", poolId);
        result.put("period", period);
        result.put("totalAmount", total);
        result.put("projects", detail);
        return result;
    }

    public List<Map<String, Object>> allocations(Long poolId) {
        return jdbcTemplate.queryForList("""
                SELECT a.alloc_id, a.project_id, p.project_name, a.hours, a.amount
                FROM rdm_cost_alloc a LEFT JOIN rdm_project p ON p.project_id = a.project_id
                WHERE a.pool_id = ? ORDER BY a.amount DESC
                """, poolId);
    }

    /* ==================== 预算执行与毛利 ==================== */

    /** 单项目成本分析：预算 vs 实际（按科目树聚合）、挣值、完工估算、毛利 */
    public Map<String, Object> analysis(Long projectId) {
        Map<String, Object> project;
        try {
            project = jdbcTemplate.queryForMap("""
                    SELECT project_id, project_code, project_name, status, contract_amount, change_amount,
                           target_cost_total, plan_start_date, plan_end_date
                    FROM rdm_project WHERE project_id = ?
                    """, projectId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("项目不存在：" + projectId);
        }

        List<Map<String, Object>> subjects = jdbcTemplate.queryForList(
                "SELECT subject_id, subject_code, subject_name, parent_id, sort_order FROM rdm_cost_subject WHERE status = 1 ORDER BY sort_order, subject_id");
        Map<Long, BigDecimal> budgetBySubject = new HashMap<>();
        for (Map<String, Object> r : jdbcTemplate.queryForList(
                "SELECT subject_id, SUM(amount) AS amount FROM rdm_budget WHERE project_id = ? AND status = 'APPROVED' GROUP BY subject_id",
                projectId)) {
            budgetBySubject.put(lng(r.get("subject_id")), nz(dec(r.get("amount"))));
        }
        Map<Long, BigDecimal> actualBySubject = new HashMap<>();
        for (Map<String, Object> r : jdbcTemplate.queryForList(
                "SELECT subject_id, SUM(amount) AS amount FROM rdm_cost_ledger WHERE project_id = ? AND status = 'NORMAL' GROUP BY subject_id",
                projectId)) {
            actualBySubject.put(lng(r.get("subject_id")), nz(dec(r.get("amount"))));
        }

        Map<Long, List<Long>> children = new HashMap<>();
        for (Map<String, Object> s : subjects) {
            Long pid = lng(s.get("parent_id"));
            if (pid != null) children.computeIfAbsent(pid, k -> new ArrayList<>()).add(lng(s.get("subject_id")));
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> s : subjects) {
            Long id = lng(s.get("subject_id"));
            BigDecimal budget = agg(id, budgetBySubject, children);
            BigDecimal actual = agg(id, actualBySubject, children);
            if (budget.compareTo(BigDecimal.ZERO) == 0 && actual.compareTo(BigDecimal.ZERO) == 0) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("subjectId", id);
            row.put("subjectName", s.get("subject_name"));
            row.put("parentId", s.get("parent_id"));
            row.put("budget", budget);
            row.put("actual", actual);
            row.put("variance", budget.subtract(actual));
            row.put("usageRate", budget.compareTo(BigDecimal.ZERO) > 0
                    ? actual.multiply(BigDecimal.valueOf(100)).divide(budget, 1, RoundingMode.HALF_UP)
                    : (actual.compareTo(BigDecimal.ZERO) > 0 ? BigDecimal.valueOf(100) : BigDecimal.ZERO));
            row.put("level", s.get("parent_id") == null ? 1 : 2);
            rows.add(row);
        }

        BigDecimal bac = budgetBySubject.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal ac = actualBySubject.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal progress = progressPercent(projectId);
        BigDecimal ev = bac.multiply(progress).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal cpi = ac.compareTo(BigDecimal.ZERO) > 0
                ? ev.divide(ac, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        BigDecimal eac = cpi.compareTo(BigDecimal.ZERO) > 0
                ? ac.add(bac.subtract(ev).divide(cpi, 2, RoundingMode.HALF_UP))
                : ac;

        BigDecimal contract = nz(dec(project.get("contract_amount")));
        BigDecimal change = nz(dec(project.get("change_amount")));
        BigDecimal revenue = contract.add(change);
        BigDecimal grossProfit = revenue.subtract(ac);
        BigDecimal marginRate = revenue.compareTo(BigDecimal.ZERO) > 0
                ? grossProfit.multiply(BigDecimal.valueOf(100)).divide(revenue, 1, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("contractAmount", contract);
        summary.put("changeAmount", change);
        summary.put("revenue", revenue);
        summary.put("bac", bac);
        summary.put("ac", ac);
        summary.put("ev", ev);
        summary.put("cpi", cpi);
        summary.put("progress", progress);
        summary.put("eac", eac);
        summary.put("grossProfit", grossProfit);
        summary.put("grossMarginRate", marginRate);
        summary.put("budgetUsage", bac.compareTo(BigDecimal.ZERO) > 0
                ? ac.multiply(BigDecimal.valueOf(100)).divide(bac, 1, RoundingMode.HALF_UP)
                : BigDecimal.ZERO);
        summary.put("overBudget", bac.compareTo(BigDecimal.ZERO) > 0 && ac.compareTo(bac) > 0);
        /* 完工偏差预测：按当前 CPI 干下去，最终会比预算多花多少 */
        summary.put("forecastOverrun", eac.subtract(bac));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("project", project);
        result.put("summary", summary);
        result.put("subjects", rows);
        return result;
    }

    /** 全项目成本概览（管理视角）：毛利排行 + 超支预警 */
    public List<Map<String, Object>> overview() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT p.project_id, p.project_code, p.project_name, p.status, p.priority,
                       p.contract_amount, p.change_amount, p.target_cost_total,
                       d.dept_name AS team_name,
                       IFNULL((SELECT SUM(b.amount) FROM rdm_budget b
                               WHERE b.project_id = p.project_id AND b.status = 'APPROVED'), 0) AS budget_total,
                       IFNULL((SELECT SUM(l.amount) FROM rdm_cost_ledger l
                               WHERE l.project_id = p.project_id AND l.status = 'NORMAL'), 0) AS actual_cost
                FROM rdm_project p LEFT JOIN aoa_dept d ON d.dept_id = p.team_id
                WHERE p.status <> 'ARCHIVED'
                ORDER BY p.project_id
                """);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Long pid = lng(r.get("project_id"));
            BigDecimal revenue = nz(dec(r.get("contract_amount"))).add(nz(dec(r.get("change_amount"))));
            BigDecimal budgetTotal = nz(dec(r.get("budget_total")));
            BigDecimal actual = nz(dec(r.get("actual_cost")));
            BigDecimal profit = revenue.subtract(actual);
            BigDecimal usage = budgetTotal.compareTo(BigDecimal.ZERO) > 0
                    ? actual.multiply(BigDecimal.valueOf(100)).divide(budgetTotal, 1, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            Map<String, Object> row = new LinkedHashMap<>(r);
            row.put("revenue", revenue);
            row.put("grossProfit", profit);
            row.put("grossMarginRate", revenue.compareTo(BigDecimal.ZERO) > 0
                    ? profit.multiply(BigDecimal.valueOf(100)).divide(revenue, 1, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO);
            row.put("budgetUsage", usage);
            row.put("progress", progressPercent(pid));
            /* 红黄绿灯：超支 >100% 红，>90% 黄，其余绿 */
            row.put("alertLevel", usage.compareTo(BigDecimal.valueOf(100)) > 0 ? "RED"
                    : usage.compareTo(BigDecimal.valueOf(90)) > 0 ? "YELLOW" : "GREEN");
            result.add(row);
        }
        result.sort((a, b) -> nz(dec(b.get("grossProfit"))).compareTo(nz(dec(a.get("grossProfit")))));
        return result;
    }

    /* ==================== 内部工具 ==================== */

    private BigDecimal agg(Long id, Map<Long, BigDecimal> values, Map<Long, List<Long>> children) {
        BigDecimal sum = nz(values.get(id));
        for (Long child : children.getOrDefault(id, List.of())) {
            sum = sum.add(agg(child, values, children));
        }
        return sum;
    }

    private BigDecimal progressPercent(Long projectId) {
        BigDecimal byStage = jdbcTemplate.queryForObject(
                "SELECT IFNULL(ROUND(AVG(progress)),0) FROM rdm_stage WHERE project_id = ? AND status <> 'SKIPPED'",
                BigDecimal.class, projectId);
        if (byStage != null && byStage.compareTo(BigDecimal.ZERO) > 0) return byStage;
        return nz(jdbcTemplate.queryForObject(
                "SELECT IFNULL(ROUND(AVG(progress)),0) FROM rdm_iteration WHERE project_id = ?",
                BigDecimal.class, projectId));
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

    private static LocalDate date(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return null;
        if (v instanceof LocalDate d) return d;
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        if (v instanceof java.util.Date d) return new java.sql.Date(d.getTime()).toLocalDate();
        try {
            return LocalDate.parse(String.valueOf(v).trim().substring(0, 10));
        } catch (Exception e) {
            return null;
        }
    }

    /** 单日费率快照，按优先级匹配 */
    private record Rate(BigDecimal hourly, Long subjectId) { }

    private static final class RateTable {
        final Map<Long, Rate> user = new HashMap<>();
        final Map<Long, Rate> position = new HashMap<>();
        final Map<Long, Rate> role = new HashMap<>();
        final Map<Long, Rate> dept = new HashMap<>();

        Rate resolve(Long userId, Long positionId, Long roleId, Long deptId) {
            Rate r = userId != null ? user.get(userId) : null;
            if (r == null && positionId != null) r = position.get(positionId);
            if (r == null && roleId != null) r = role.get(roleId);
            if (r == null && deptId != null) r = dept.get(deptId);
            return r;
        }
    }
}
