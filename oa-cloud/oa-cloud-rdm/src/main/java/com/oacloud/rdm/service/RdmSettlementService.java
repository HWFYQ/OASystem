package com.oacloud.rdm.service;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 项目结项决算。
 *
 * <p>结项不是改个状态就完事。这个服务做三件事：</p>
 * <ol>
 *   <li><b>结项前体检</b>：变更没批完、分包没付清、回款没核销、成本超预算，
 *       这些都会让最终毛利变成假数，必须让编制人先看见。</li>
 *   <li><b>把账拍成快照</b>：终版收入 / 人工·分包·其他三块成本 / 毛利 /
 *       应收应付余额 / 质保金 / 提成终版，一次算定。</li>
 *   <li><b>批准即冻结</b>：项目状态置 CLOSED，往后任何成本、应收、付款写入都会被闸门拦下。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmSettlementService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final ObjectMapper objectMapper;

    /* ==================== 查询 ==================== */

    public List<Map<String, Object>> list(Long projectId, String status) {
        StringBuilder sql = new StringBuilder("""
                SELECT s.*, p.project_name, p.project_code, p.status AS project_status,
                       p.manager_user_id
                FROM rdm_project_settlement s
                LEFT JOIN rdm_project p ON p.project_id = s.project_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) { sql.append(" AND s.project_id = ?"); args.add(projectId); }
        if (status != null && !status.isBlank()) { sql.append(" AND s.status = ?"); args.add(status); }
        sql.append(" ORDER BY s.create_time DESC, s.settlement_id DESC");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            r.put("statusText", statusText(str(r.get("status"))));
            r.put("riskLevel", switch (str(r.get("status"))) {
                case "APPROVED" -> "pass";
                case "APPROVING" -> "warn";
                case "REJECTED" -> "block";
                default -> "todo";
            });
        }
        return rows;
    }

    public Map<String, Object> detail(Long settlementId) {
        Map<String, Object> row;
        try {
            row = jdbcTemplate.queryForMap("""
                    SELECT s.*, p.project_name, p.project_code, p.status AS project_status
                    FROM rdm_project_settlement s
                    LEFT JOIN rdm_project p ON p.project_id = s.project_id
                    WHERE s.settlement_id = ?
                    """, settlementId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("决算单不存在：" + settlementId);
        }
        row.put("statusText", statusText(str(row.get("status"))));
        row.put("retentions", retentions(lng(row.get("settlement_id"))));
        return row;
    }

    public List<Map<String, Object>> retentions(Long settlementId) {
        return jdbcTemplate.queryForList("""
                SELECT retention_id, project_id, contract_id, settlement_id, direction, partner_name,
                       amount, base_amount, rate, due_date, status, release_date, remark,
                       DATEDIFF(due_date, CURDATE()) AS days_to_due
                FROM rdm_retention
                WHERE (? IS NULL OR settlement_id = ?)
                ORDER BY due_date, retention_id
                """, settlementId, settlementId);
    }

    /* ==================== 结项体检 ==================== */

    /**
     * 结项前检查。分两级：
     * <b>block</b> 是必须先解决的（否则决算数一定是错的），
     * <b>warn</b> 是知情即可的（不影响批准，但编制人要签字认账）。
     */
    public Map<String, Object> precheck(Long projectId) {
        Map<String, Object> project = requireProject(projectId);
        List<Map<String, Object>> checks = new ArrayList<>();

        String status = str(project.get("status"));
        if ("CLOSED".equals(status)) {
            checks.add(check("PROJECT_CLOSED", "项目状态", "block",
                    "项目已是关闭状态，如需重算请先撤销原决算"));
        } else if ("SUSPENDED".equals(status)) {
            /* 挂起是暂停，结项是终止。这两件事必须让人想清楚再点 */
            checks.add(check("PROJECT_SUSPENDED", "项目状态", "warn",
                    "项目处于挂起状态，结项即视为终止执行。若只是暂停，请先恢复项目再继续推进"));
        } else {
            checks.add(check("PROJECT_OPEN", "项目状态", "pass",
                    "当前状态 " + projectStatusText(status) + "，可以结项"));
        }

        Integer approvingChange = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM rdm_contract_change WHERE project_id = ? AND status = 'APPROVING'
                """, Integer.class, projectId);
        if (approvingChange != null && approvingChange > 0) {
            checks.add(check("CHANGE_PENDING", "变更单", "block",
                    "还有 " + approvingChange + " 张变更单在审批中，批准后收入还会变，先处理完再结项"));
        } else {
            checks.add(check("CHANGE_OK", "变更单", "pass", "变更已全部处理完毕"));
        }

        Integer unpaidPayment = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM rdm_payment WHERE project_id = ? AND status IN ('DRAFT','APPROVING','APPROVED')
                """, Integer.class, projectId);
        if (unpaidPayment != null && unpaidPayment > 0) {
            checks.add(check("PAYMENT_PENDING", "分包付款", "block",
                    "还有 " + unpaidPayment + " 张付款单未执行，付款后成本会变，先付完或驳回"));
        } else {
            checks.add(check("PAYMENT_OK", "分包付款", "pass", "分包付款已全部执行"));
        }

        BigDecimal receivableBalance = nz(jdbcTemplate.queryForObject("""
                SELECT IFNULL(SUM(amount - received_amount), 0) FROM rdm_receivable
                WHERE project_id = ? AND status <> 'CANCELLED'
                """, BigDecimal.class, projectId));
        if (receivableBalance.compareTo(BigDecimal.ZERO) > 0) {
            checks.add(check("RECEIVABLE_OPEN", "应收余额", "warn",
                    "仍有 " + receivableBalance + " 元未收回，结项后这笔钱只能走催收，不影响决算数"));
        } else {
            checks.add(check("RECEIVABLE_OK", "应收余额", "pass", "应收已全部收回"));
        }

        BigDecimal unapplied = nz(jdbcTemplate.queryForObject("""
                SELECT IFNULL(SUM(f.amount - IFNULL((SELECT SUM(w.amount) FROM rdm_receipt_writeoff w
                                                     WHERE w.fund_id = f.fund_id), 0)), 0)
                FROM rdm_fund f
                WHERE f.project_id = ? AND f.direction = 'IN' AND f.status = 'RECEIVED'
                """, BigDecimal.class, projectId));
        if (unapplied.compareTo(BigDecimal.ZERO) > 0) {
            checks.add(check("FUND_UNAPPLIED", "回款核销", "warn",
                    "有 " + unapplied + " 元回款未核销到应收，挂在预收上，结项前建议核销掉"));
        } else {
            checks.add(check("FUND_OK", "回款核销", "pass", "回款已全部核销"));
        }

        BigDecimal cost = nz(jdbcTemplate.queryForObject("""
                SELECT IFNULL(SUM(amount),0) FROM rdm_cost_ledger WHERE project_id = ? AND status = 'NORMAL'
                """, BigDecimal.class, projectId));
        BigDecimal budget = nz(dec(project.get("target_cost_total")));
        if (budget.compareTo(BigDecimal.ZERO) > 0 && cost.compareTo(budget) > 0) {
            checks.add(check("COST_OVER", "成本预算", "warn",
                    "实际成本 " + cost + " 已超预算 " + budget + "，超支 " + cost.subtract(budget)
                            + " 元，结项报告需说明原因"));
        } else {
            checks.add(check("COST_OK", "成本预算", "pass", "成本在预算内"));
        }

        Integer pendingPool = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM rdm_commission_pool WHERE project_id = ? AND status IN ('CALC','APPROVING')
                """, Integer.class, projectId);
        if (pendingPool != null && pendingPool > 0) {
            checks.add(check("COMMISSION_PENDING", "提成计提", "block",
                    "有 " + pendingPool + " 个提成池未审批完，先处理，否则终版提成会对不上"));
        } else {
            checks.add(check("COMMISSION_OK", "提成计提", "pass", "提成池无在途单据"));
        }

        Integer approved = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM rdm_project_settlement WHERE project_id = ? AND status = 'APPROVED'
                """, Integer.class, projectId);
        if (approved != null && approved > 0) {
            checks.add(check("SETTLED", "历史决算", "block", "该项目已有生效决算，不能重复结项"));
        }

        long blocks = checks.stream().filter(c -> "block".equals(c.get("level"))).count();
        long warns = checks.stream().filter(c -> "warn".equals(c.get("level"))).count();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("checks", checks);
        data.put("blockCount", blocks);
        data.put("warnCount", warns);
        data.put("canSettle", blocks == 0);
        return data;
    }

    private Map<String, Object> check(String code, String name, String level, String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("name", name);
        m.put("level", level);
        m.put("message", message);
        return m;
    }

    /* ==================== 试算 ==================== */

    /**
     * 决算试算：不改任何数据，只把终版数字算出来。
     * 编制人先看清楚再决定要不要落成决算单。
     */
    public Map<String, Object> preview(Long projectId) {
        Map<String, Object> project = requireProject(projectId);
        BigDecimal contractAmount = nz(dec(project.get("contract_amount")));
        BigDecimal changeAmount = nz(dec(project.get("change_amount")));
        BigDecimal revenue = contractAmount.add(changeAmount);

        Map<String, Object> costSplit = jdbcTemplate.queryForMap("""
                SELECT IFNULL(SUM(CASE WHEN subject_id IN (1,2,3,4) THEN amount ELSE 0 END), 0) AS labor,
                       IFNULL(SUM(CASE WHEN source_type = 'SUBCONTRACT' OR subject_id IN (12,13,14)
                                       THEN amount ELSE 0 END), 0) AS subcontract,
                       IFNULL(SUM(CASE WHEN subject_id NOT IN (1,2,3,4,12,13,14)
                                        AND IFNULL(source_type,'') <> 'SUBCONTRACT' THEN amount ELSE 0 END), 0) AS other
                FROM rdm_cost_ledger WHERE project_id = ? AND status = 'NORMAL'
                """, projectId);
        BigDecimal labor = nz(dec(costSplit.get("labor")));
        BigDecimal subcontractCost = nz(dec(costSplit.get("subcontract")));
        BigDecimal other = nz(dec(costSplit.get("other")));
        BigDecimal cost = labor.add(subcontractCost).add(other);

        Map<String, Object> recv = jdbcTemplate.queryForMap("""
                SELECT IFNULL(SUM(amount), 0) AS total, IFNULL(SUM(received_amount), 0) AS received,
                       IFNULL(SUM(CASE WHEN receivable_type = 'RETENTION' THEN amount - received_amount ELSE 0 END), 0) AS retention
                FROM rdm_receivable WHERE project_id = ? AND status <> 'CANCELLED'
                """, projectId);

        Map<String, Object> payable = jdbcTemplate.queryForMap("""
                SELECT IFNULL(SUM(c.amount), 0) AS total,
                       IFNULL(SUM(c.amount * c.retention_rate), 0) AS retention,
                       IFNULL((SELECT SUM(IFNULL(p.approve_amount, p.apply_amount)) FROM rdm_payment p
                               JOIN rdm_contract c2 ON c2.contract_id = p.contract_id
                               WHERE c2.project_id = ? AND p.status = 'PAID'), 0) AS paid
                FROM rdm_contract c
                WHERE c.project_id = ? AND c.contract_type IN ('SUBCONTRACT','PURCHASE','LEASE')
                """, projectId, projectId);

        BigDecimal gross = revenue.subtract(cost);
        BigDecimal budget = nz(dec(project.get("target_cost_total")));

        /* 提成终版：按最终毛利重算池，再看已经发出去多少 */
        BigDecimal commissionFinal = estimateCommission(gross);
        BigDecimal commissionPaid = nz(jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(released_amount),0) FROM rdm_commission_pool WHERE project_id = ?",
                BigDecimal.class, projectId));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("projectId", projectId);
        data.put("projectName", project.get("project_name"));
        data.put("projectCode", project.get("project_code"));
        data.put("projectStatus", project.get("status"));
        data.put("revenueContract", contractAmount);
        data.put("revenueChange", changeAmount);
        data.put("revenueFinal", revenue);
        data.put("costLabor", labor);
        data.put("costSubcontract", subcontractCost);
        data.put("costOther", other);
        data.put("costFinal", cost);
        data.put("budgetCost", budget);
        data.put("costVariance", cost.subtract(budget));
        data.put("grossProfit", gross);
        data.put("grossRate", revenue.compareTo(BigDecimal.ZERO) > 0
                ? gross.divide(revenue, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
        data.put("receivableTotal", nz(dec(recv.get("total"))));
        data.put("receivedTotal", nz(dec(recv.get("received"))));
        data.put("receivableBalance", nz(dec(recv.get("total"))).subtract(nz(dec(recv.get("received")))));
        data.put("payableTotal", nz(dec(payable.get("total"))));
        data.put("paidTotal", nz(dec(payable.get("paid"))));
        data.put("payableBalance", nz(dec(payable.get("total"))).subtract(nz(dec(payable.get("paid")))));
        data.put("retentionReceivable", nz(dec(recv.get("retention"))));
        data.put("retentionPayable", nz(dec(payable.get("retention"))));
        data.put("commissionFinal", commissionFinal);
        data.put("commissionPaid", commissionPaid);
        data.put("commissionDiff", commissionFinal.subtract(commissionPaid));
        data.put("retentionPlan", retentionPlan(projectId,
                nz(dec(recv.get("retention"))), nz(dec(payable.get("retention")))));
        return data;
    }

    /** 阶梯预估，与提成模块保持同一口径（500k/200k 两档） */
    private BigDecimal estimateCommission(BigDecimal gross) {
        if (gross.compareTo(BigDecimal.ZERO) <= 0) return BigDecimal.ZERO;
        BigDecimal rate = gross.compareTo(new BigDecimal("500000")) > 0 ? new BigDecimal("0.10")
                : gross.compareTo(new BigDecimal("200000")) > 0 ? new BigDecimal("0.08")
                : new BigDecimal("0.05");
        return gross.multiply(rate).setScale(2, RoundingMode.HALF_UP);
    }

    /** 质保金清单预览：批准后会按这个清单落台账 */
    private List<Map<String, Object>> retentionPlan(Long projectId, BigDecimal recvRetention, BigDecimal payRetention) {
        List<Map<String, Object>> plan = new ArrayList<>();
        List<Map<String, Object>> recvRows = jdbcTemplate.queryForList("""
                SELECT receivable_code AS source, due_date, amount - received_amount AS amount
                FROM rdm_receivable
                WHERE project_id = ? AND receivable_type = 'RETENTION' AND status <> 'CANCELLED'
                  AND amount - received_amount > 0
                """, projectId);
        for (Map<String, Object> r : recvRows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("direction", "RECEIVE");
            m.put("directionText", "应收质保");
            m.put("source", r.get("source"));
            m.put("amount", r.get("amount"));
            m.put("dueDate", r.get("due_date"));
            plan.add(m);
        }
        if (plan.isEmpty() && recvRetention.compareTo(BigDecimal.ZERO) > 0) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("direction", "RECEIVE");
            m.put("directionText", "应收质保");
            m.put("source", "按合同质保条款");
            m.put("amount", recvRetention);
            m.put("dueDate", null);
            plan.add(m);
        }
        List<Map<String, Object>> payRows = jdbcTemplate.queryForList("""
                SELECT contract_code AS source, end_date, amount * retention_rate AS amount
                FROM rdm_contract
                WHERE project_id = ? AND contract_type IN ('SUBCONTRACT','PURCHASE','LEASE')
                  AND retention_rate > 0
                """, projectId);
        for (Map<String, Object> r : payRows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("direction", "PAY");
            m.put("directionText", "应付质保");
            m.put("source", r.get("source"));
            m.put("amount", r.get("amount"));
            m.put("dueDate", r.get("end_date"));
            plan.add(m);
        }
        if (plan.isEmpty() && payRetention.compareTo(BigDecimal.ZERO) > 0) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("direction", "PAY");
            m.put("directionText", "应付质保");
            m.put("source", "按分包合同质保条款");
            m.put("amount", payRetention);
            m.put("dueDate", null);
            plan.add(m);
        }
        return plan;
    }

    /* ==================== 编制 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public Long create(Long userId, Long projectId, String remark) {
        scope.requireOperable(userId, projectId);
        if (!Boolean.TRUE.equals(precheck(projectId).get("canSettle"))) {
            throw new BusinessException("结项检查未通过，请先处理阻断项");
        }
        Map<String, Object> p = preview(projectId);

        String code = "JS" + LocalDate.now().getYear()
                + String.format("%03d", nextSeq(LocalDate.now().getYear()));
        jdbcTemplate.update("""
                INSERT INTO rdm_project_settlement
                  (settlement_code, project_id, revenue_contract, revenue_change, revenue_final,
                   cost_labor, cost_subcontract, cost_other, cost_final, budget_cost, cost_variance,
                   gross_profit, gross_rate, receivable_total, received_total, receivable_balance,
                   payable_total, paid_total, payable_balance, retention_receivable, retention_payable,
                   commission_final, commission_paid, commission_diff, status, remark, settle_by, settle_time)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'DRAFT',?,?,NOW())
                """,
                code, projectId,
                p.get("revenueContract"), p.get("revenueChange"), p.get("revenueFinal"),
                p.get("costLabor"), p.get("costSubcontract"), p.get("costOther"), p.get("costFinal"),
                p.get("budgetCost"), p.get("costVariance"),
                p.get("grossProfit"), p.get("grossRate"),
                p.get("receivableTotal"), p.get("receivedTotal"), p.get("receivableBalance"),
                p.get("payableTotal"), p.get("paidTotal"), p.get("payableBalance"),
                p.get("retentionReceivable"), p.get("retentionPayable"),
                p.get("commissionFinal"), p.get("commissionPaid"), p.get("commissionDiff"),
                remark, userId);
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    /** 重算草稿：提交前数据变了，允许刷新一次数字 */
    @Transactional(rollbackFor = Exception.class)
    public void recalc(Long userId, Long settlementId) {
        Map<String, Object> s = requireSettlement(settlementId);
        if (!"DRAFT".equals(str(s.get("status")))) throw new BusinessException("只有草稿可以重算");
        Long projectId = lng(s.get("project_id"));
        scope.requireOperable(userId, projectId);
        Map<String, Object> p = preview(projectId);
        jdbcTemplate.update("""
                UPDATE rdm_project_settlement SET
                  revenue_contract = ?, revenue_change = ?, revenue_final = ?,
                  cost_labor = ?, cost_subcontract = ?, cost_other = ?, cost_final = ?,
                  budget_cost = ?, cost_variance = ?, gross_profit = ?, gross_rate = ?,
                  receivable_total = ?, received_total = ?, receivable_balance = ?,
                  payable_total = ?, paid_total = ?, payable_balance = ?,
                  retention_receivable = ?, retention_payable = ?,
                  commission_final = ?, commission_paid = ?, commission_diff = ?
                WHERE settlement_id = ?
                """,
                p.get("revenueContract"), p.get("revenueChange"), p.get("revenueFinal"),
                p.get("costLabor"), p.get("costSubcontract"), p.get("costOther"), p.get("costFinal"),
                p.get("budgetCost"), p.get("costVariance"), p.get("grossProfit"), p.get("grossRate"),
                p.get("receivableTotal"), p.get("receivedTotal"), p.get("receivableBalance"),
                p.get("payableTotal"), p.get("paidTotal"), p.get("payableBalance"),
                p.get("retentionReceivable"), p.get("retentionPayable"),
                p.get("commissionFinal"), p.get("commissionPaid"), p.get("commissionDiff"),
                settlementId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void submit(Long userId, Long settlementId) {
        Map<String, Object> s = requireSettlement(settlementId);
        if (!"DRAFT".equals(str(s.get("status")))) throw new BusinessException("只有草稿可以提交");
        Long projectId = lng(s.get("project_id"));
        scope.requireOperable(userId, projectId);

        Map<String, Object> pc = precheck(projectId);
        if (!Boolean.TRUE.equals(pc.get("canSettle"))) {
            throw new BusinessException("结项检查未通过，请先处理阻断项：" + firstBlockMessage(pc));
        }
        /* 提单时把体检结果一起存下来，审批人看到的是提交那一刻的实况 */
        jdbcTemplate.update("""
                UPDATE rdm_project_settlement SET status = 'APPROVING', check_json = ?
                WHERE settlement_id = ? AND status = 'DRAFT'
                """, toJson(pc.get("checks")), settlementId);
    }

    /**
     * 批准：重算 → 冻结 → 生成质保金台账。
     *
     * <p>批准时再算一遍，是因为从提单到批准之间可能过了几天，
     * 中间要是有人补记了成本，快照就过期了。宁可拒批也不能冻结一个错数。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> approve(Long userId, Long settlementId) {
        Map<String, Object> s = requireSettlement(settlementId);
        if (!"APPROVING".equals(str(s.get("status")))) {
            throw new BusinessException("只有审批中的决算单可以批准");
        }
        Long projectId = lng(s.get("project_id"));

        Map<String, Object> pc = precheck(projectId);
        if (!Boolean.TRUE.equals(pc.get("canSettle"))) {
            throw new BusinessException("提交后项目数据有变化，结项检查未通过：" + firstBlockMessage(pc));
        }

        Map<String, Object> p = preview(projectId);
        jdbcTemplate.update("""
                UPDATE rdm_project_settlement SET
                  revenue_contract = ?, revenue_change = ?, revenue_final = ?,
                  cost_labor = ?, cost_subcontract = ?, cost_other = ?, cost_final = ?,
                  budget_cost = ?, cost_variance = ?, gross_profit = ?, gross_rate = ?,
                  receivable_total = ?, received_total = ?, receivable_balance = ?,
                  payable_total = ?, paid_total = ?, payable_balance = ?,
                  retention_receivable = ?, retention_payable = ?,
                  commission_final = ?, commission_paid = ?, commission_diff = ?,
                  status = 'APPROVED', approve_by = ?, approve_time = NOW(), check_json = ?
                WHERE settlement_id = ? AND status = 'APPROVING'
                """,
                p.get("revenueContract"), p.get("revenueChange"), p.get("revenueFinal"),
                p.get("costLabor"), p.get("costSubcontract"), p.get("costOther"), p.get("costFinal"),
                p.get("budgetCost"), p.get("costVariance"), p.get("grossProfit"), p.get("grossRate"),
                p.get("receivableTotal"), p.get("receivedTotal"), p.get("receivableBalance"),
                p.get("payableTotal"), p.get("paidTotal"), p.get("payableBalance"),
                p.get("retentionReceivable"), p.get("retentionPayable"),
                p.get("commissionFinal"), p.get("commissionPaid"), p.get("commissionDiff"),
                userId, toJson(pc.get("checks")), settlementId);

        /* 冻结：状态 + 实际结束日 + 冻结标记 */
        jdbcTemplate.update("""
                UPDATE rdm_project SET status = 'CLOSED', actual_end_date = CURDATE()
                WHERE project_id = ?
                """, projectId);

        writeRetentions(projectId, settlementId);
        log.info("项目 {} 决算批准，账面已冻结，结算单 {}", projectId, settlementId);

        Map<String, Object> result = new LinkedHashMap<>(p);
        result.put("settlementId", settlementId);
        result.put("frozen", true);
        result.put("retentionCount", jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_retention WHERE settlement_id = ?", Integer.class, settlementId));
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public void reject(Long userId, Long settlementId, String reason) {
        Map<String, Object> s = requireSettlement(settlementId);
        if (!"APPROVING".equals(str(s.get("status")))) throw new BusinessException("只有审批中的决算单可以驳回");
        if (reason == null || reason.isBlank()) throw new BusinessException("驳回必须填写原因");
        jdbcTemplate.update("""
                UPDATE rdm_project_settlement SET status = 'REJECTED', reject_reason = ?,
                       approve_by = ?, approve_time = NOW()
                WHERE settlement_id = ?
                """, reason, userId, settlementId);
    }

    /** 撤销已生效决算：解冻项目，作废质保金台账，原决算留痕 */
    @Transactional(rollbackFor = Exception.class)
    public void revoke(Long userId, Long settlementId, String reason) {
        Map<String, Object> s = requireSettlement(settlementId);
        if (!"APPROVED".equals(str(s.get("status")))) throw new BusinessException("只有已生效的决算可以撤销");
        if (reason == null || reason.isBlank()) throw new BusinessException("撤销必须填写原因");
        Long projectId = lng(s.get("project_id"));
        jdbcTemplate.update("UPDATE rdm_retention SET status = 'VOID' WHERE settlement_id = ?", settlementId);
        jdbcTemplate.update("""
                UPDATE rdm_project SET status = 'ACTIVE', actual_end_date = NULL
                WHERE project_id = ? AND status = 'CLOSED'
                """, projectId);
        jdbcTemplate.update("""
                UPDATE rdm_project_settlement SET status = 'REJECTED', reject_reason = ?
                WHERE settlement_id = ?
                """, "撤销决算：" + reason, settlementId);
    }

    /* ==================== 质保金 ==================== */

    /**
     * 落质保金台账。先删后插，重复批准不会重复生成。
     */
    private void writeRetentions(Long projectId, Long settlementId) {
        jdbcTemplate.update("DELETE FROM rdm_retention WHERE settlement_id = ?", settlementId);

        /*
         * 应收质保的计提基数是合同额，不是应收单金额——
         * 应收单本身就只是那 5%，拿它当基数会算出 100% 的比例。
         */
        List<Map<String, Object>> recvRows = jdbcTemplate.queryForList("""
                SELECT r.receivable_id, r.contract_id, r.due_date,
                       r.amount - r.received_amount AS amount,
                       IFNULL(NULLIF(c.amount, 0), r.amount) AS base_amount,
                       CASE WHEN IFNULL(c.amount, 0) > 0
                            THEN (r.amount - r.received_amount) / c.amount ELSE 1 END AS rate,
                       pt.partner_name
                FROM rdm_receivable r
                LEFT JOIN rdm_contract c ON c.contract_id = r.contract_id
                LEFT JOIN rdm_partner pt ON pt.partner_id = c.partner_id
                WHERE r.project_id = ? AND r.receivable_type = 'RETENTION' AND r.status <> 'CANCELLED'
                  AND r.amount - r.received_amount > 0
                """, projectId);
        for (Map<String, Object> r : recvRows) {
            jdbcTemplate.update("""
                    INSERT INTO rdm_retention
                      (project_id, contract_id, settlement_id, direction, partner_name,
                       amount, base_amount, rate, due_date, status, remark)
                    VALUES (?,?,?,'RECEIVE',?,?,?,?,?, 'HOLD', '结项决算自动生成')
                    """,
                    projectId, r.get("contract_id"), settlementId, r.get("partner_name"),
                    r.get("amount"), r.get("base_amount"), r.get("rate"), r.get("due_date"));
        }

        List<Map<String, Object>> payRows = jdbcTemplate.queryForList("""
                SELECT c.contract_id, c.amount, c.retention_rate,
                       DATE_ADD(c.end_date, INTERVAL 12 MONTH) AS due_date, pt.partner_name
                FROM rdm_contract c
                LEFT JOIN rdm_partner pt ON pt.partner_id = c.partner_id
                WHERE c.project_id = ? AND c.contract_type IN ('SUBCONTRACT','PURCHASE','LEASE')
                  AND c.retention_rate > 0
                """, projectId);
        for (Map<String, Object> r : payRows) {
            BigDecimal base = nz(dec(r.get("amount")));
            BigDecimal rate = nz(dec(r.get("retention_rate")));
            BigDecimal amount = base.multiply(rate).setScale(2, RoundingMode.HALF_UP);
            if (amount.compareTo(BigDecimal.ZERO) <= 0) continue;
            jdbcTemplate.update("""
                    INSERT INTO rdm_retention
                      (project_id, contract_id, settlement_id, direction, partner_name,
                       amount, base_amount, rate, due_date, status, remark)
                    VALUES (?,?,?,'PAY',?,?,?,?,?, 'HOLD', '结项决算按分包质保条款生成')
                    """,
                    projectId, r.get("contract_id"), settlementId, r.get("partner_name"),
                    amount, base, rate, r.get("due_date"));
        }
    }

    /**
     * 释放质保金。
     *
     * <p>没到期的钱不能放——这是质保金存在的意义。真要提前放，
     * 得走撤销决算或者手工调整，不能在这里悄悄开门。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void releaseRetention(Long userId, Long retentionId, LocalDate releaseDate, String remark) {
        Map<String, Object> r;
        try {
            r = jdbcTemplate.queryForMap("SELECT * FROM rdm_retention WHERE retention_id = ?", retentionId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("质保金记录不存在：" + retentionId);
        }
        if (!"HOLD".equals(str(r.get("status")))) throw new BusinessException("该笔质保金已释放或已作废");
        Long projectId = lng(r.get("project_id"));
        scope.requireOperable(userId, projectId);

        Object dueObj = r.get("due_date");
        if (dueObj != null) {
            LocalDate due = toDate(dueObj);
            LocalDate when = releaseDate == null ? LocalDate.now() : releaseDate;
            if (due != null && when.isBefore(due)) {
                throw new BusinessException("质保金未到期（到期日 " + due + "），不能释放");
            }
        }
        jdbcTemplate.update("""
                UPDATE rdm_retention SET status = 'RELEASED', release_date = ?, remark = ?
                WHERE retention_id = ? AND status = 'HOLD'
                """, releaseDate == null ? LocalDate.now() : releaseDate, remark, retentionId);
    }

    /* ==================== 内部 ==================== */

    private Map<String, Object> requireProject(Long projectId) {
        try {
            return jdbcTemplate.queryForMap("SELECT * FROM rdm_project WHERE project_id = ?", projectId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("项目不存在：" + projectId);
        }
    }

    private Map<String, Object> requireSettlement(Long settlementId) {
        try {
            return jdbcTemplate.queryForMap(
                    "SELECT * FROM rdm_project_settlement WHERE settlement_id = ?", settlementId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("决算单不存在：" + settlementId);
        }
    }

    private String firstBlockMessage(Map<String, Object> precheck) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> checks = (List<Map<String, Object>>) precheck.get("checks");
        for (Map<String, Object> c : checks) {
            if ("block".equals(c.get("level"))) return String.valueOf(c.get("message"));
        }
        return "";
    }

    private String toJson(Object v) {
        try {
            return objectMapper.writeValueAsString(v);
        } catch (Exception e) {
            return null;
        }
    }

    private int nextSeq(int year) {
        String prefix = "JS" + year;
        Integer max = jdbcTemplate.queryForObject(
                "SELECT IFNULL(MAX(CAST(SUBSTRING(settlement_code, " + (prefix.length() + 1)
                        + ") AS UNSIGNED)), 0) FROM rdm_project_settlement WHERE settlement_code LIKE CONCAT(?, '%')",
                Integer.class, prefix);
        return (max == null ? 0 : max) + 1;
    }

    private String statusText(String s) {
        return switch (s) {
            case "DRAFT" -> "编制中";
            case "APPROVING" -> "审批中";
            case "APPROVED" -> "已生效";
            case "REJECTED" -> "已驳回";
            default -> s;
        };
    }

    private String projectStatusText(String s) {
        return switch (s) {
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

    private static LocalDate toDate(Object v) {
        if (v == null) return null;
        if (v instanceof LocalDate d) return d;
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        if (v instanceof java.sql.Timestamp t) return t.toLocalDateTime().toLocalDate();
        try {
            return LocalDate.parse(String.valueOf(v).trim().substring(0, 10));
        } catch (Exception e) {
            return null;
        }
    }
}
