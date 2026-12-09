package com.oacloud.rdm.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.api.system.PayslipClient;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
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
 * 项目提成核算：规则、计提、分配、审批、发放。
 *
 * <p>四道闸门，缺一条钱就会算错：</p>
 * <ol>
 *   <li><b>基数只认毛利</b>：合同额 + 已确认变更 - 实际成本。负毛利提成池强制为 0，
 *       不发负提成，也不允许"亏了还分钱"。</li>
 *   <li><b>算出来 ≠ 能发</b>：池金额按回款率释放，并预留质保金比例。
 *       客户尾款没到账就先发提成，是这类系统最常见的亏损来源。</li>
 *   <li><b>分配有门槛和封顶</b>：成员按工时占比，低于门槛（绝对工时与占比取大）不参与；
 *       成员池内单人不超过上限，防止一个人吃掉整个成员池。</li>
 *   <li><b>发放幂等</b>：每笔提成带 {@code COMMISSION:{allocId}} 作为工资项幂等键，
 *       重复点发放不会重复发钱；工资条已发布则拒绝追加。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmCommissionService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final PayslipClient payslipClient;
    private final com.oacloud.rdm.support.RdmSettlementGuard settlementGuard;

    /** 内部服务令牌，调用薪资服务的提成发放接口时携带 */
    @Value("${oa.internal.token:oa-internal-2026}")
    private String internalToken;

    /* ==================== 规则 ==================== */

    public List<Map<String, Object>> rules() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM rdm_commission_rule ORDER BY status DESC, rule_id DESC");
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            result.add(decorateRule(r));
        }
        return result;
    }

    /** 把 JSON 列解析成前端直接可渲染的结构，前端不再做任何映射 */
    private Map<String, Object> decorateRule(Map<String, Object> row) {
        Map<String, Object> m = new LinkedHashMap<>(row);
        List<Map<String, Object>> tiers = parseList(str(row.get("tiers_json")));
        Map<String, Object> release = parseMap(str(row.get("release_json")));
        Map<String, Object> roleWeight = parseMap(str(row.get("role_weight_json")));
        m.put("tiers", tiers);
        m.put("release", release);
        m.put("roleWeight", roleWeight);
        m.put("tierText", tierText(tiers));
        m.put("roleWeightText", roleWeightText(roleWeight));
        m.put("warranty", release.get("warranty") == null ? BigDecimal.ZERO : dec(release.get("warranty")));
        return m;
    }

    private String tierText(List<Map<String, Object>> tiers) {
        if (tiers == null || tiers.isEmpty()) return "-";
        StringBuilder sb = new StringBuilder();
        BigDecimal lower = null;
        for (Map<String, Object> t : tiers) {
            Object lte = t.get("lte");
            BigDecimal rate = dec(t.get("rate"));
            String pct = rate == null ? "-" : rate.multiply(BigDecimal.valueOf(100)).stripTrailingZeros().toPlainString() + "%";
            if (sb.length() > 0) sb.append(" / ");
            if (lte == null) {
                sb.append(">").append(wan(lower)).append(" ").append(pct);
            } else {
                BigDecimal upper = dec(lte);
                if (lower == null) {
                    sb.append("≤").append(wan(upper));
                } else {
                    sb.append(wan(lower)).append("~").append(wan(upper));
                }
                sb.append(" ").append(pct);
                lower = upper;
            }
        }
        return sb.toString();
    }

    private String roleWeightText(Map<String, Object> rw) {
        if (rw == null || rw.isEmpty()) return "-";
        BigDecimal pm = dec(rw.get("PM"));
        BigDecimal product = dec(rw.get("PRODUCT"));
        BigDecimal member = dec(rw.get("MEMBER"));
        return "项目经理 " + pct(pm) + " / 产品 " + pct(product) + " / 成员 " + pct(member);
    }

    private static String pct(BigDecimal v) {
        if (v == null) return "0%";
        return v.multiply(BigDecimal.valueOf(100)).stripTrailingZeros().toPlainString() + "%";
    }

    private static String wan(BigDecimal v) {
        if (v == null) return "0";
        return v.divide(BigDecimal.valueOf(10000), 0, RoundingMode.HALF_UP).toPlainString() + "万";
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveRule(Long userId, Map<String, Object> p) {
        String ruleName = str(p.get("ruleName"));
        if (ruleName == null || ruleName.isBlank()) throw new BusinessException("规则名称不能为空");
        Object tiersObj = p.get("tiers");
        if (!(tiersObj instanceof List<?> tiers) || tiers.isEmpty()) throw new BusinessException("提成阶梯不能为空");

        Map<String, Object> roleWeight = p.get("roleWeight") instanceof Map<?, ?> m
                ? castMap(m)
                : Map.of("PM", 0.40, "PRODUCT", 0.20, "MEMBER", 0.40);
        BigDecimal pm = dec(roleWeight.get("PM"));
        BigDecimal product = dec(roleWeight.get("PRODUCT"));
        BigDecimal member = dec(roleWeight.get("MEMBER"));
        BigDecimal sum = nz(pm).add(nz(product)).add(nz(member));
        if (sum.compareTo(BigDecimal.ONE) != 0) {
            throw new BusinessException("三方分配比例必须合计 100%，当前为 " + pct(sum));
        }

        BigDecimal warranty = dec(p.get("warranty"));
        if (warranty == null) warranty = new BigDecimal("0.10");
        if (warranty.compareTo(BigDecimal.ZERO) < 0 || warranty.compareTo(BigDecimal.ONE) > 0) {
            throw new BusinessException("质保留存比例需在 0~100% 之间");
        }

        String baseType = str(p.get("baseType"));
        if (baseType == null) baseType = "GROSS_PROFIT";
        BigDecimal minHours = dec(p.get("minHours"));
        BigDecimal minRatio = dec(p.get("minHoursRatio"));
        BigDecimal singleCap = dec(p.get("singleCap"));
        LocalDate from = date(p.get("effectiveFrom"));
        Integer status = p.get("status") == null ? 1 : Integer.valueOf(String.valueOf(p.get("status")));
        Long ruleId = lng(p.get("ruleId"));

        try {
            String tiersJson = JSON.writeValueAsString(tiers);
            String releaseJson = JSON.writeValueAsString(Map.of("warranty", warranty));
            String weightJson = JSON.writeValueAsString(roleWeight);
            if (ruleId == null) {
                jdbcTemplate.update("""
                        INSERT INTO rdm_commission_rule
                          (rule_name, base_type, tiers_json, release_json, role_weight_json,
                           min_hours, min_hours_ratio, single_cap, effective_from, status, remark, create_by)
                        VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
                        """,
                        ruleName, baseType, tiersJson, releaseJson, weightJson,
                        minHours == null ? new BigDecimal("4") : minHours,
                        minRatio == null ? new BigDecimal("0.05") : minRatio,
                        singleCap == null ? new BigDecimal("0.30") : singleCap,
                        from == null ? LocalDate.now() : from, status, str(p.get("remark")), userId);
                return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            }
            jdbcTemplate.update("""
                    UPDATE rdm_commission_rule
                    SET rule_name = ?, base_type = ?, tiers_json = ?, release_json = ?, role_weight_json = ?,
                        min_hours = ?, min_hours_ratio = ?, single_cap = ?, effective_from = ?, status = ?, remark = ?
                    WHERE rule_id = ?
                    """,
                    ruleName, baseType, tiersJson, releaseJson, weightJson,
                    minHours == null ? new BigDecimal("4") : minHours,
                    minRatio == null ? new BigDecimal("0.05") : minRatio,
                    singleCap == null ? new BigDecimal("0.30") : singleCap,
                    from == null ? LocalDate.now() : from, status, str(p.get("remark")), ruleId);
            return ruleId;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("规则保存失败：" + e.getMessage());
        }
    }

    /* ==================== 计提 ==================== */

    public List<Map<String, Object>> pools(String period, Long projectId) {
        StringBuilder sql = new StringBuilder("""
                SELECT c.pool_id, c.project_id, p.project_name, p.project_code, c.rule_id, r.rule_name,
                       c.calc_period, c.revenue, c.actual_cost, c.base_amount, c.tier_rate, c.pool_amount,
                       c.receivable_ratio, c.released_amount, c.negative_flag, c.status, c.version,
                       c.approve_by, c.approve_time, c.remark, c.create_time,
                       u.user_realname AS approve_name,
                       (SELECT COUNT(*) FROM rdm_commission_alloc a WHERE a.pool_id = c.pool_id) AS member_count,
                       (SELECT IFNULL(SUM(a.released_amount), 0) FROM rdm_commission_alloc a
                        WHERE a.pool_id = c.pool_id AND a.status = 'PAID') AS paid_amount
                FROM rdm_commission_pool c
                LEFT JOIN rdm_project p ON p.project_id = c.project_id
                LEFT JOIN rdm_commission_rule r ON r.rule_id = c.rule_id
                LEFT JOIN aoa_user u ON u.user_id = c.approve_by
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (period != null && !period.isBlank()) {
            sql.append(" AND c.calc_period = ?");
            args.add(period);
        }
        if (projectId != null) {
            sql.append(" AND c.project_id = ?");
            args.add(projectId);
        }
        sql.append(" ORDER BY c.calc_period DESC, c.pool_id DESC");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            r.put("statusText", statusText(str(r.get("status"))));
            BigDecimal poolAmount = nz(dec(r.get("pool_amount")));
            BigDecimal paid = nz(dec(r.get("paid_amount")));
            r.put("unpaidAmount", poolAmount.subtract(paid).max(BigDecimal.ZERO));
        }
        return rows;
    }

    private String statusText(String status) {
        if (status == null) return "-";
        return switch (status) {
            case "CALC" -> "待提交";
            case "APPROVING" -> "审批中";
            case "APPROVED" -> "已批准";
            case "PAID" -> "已发放";
            case "CANCELLED" -> "已作废";
            default -> status;
        };
    }

    /**
     * 计提：算毛利 → 命中阶梯 → 算池金额 → 按回款率算出可释放 → 生成个人分配。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> calc(Long userId, Long projectId, String period, Long ruleId) {
        if (projectId == null) throw new BusinessException("请选择项目");
        scope.requireOperable(userId, projectId);
        /* 项目已决算冻结后不能再计提：决算里的提成终版按当时数据锁定，事后重算就变成两套账 */
        settlementGuard.assertOpen(projectId);
        if (period == null || period.isBlank()) period = YearMonth.from(LocalDate.now()).toString();

        Map<String, Object> project;
        try {
            project = jdbcTemplate.queryForMap("""
                    SELECT p.project_id, p.project_name, p.manager_user_id, p.product_owner_id,
                           IFNULL(p.contract_amount, 0) + IFNULL(p.change_amount, 0) AS revenue,
                           IFNULL((SELECT SUM(l.amount) FROM rdm_cost_ledger l
                                   WHERE l.project_id = p.project_id AND l.status = 'NORMAL'), 0) AS actual_cost
                    FROM rdm_project p WHERE p.project_id = ?
                    """, projectId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("项目不存在：" + projectId);
        }

        Map<String, Object> rule = loadRule(ruleId);
        Long actualRuleId = lng(rule.get("rule_id"));

        BigDecimal revenue = nz(dec(project.get("revenue")));
        BigDecimal actualCost = nz(dec(project.get("actual_cost")));
        BigDecimal base = revenue.subtract(actualCost);

        Map<String, Object> release = parseMap(str(rule.get("release_json")));
        BigDecimal warranty = release.get("warranty") == null ? BigDecimal.ZERO : nz(dec(release.get("warranty")));
        Map<String, Object> roleWeight = parseMap(str(rule.get("role_weight_json")));

        BigDecimal tierRate = BigDecimal.ZERO;
        BigDecimal poolAmount = BigDecimal.ZERO;
        boolean negative = base.compareTo(BigDecimal.ZERO) <= 0;
        if (!negative) {
            tierRate = tierRate(str(rule.get("tiers_json")), base);
            poolAmount = base.multiply(tierRate).setScale(2, RoundingMode.HALF_UP);
        }

        /*
         * 回款率决定这笔钱现在能发多少：账面赚了但钱没到，就不能发。
         * 口径取应收核销额而不是资金流水——流水里没冲应收的钱只是预收，
         * 客户随时可能要求退回，不能拿来当"已回款"发提成。
         */
        BigDecimal received = nz(jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(received_amount),0) FROM rdm_receivable WHERE project_id = ? AND status <> 'CANCELLED'",
                BigDecimal.class, projectId));
        /* 还没建应收的老项目退回按资金流水算，避免提成直接归零 */
        if (received.compareTo(BigDecimal.ZERO) == 0) {
            received = nz(jdbcTemplate.queryForObject(
                    "SELECT IFNULL(SUM(amount),0) FROM rdm_fund WHERE project_id = ? AND direction = 'IN' AND status = 'RECEIVED'",
                    BigDecimal.class, projectId));
        }
        BigDecimal receivableRatio = revenue.compareTo(BigDecimal.ZERO) > 0
                ? received.divide(revenue, 4, RoundingMode.HALF_UP).min(BigDecimal.ONE)
                : BigDecimal.ZERO;
        BigDecimal released = poolAmount.multiply(receivableRatio)
                .multiply(BigDecimal.ONE.subtract(warranty)).setScale(2, RoundingMode.HALF_UP);

        Map<String, Object> exist = findPool(projectId, period);
        if (exist != null) {
            String status = str(exist.get("status"));
            if ("APPROVING".equals(status) || "PAID".equals(status)) {
                throw new BusinessException("该期间提成已" + statusText(status) + "，不能重算");
            }
        }

        jdbcTemplate.update("""
                INSERT INTO rdm_commission_pool
                  (project_id, rule_id, calc_period, revenue, actual_cost, base_amount, tier_rate,
                   pool_amount, receivable_ratio, released_amount, negative_flag, status, version, remark, create_by)
                VALUES (?,?,?,?,?,?,?,?,?,?,?, 'CALC', 1, ?, ?)
                ON DUPLICATE KEY UPDATE
                  rule_id = VALUES(rule_id), revenue = VALUES(revenue), actual_cost = VALUES(actual_cost),
                  base_amount = VALUES(base_amount), tier_rate = VALUES(tier_rate),
                  pool_amount = VALUES(pool_amount), receivable_ratio = VALUES(receivable_ratio),
                  released_amount = VALUES(released_amount), negative_flag = VALUES(negative_flag),
                  status = 'CALC', version = version + 1, remark = VALUES(remark)
                """,
                projectId, actualRuleId, period, revenue, actualCost, base, tierRate,
                poolAmount, receivableRatio, released, negative ? 1 : 0,
                negative ? "毛利为负，提成池置 0" : null, userId);

        Long poolId = lng(jdbcTemplate.queryForObject(
                "SELECT pool_id FROM rdm_commission_pool WHERE project_id = ? AND calc_period = ?",
                Long.class, projectId, period));

        /* 重算只清理未发放的分配，已发的钱不能动 */
        jdbcTemplate.update("DELETE FROM rdm_commission_alloc WHERE pool_id = ? AND status = 'PENDING'", poolId);

        List<Map<String, Object>> allocs = buildAllocations(poolId, project, poolAmount, receivableRatio,
                warranty, roleWeight, rule);
        for (Map<String, Object> a : allocs) {
            Long allocUserId = lng(a.get("userId"));
            /* user_id=0 是"成员池未分配"的提示行，只回给前端看，不落库 */
            if (allocUserId == null || allocUserId <= 0) continue;
            jdbcTemplate.update("""
                    INSERT INTO rdm_commission_alloc
                      (pool_id, user_id, user_name, role_type, weight, base_hours, amount, released_amount, status, remark)
                    VALUES (?,?,?,?,?,?,?,?, 'PENDING', ?)
                    ON DUPLICATE KEY UPDATE
                      role_type = VALUES(role_type), weight = VALUES(weight), base_hours = VALUES(base_hours),
                      amount = VALUES(amount), released_amount = VALUES(released_amount), remark = VALUES(remark),
                      /* 作废后重算：REVERSED 恢复为 PENDING；已发放的（PAID）不动 */
                      status = IF(status = 'PAID', status, 'PENDING')
                    """,
                    poolId, allocUserId, str(a.get("userName")), str(a.get("roleType")),
                    a.get("weight"), a.get("baseHours"), a.get("amount"), a.get("releasedAmount"),
                    str(a.get("remark")));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("poolId", poolId);
        result.put("period", period);
        result.put("revenue", revenue);
        result.put("actualCost", actualCost);
        result.put("baseAmount", base);
        result.put("tierRate", tierRate);
        result.put("poolAmount", poolAmount);
        result.put("receivableRatio", receivableRatio);
        result.put("releasedAmount", released);
        result.put("negative", negative);
        result.put("allocationCount", allocs.size());
        result.put("allocations", allocs);
        return result;
    }

    private Map<String, Object> loadRule(Long ruleId) {
        try {
            if (ruleId != null) {
                return jdbcTemplate.queryForMap("SELECT * FROM rdm_commission_rule WHERE rule_id = ?", ruleId);
            }
            return jdbcTemplate.queryForMap(
                    "SELECT * FROM rdm_commission_rule WHERE status = 1 ORDER BY rule_id DESC LIMIT 1");
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("没有可用的提成规则，请先在提成规则中配置一条");
        }
    }

    private Map<String, Object> findPool(Long projectId, String period) {
        try {
            return jdbcTemplate.queryForMap(
                    "SELECT * FROM rdm_commission_pool WHERE project_id = ? AND calc_period = ?",
                    projectId, period);
        } catch (EmptyResultDataAccessException e) {
            return null;
        }
    }

    private BigDecimal tierRate(String tiersJson, BigDecimal base) {
        List<Map<String, Object>> tiers = parseList(tiersJson);
        for (Map<String, Object> t : tiers) {
            Object lte = t.get("lte");
            BigDecimal rate = nz(dec(t.get("rate")));
            if (lte == null) return rate;
            if (base.compareTo(nz(dec(lte))) <= 0) return rate;
        }
        return BigDecimal.ZERO;
    }

    /**
     * 分配：PM 与产品按固定权重，成员池按工时占比。
     * 成员有参与门槛（绝对工时与占比取大），成员池内单人不超过上限。
     */
    private List<Map<String, Object>> buildAllocations(Long poolId, Map<String, Object> project,
                                                       BigDecimal poolAmount, BigDecimal receivableRatio,
                                                       BigDecimal warranty, Map<String, Object> roleWeight,
                                                       Map<String, Object> rule) {
        List<Map<String, Object>> list = new ArrayList<>();
        if (poolAmount.compareTo(BigDecimal.ZERO) <= 0) return list;

        BigDecimal releaseFactor = receivableRatio.multiply(BigDecimal.ONE.subtract(warranty));
        BigDecimal pmWeight = nz(dec(roleWeight.get("PM")));
        BigDecimal productWeight = nz(dec(roleWeight.get("PRODUCT")));
        BigDecimal memberWeight = nz(dec(roleWeight.get("MEMBER")));

        Long pmId = lng(project.get("manager_user_id"));
        Long productId = lng(project.get("product_owner_id"));

        /*
         * 一个人同时挂着项目经理和产品负责人时，角色份额不能吃两份——
         * 保留权重高的 PM 份，产品那份并入成员池按工时重新分。
         * 不处理的话，张宏这种"PM 兼产品"的项目里，一个人拿走 60%，
         * 比整个成员池还多，single_cap 形同虚设。
         */
        if (pmId != null && pmId.equals(productId)) productId = null;

        BigDecimal pmAmount = poolAmount.multiply(pmWeight).setScale(2, RoundingMode.HALF_UP);
        if (pmId != null && pmAmount.compareTo(BigDecimal.ZERO) > 0) {
            list.add(allocRow(pmId, pmWeight, BigDecimal.ZERO, pmAmount, releaseFactor, "PM", "项目经理"));
        }

        BigDecimal productAmount = poolAmount.multiply(productWeight).setScale(2, RoundingMode.HALF_UP);
        if (productId != null && productAmount.compareTo(BigDecimal.ZERO) > 0) {
            list.add(allocRow(productId, productWeight, BigDecimal.ZERO, productAmount, releaseFactor, "PRODUCT", "产品负责人"));
        }

        /* 没有产品负责人时，产品那份并入成员池，而不是留在池里没人拿 */
        BigDecimal memberPool = poolAmount.multiply(memberWeight);
        if (productId == null) memberPool = memberPool.add(productAmount);
        if (memberWeight.compareTo(BigDecimal.ZERO) <= 0 && productId != null) return list;
        if (memberPool.compareTo(BigDecimal.ZERO) <= 0) return list;

        List<Map<String, Object>> hours = jdbcTemplate.queryForList("""
                SELECT w.user_id, u.user_realname, SUM(w.hours) AS hours
                FROM rdm_worklog w JOIN aoa_user u ON u.user_id = w.user_id
                WHERE w.project_id = ? GROUP BY w.user_id, u.user_realname
                HAVING SUM(w.hours) > 0
                """, project.get("project_id"));
        if (hours.isEmpty()) {
            /* 没有工时就没有分配依据，成员池保留在池内，由管理者人工决定 */
            Map<String, Object> note = allocRow(0L, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    releaseFactor, "MEMBER", "无工时，成员池未分配");
            note.put("userName", "（成员池未分配）");
            note.put("remark", "该项目无工时记录，成员提成 " + memberPool.setScale(2, RoundingMode.HALF_UP) + " 元未分配");
            list.add(note);
            return list;
        }

        BigDecimal totalHours = BigDecimal.ZERO;
        for (Map<String, Object> h : hours) totalHours = totalHours.add(nz(dec(h.get("hours"))));

        BigDecimal minHours = dec(rule.get("min_hours"));
        BigDecimal minRatio = dec(rule.get("min_hours_ratio"));
        BigDecimal threshold = minHours == null ? new BigDecimal("4") : minHours;
        if (minRatio != null) {
            BigDecimal byRatio = totalHours.multiply(minRatio);
            if (byRatio.compareTo(threshold) > 0) threshold = byRatio;
        }

        List<Map<String, Object>> eligible = new ArrayList<>();
        BigDecimal eligibleHours = BigDecimal.ZERO;
        for (Map<String, Object> h : hours) {
            BigDecimal hh = nz(dec(h.get("hours")));
            if (hh.compareTo(threshold) >= 0) {
                eligible.add(h);
                eligibleHours = eligibleHours.add(hh);
            }
        }
        /* 门槛把所有人都挡住了（小项目常见）：退化为全部有工时的人参与，避免钱分不出去 */
        if (eligible.isEmpty()) {
            eligible = hours;
            eligibleHours = totalHours;
        }
        if (eligibleHours.compareTo(BigDecimal.ZERO) <= 0) return list;

        BigDecimal singleCap = dec(rule.get("single_cap"));
        BigDecimal cap = singleCap == null ? BigDecimal.ONE : singleCap;

        int n = eligible.size();
        /*
         * 单人上限动态放宽。固定 30% 在人少的项目里必然分不完——
         * 2 个人最多分掉 60%，剩下 40% 只能挂"未分配"等人处理。
         * 上限抬到 max(cap, 1/人数)：1/人数是"保证分得完"的最小上限。
         * 代价是人少时工时差异会被上限抹平（2 人最终各拿一半），
         * 换来小项目的钱不滞留；4 人及以上维持规则里的 30% 不变。
         */
        BigDecimal evenShare = memberPool.divide(BigDecimal.valueOf(n), 2, RoundingMode.HALF_UP);
        BigDecimal capAmount = memberPool.multiply(cap).setScale(2, RoundingMode.HALF_UP);
        BigDecimal maxPerPerson = capAmount.max(evenShare);

        BigDecimal[] amounts = new BigDecimal[n];
        for (int i = 0; i < n; i++) {
            BigDecimal hh = nz(dec(eligible.get(i).get("hours")));
            amounts[i] = memberPool.multiply(hh).divide(eligibleHours, 2, RoundingMode.HALF_UP);
        }

        /*
         * 触顶回流：超过单人上限的部分不能简单塞给最后一个人（那会让工时最少的人拿最多），
         * 要按"还没触顶的人"的工时再分，迭代几轮自然收敛。
         */
        for (int round = 0; round < 3; round++) {
            BigDecimal overflow = BigDecimal.ZERO;
            BigDecimal remainHours = BigDecimal.ZERO;
            for (int i = 0; i < n; i++) {
                if (amounts[i].compareTo(maxPerPerson) > 0) {
                    overflow = overflow.add(amounts[i].subtract(maxPerPerson));
                    amounts[i] = maxPerPerson;
                } else {
                    remainHours = remainHours.add(nz(dec(eligible.get(i).get("hours"))));
                }
            }
            if (overflow.compareTo(BigDecimal.ZERO) <= 0 || remainHours.compareTo(BigDecimal.ZERO) <= 0) break;
            for (int i = 0; i < n; i++) {
                if (amounts[i].compareTo(maxPerPerson) < 0) {
                    BigDecimal hh = nz(dec(eligible.get(i).get("hours")));
                    amounts[i] = amounts[i].add(
                            overflow.multiply(hh).divide(remainHours, 2, RoundingMode.HALF_UP));
                }
            }
        }

        /* 分位四舍五入的尾差，补额度最大且未触顶的那个人，保证成员池分完 */
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal a : amounts) sum = sum.add(a);
        BigDecimal diff = memberPool.setScale(2, RoundingMode.HALF_UP).subtract(sum);
        if (diff.compareTo(BigDecimal.ZERO) != 0) {
            int idx = -1;
            BigDecimal max = null;
            for (int i = 0; i < n; i++) {
                if (amounts[i].compareTo(maxPerPerson) >= 0) continue;
                if (max == null || amounts[i].compareTo(max) > 0) {
                    max = amounts[i];
                    idx = i;
                }
            }
            if (idx >= 0) {
                amounts[idx] = amounts[idx].add(diff);
            } else if (diff.abs().compareTo(new BigDecimal("0.01")) > 0) {
                /*
                 * 动态放宽后这里理论上只剩一种情况：工时极度集中在少数人手里，
                 * 回流几轮仍然全员触顶。这部分钱不能无声蒸发——生成 userId=0
                 * 的提示行回显给前端，钱留在池内由管理者人工决定，
                 * 和"无工时未分配"同一个处理模式。
                 */
                Map<String, Object> note = allocRow(0L, BigDecimal.ZERO, BigDecimal.ZERO,
                        diff.max(BigDecimal.ZERO), releaseFactor, "MEMBER", "成员池触顶未分配");
                note.put("userName", "（成员池未分配）");
                note.put("remark", "工时高度集中，按单人上限分不完，剩余 "
                        + diff.setScale(2, RoundingMode.HALF_UP) + " 元留池待人工分配");
                list.add(note);
            }
        }

        for (int i = 0; i < n; i++) {
            Map<String, Object> h = eligible.get(i);
            BigDecimal hh = nz(dec(h.get("hours")));
            BigDecimal amount = amounts[i];
            BigDecimal weight = poolAmount.compareTo(BigDecimal.ZERO) > 0
                    ? amount.divide(poolAmount, 4, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            Map<String, Object> row = allocRow(lng(h.get("user_id")), weight, hh, amount, releaseFactor,
                    "MEMBER", "项目成员");
            row.put("userName", str(h.get("user_realname")));
            list.add(row);
        }
        return list;
    }

    private Map<String, Object> allocRow(Long userId, BigDecimal weight, BigDecimal baseHours,
                                         BigDecimal amount, BigDecimal releaseFactor,
                                         String roleType, String roleLabel) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("userId", userId);
        row.put("userName", null);
        row.put("roleType", roleType);
        row.put("roleLabel", roleLabel);
        row.put("weight", weight);
        row.put("baseHours", baseHours);
        row.put("amount", amount);
        row.put("releasedAmount", amount.multiply(releaseFactor).setScale(2, RoundingMode.HALF_UP));
        row.put("remark", null);
        return row;
    }

    /* ==================== 审批与发放 ==================== */

    public List<Map<String, Object>> allocations(Long poolId) {
        return jdbcTemplate.queryForList("""
                SELECT a.alloc_id, a.pool_id, a.user_id, a.user_name, a.role_type, a.weight, a.base_hours,
                       a.amount, a.released_amount, a.pay_period, a.payslip_id, a.payslip_item_id,
                       a.status, a.remark,
                       u.user_realname AS real_name, d.dept_name
                FROM rdm_commission_alloc a
                LEFT JOIN aoa_user u ON u.user_id = a.user_id
                LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id
                WHERE a.pool_id = ? ORDER BY a.amount DESC
                """, poolId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void submit(Long userId, Long poolId) {
        Map<String, Object> pool = requirePool(poolId);
        if (!"CALC".equals(str(pool.get("status")))) throw new BusinessException("只有待提交状态可以提交审批");
        if ("1".equals(String.valueOf(pool.get("negative_flag")))) {
            throw new BusinessException("负毛利项目不产生提成，无需提交");
        }
        jdbcTemplate.update("UPDATE rdm_commission_pool SET status = 'APPROVING' WHERE pool_id = ?", poolId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void approve(Long userId, Long poolId) {
        Map<String, Object> pool = requirePool(poolId);
        String status = str(pool.get("status"));
        if (!"APPROVING".equals(status) && !"CALC".equals(status)) {
            throw new BusinessException("当前状态（" + statusText(status) + "）不能审批");
        }
        jdbcTemplate.update("""
                UPDATE rdm_commission_pool SET status = 'APPROVED', approve_by = ?, approve_time = NOW()
                WHERE pool_id = ?
                """, userId, poolId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long userId, Long poolId) {
        Map<String, Object> pool = requirePool(poolId);
        if ("PAID".equals(str(pool.get("status")))) throw new BusinessException("已发放的提成不能作废，需走红冲");
        jdbcTemplate.update("UPDATE rdm_commission_pool SET status = 'CANCELLED' WHERE pool_id = ?", poolId);
        jdbcTemplate.update("UPDATE rdm_commission_alloc SET status = 'REVERSED' WHERE pool_id = ? AND status = 'PENDING'", poolId);
    }

    /**
     * 发放：把每人的可发金额推进工资条。
     *
     * <p>逐人独立处理，一个人失败不影响其他人；失败的汇总返回，便于重试。
     * 重试安全——工资项幂等键保证不会重复发钱。</p>
     */
    public Map<String, Object> payout(Long userId, Long poolId, String payPeriod) {
        Map<String, Object> pool = requirePool(poolId);
        String status = str(pool.get("status"));
        if (!"APPROVED".equals(status)) {
            throw new BusinessException("提成池尚未审批通过（当前：" + statusText(status) + "），不能发放");
        }
        String period = payPeriod;
        if (period == null || period.isBlank()) period = YearMonth.from(LocalDate.now()).toString();
        int year = Integer.parseInt(period.substring(0, 4));
        int month = Integer.parseInt(period.substring(5, 7));

        Long projectId = lng(pool.get("project_id"));
        String projectName = jdbcTemplate.queryForObject(
                "SELECT project_name FROM rdm_project WHERE project_id = ?", String.class, projectId);

        List<Map<String, Object>> allocs = jdbcTemplate.queryForList(
                "SELECT * FROM rdm_commission_alloc WHERE pool_id = ? AND status = 'PENDING'", poolId);
        /*
         * 没有可发的明细时必须直接拒绝，不能继续往下走——
         * 循环后会把 released_amount 覆盖成 paidTotal（此时是 0）、
         * 并因 remaining=0 把池置成 PAID：一分钱没发，账面却显示发完了。
         * 空明细的典型成因：池被作废过（分配已 REVERSED）还没重算就点了发放。
         */
        if (allocs.isEmpty()) {
            throw new BusinessException("没有可发放的分配明细：请先重新计提该项目的提成池");
        }

        List<Map<String, Object>> success = new ArrayList<>();
        List<Map<String, Object>> failed = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        BigDecimal paidTotal = BigDecimal.ZERO;

        for (Map<String, Object> a : allocs) {
            Long allocId = lng(a.get("alloc_id"));
            Long uid = lng(a.get("user_id"));
            BigDecimal amount = nz(dec(a.get("released_amount")));
            if (uid == null || uid <= 0) {
                skipped.add(Map.of("allocId", allocId, "reason", "无对应成员（成员池未分配）"));
                continue;
            }
            if (amount.compareTo(BigDecimal.ZERO) <= 0) {
                jdbcTemplate.update("UPDATE rdm_commission_alloc SET status = 'WAIVED', pay_period = ? WHERE alloc_id = ?",
                        period, allocId);
                skipped.add(Map.of("allocId", allocId, "reason", "可发金额为 0（回款不足或质保留存）"));
                continue;
            }
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("userId", uid);
            params.put("year", year);
            params.put("month", month);
            params.put("amount", amount);
            params.put("itemName", "项目提成-" + projectName);
            params.put("remark", "项目 " + projectName + " 提成，可发比例为池金额的 "
                    + pct(nz(dec(pool.get("receivable_ratio")))) + "（已扣质保留存）");
            params.put("bizKey", "COMMISSION:" + allocId);
            params.put("sourceId", allocId);
            try {
                R<Map<String, Object>> resp = payslipClient.appendCommissionItem(params, internalToken);
                if (resp == null || resp.getCode() == null || resp.getCode() != 200) {
                    failed.add(Map.of("allocId", allocId, "userId", uid,
                            "reason", resp == null ? "薪资服务无响应" : String.valueOf(resp.getMsg())));
                    continue;
                }
                Map<String, Object> data = resp.getData();
                boolean duplicated = data != null && Boolean.TRUE.equals(data.get("duplicated"));
                Long payslipId = data == null ? null : lng(data.get("payslipId"));
                Long itemId = data == null ? null : lng(data.get("itemId"));
                jdbcTemplate.update("""
                        UPDATE rdm_commission_alloc
                        SET status = 'PAID', pay_period = ?, payslip_id = ?, payslip_item_id = ?
                        WHERE alloc_id = ?
                        """, period, payslipId, itemId, allocId);
                paidTotal = paidTotal.add(amount);
                Map<String, Object> okRow = new LinkedHashMap<>();
                okRow.put("allocId", allocId);
                okRow.put("userId", uid);
                okRow.put("amount", amount);
                okRow.put("duplicated", duplicated);
                success.add(okRow);
            } catch (Exception e) {
                log.warn("提成发放失败，allocId={}，原因：{}", allocId, e.getMessage());
                failed.add(Map.of("allocId", allocId, "userId", uid, "reason", String.valueOf(e.getMessage())));
            }
        }

        jdbcTemplate.update("UPDATE rdm_commission_pool SET released_amount = ? WHERE pool_id = ?", paidTotal, poolId);
        Long remaining = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_commission_alloc WHERE pool_id = ? AND status = 'PENDING'", Long.class, poolId);
        if (remaining != null && remaining == 0 && failed.isEmpty()) {
            jdbcTemplate.update("UPDATE rdm_commission_pool SET status = 'PAID' WHERE pool_id = ?", poolId);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("poolId", poolId);
        result.put("payPeriod", period);
        result.put("paidTotal", paidTotal);
        result.put("successCount", success.size());
        result.put("failedCount", failed.size());
        result.put("skippedCount", skipped.size());
        result.put("success", success);
        result.put("failed", failed);
        result.put("skipped", skipped);
        return result;
    }

    private Map<String, Object> requirePool(Long poolId) {
        try {
            return jdbcTemplate.queryForMap("SELECT * FROM rdm_commission_pool WHERE pool_id = ?", poolId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("提成池不存在：" + poolId);
        }
    }

    /* ==================== 员工自助与看板 ==================== */

    /** 员工只能看自己的提成，接口层按 userId 强过滤，不依赖前端 */
    public List<Map<String, Object>> my(Long userId, String period) {
        StringBuilder sql = new StringBuilder("""
                SELECT a.alloc_id, a.pool_id, a.role_type, a.weight, a.base_hours, a.amount,
                       a.released_amount, a.pay_period, a.status, a.remark,
                       c.calc_period, c.status AS pool_status, c.receivable_ratio,
                       p.project_id, p.project_name, p.project_code
                FROM rdm_commission_alloc a
                JOIN rdm_commission_pool c ON c.pool_id = a.pool_id
                LEFT JOIN rdm_project p ON p.project_id = c.project_id
                WHERE a.user_id = ?
                """);
        List<Object> args = new ArrayList<>();
        args.add(userId);
        if (period != null && !period.isBlank()) {
            sql.append(" AND c.calc_period = ?");
            args.add(period);
        }
        sql.append(" ORDER BY c.calc_period DESC, a.alloc_id DESC");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            r.put("roleLabel", switch (String.valueOf(r.get("role_type"))) {
                case "PM" -> "项目经理";
                case "PRODUCT" -> "产品负责人";
                default -> "项目成员";
            });
            r.put("statusText", switch (String.valueOf(r.get("status"))) {
                case "PAID" -> "已发放";
                case "WAIVED" -> "暂不发放";
                case "REVERSED" -> "已作废";
                default -> "待发放";
            });
        }
        return rows;
    }

    /** 管理看板：提成总额、待发、已发、负毛利项目数 */
    public Map<String, Object> dashboard() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("poolCount", jdbcTemplate.queryForObject("SELECT COUNT(*) FROM rdm_commission_pool", Long.class));
        data.put("poolTotal", jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(pool_amount),0) FROM rdm_commission_pool WHERE status <> 'CANCELLED'", BigDecimal.class));
        data.put("approvedTotal", jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(pool_amount),0) FROM rdm_commission_pool WHERE status IN ('APPROVED','PAID')", BigDecimal.class));
        data.put("paidTotal", jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(released_amount),0) FROM rdm_commission_pool WHERE status = 'PAID'", BigDecimal.class));
        data.put("pendingCount", jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_commission_pool WHERE status IN ('CALC','APPROVING')", Long.class));
        data.put("negativeCount", jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_commission_pool WHERE negative_flag = 1", Long.class));
        data.put("memberCount", jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT user_id) FROM rdm_commission_alloc WHERE status = 'PAID'", Long.class));
        return data;
    }

    /* ==================== 工具 ==================== */

    private List<Map<String, Object>> parseList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return JSON.readValue(json, List.class);
        } catch (Exception e) {
            log.warn("解析 JSON 数组失败：{}", json);
            return List.of();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return JSON.readValue(json, Map.class);
        } catch (Exception e) {
            log.warn("解析 JSON 对象失败：{}", json);
            return Map.of();
        }
    }

    private static Map<String, Object> castMap(Map<?, ?> m) {
        Map<String, Object> r = new LinkedHashMap<>();
        m.forEach((k, v) -> r.put(String.valueOf(k), v));
        return r;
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
        try {
            return LocalDate.parse(String.valueOf(v).trim().substring(0, 10));
        } catch (Exception e) {
            return null;
        }
    }
}
