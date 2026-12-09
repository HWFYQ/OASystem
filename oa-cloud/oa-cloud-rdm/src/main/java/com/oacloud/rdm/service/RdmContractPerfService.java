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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 合同履约：变更单 + 分包/采购付款。
 *
 * <p>两件事看起来是两条线，其实是同一个问题的两端：<b>让毛利变成实时数</b>。</p>
 * <ul>
 *   <li>变更单动的是收入侧。原来合同额永远是最初签的那个数，中途加的活没人加钱，
 *       收入少算、提成基数少算、应收也少建。</li>
 *   <li>付款单动的是成本侧。原来分包款只能手工往成本流水里补，付了几次、还剩多少、有没有超付，全靠人记。</li>
 * </ul>
 *
 * <p>两条线共用一条铁律：<b>审批通过之前对账面零影响</b>。草稿和审批中的单据只存在于列表里，
 * 不参与任何汇总，这样"看到的就是真的"。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmContractPerfService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final com.oacloud.rdm.support.RdmSettlementGuard settlementGuard;

    /* ==================== 概览 ==================== */

    /** 合同履约总览：收入侧变更、成本侧分包、待办数量都在这一个接口里 */
    public Map<String, Object> overview() {
        BigDecimal contractTotal = nz(jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(amount),0) FROM rdm_contract WHERE contract_type IN ('SOFTWARE','OWNER')",
                BigDecimal.class));
        BigDecimal changeTotal = nz(jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(amount),0) FROM rdm_contract_change WHERE status = 'APPROVED'",
                BigDecimal.class));
        Map<String, Object> sub = jdbcTemplate.queryForMap("""
                SELECT IFNULL(SUM(amount), 0) AS total,
                       IFNULL(SUM(amount * retention_rate), 0) AS retention,
                       IFNULL((SELECT SUM(IFNULL(p.approve_amount, p.apply_amount)) FROM rdm_payment p
                               WHERE p.status = 'PAID'), 0) AS paid
                FROM rdm_contract WHERE contract_type IN ('SUBCONTRACT', 'PURCHASE', 'LEASE')
                """);
        Integer pendingChange = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_contract_change WHERE status = 'APPROVING'", Integer.class);
        Integer pendingPayment = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_payment WHERE status IN ('APPROVING','APPROVED')", Integer.class);

        BigDecimal subTotal = nz(dec(sub.get("total")));
        BigDecimal retention = nz(dec(sub.get("retention")));
        BigDecimal paid = nz(dec(sub.get("paid")));
        BigDecimal cap = subTotal.subtract(retention);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("contractTotal", contractTotal);
        data.put("changeTotal", changeTotal);
        data.put("revenueTotal", contractTotal.add(changeTotal));
        data.put("subcontractTotal", subTotal);
        data.put("retentionAmount", retention);
        data.put("paidTotal", paid);
        data.put("payableRemaining", cap.subtract(paid).max(BigDecimal.ZERO));
        data.put("payProgress", cap.compareTo(BigDecimal.ZERO) > 0
                ? paid.divide(cap, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
        data.put("pendingChangeCount", pendingChange);
        data.put("pendingPaymentCount", pendingPayment);
        return data;
    }

    /* ==================== 变更单 ==================== */

    public List<Map<String, Object>> listChanges(Long contractId, Long projectId, String status) {
        StringBuilder sql = new StringBuilder("""
                SELECT ch.change_id, ch.change_code, ch.contract_id, ch.project_id, ch.change_type,
                       ch.amount, ch.reason, ch.status, ch.apply_by, ch.apply_time,
                       ch.approve_by, ch.approve_time, ch.reject_reason, ch.create_time,
                       c.contract_code, c.contract_name, c.amount AS contract_amount, c.change_amount AS contract_change,
                       p.project_name
                FROM rdm_contract_change ch
                LEFT JOIN rdm_contract c ON c.contract_id = ch.contract_id
                LEFT JOIN rdm_project p ON p.project_id = ch.project_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (contractId != null) { sql.append(" AND ch.contract_id = ?"); args.add(contractId); }
        if (projectId != null) { sql.append(" AND ch.project_id = ?"); args.add(projectId); }
        if (status != null && !status.isBlank()) { sql.append(" AND ch.status = ?"); args.add(status); }
        sql.append(" ORDER BY ch.create_time DESC, ch.change_id DESC");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            r.put("statusText", changeStatusText(str(r.get("status"))));
            r.put("typeText", changeTypeText(str(r.get("change_type"))));
            r.put("riskLevel", switch (str(r.get("status"))) {
                case "APPROVED" -> "pass";
                case "APPROVING" -> "warn";
                case "REJECTED" -> "block";
                default -> "todo";
            });
        }
        return rows;
    }

    private String changeStatusText(String s) {
        return switch (s) {
            case "DRAFT" -> "草稿";
            case "APPROVING" -> "审批中";
            case "APPROVED" -> "已生效";
            case "REJECTED" -> "已驳回";
            default -> s;
        };
    }

    private String changeTypeText(String t) {
        return switch (t) {
            case "ADD" -> "增补";
            case "DEDUCT" -> "核减";
            case "SCOPE" -> "范围调整";
            case "TIME" -> "工期顺延";
            default -> t;
        };
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createChange(Long userId, Map<String, Object> params) {
        Long contractId = lng(params.get("contractId"));
        if (contractId == null) throw new BusinessException("请选择合同");
        Map<String, Object> contract = requireContract(contractId);
        if (!"ACTIVE".equals(str(contract.get("status")))) {
            throw new BusinessException("只有履行中的合同才能发起变更");
        }
        Long projectId = lng(params.get("projectId"));
        if (projectId == null) projectId = lng(contract.get("project_id"));
        if (projectId != null) scope.requireOperable(userId, projectId);
        /* 项目已决算冻结，再签变更就是给已封账的收入加钱 */
        settlementGuard.assertOpen(projectId);

        BigDecimal amount = dec(params.get("amount"));
        if (amount == null || amount.compareTo(BigDecimal.ZERO) == 0) {
            throw new BusinessException("变更金额不能为 0");
        }
        String reason = str(params.get("reason"));
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("变更原因必填——这是审批人唯一能判断依据的东西");
        }
        String type = str(params.get("changeType"));
        if (type == null) type = amount.compareTo(BigDecimal.ZERO) > 0 ? "ADD" : "DEDUCT";

        String code = "BG" + LocalDate.now().getYear()
                + String.format("%03d", nextSeq("rdm_contract_change", "change_code", "BG" + LocalDate.now().getYear()));
        jdbcTemplate.update("""
                INSERT INTO rdm_contract_change
                  (change_code, contract_id, project_id, change_type, amount, reason, status, create_time)
                VALUES (?,?,?,?,?,?,'DRAFT',NOW())
                """, code, contractId, projectId, type, amount, reason);
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    @Transactional(rollbackFor = Exception.class)
    public void submitChange(Long userId, Long changeId) {
        Map<String, Object> ch = requireChange(changeId);
        if (!"DRAFT".equals(str(ch.get("status")))) throw new BusinessException("只有草稿可以提交");
        jdbcTemplate.update("""
                UPDATE rdm_contract_change SET status = 'APPROVING', apply_by = ?, apply_time = NOW()
                WHERE change_id = ? AND status = 'DRAFT'
                """, userId, changeId);
    }

    /**
     * 审批通过：这一步才真正改钱。
     *
     * <p>先校验"改完会不会把合同额搞成负数"，再一次性重算合同额、项目变更额。
     * 重算而不是累加，重复点审批也不会加两遍。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> approveChange(Long userId, Long changeId) {
        Map<String, Object> ch = requireChange(changeId);
        if (!"APPROVING".equals(str(ch.get("status")))) {
            throw new BusinessException("只有审批中的变更单可以批准");
        }
        Long contractId = lng(ch.get("contract_id"));
        Map<String, Object> contract = requireContract(contractId);

        BigDecimal base = nz(dec(contract.get("base_amount")));
        if (base.compareTo(BigDecimal.ZERO) <= 0) base = nz(dec(contract.get("amount")));
        BigDecimal approvedSum = nz(jdbcTemplate.queryForObject("""
                SELECT IFNULL(SUM(amount), 0) FROM rdm_contract_change
                WHERE contract_id = ? AND status = 'APPROVED'
                """, BigDecimal.class, contractId));
        BigDecimal after = base.add(approvedSum).add(nz(dec(ch.get("amount"))));
        if (after.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("本次核减后合同额将变为 " + after + " 元，合同额不允许为负");
        }

        jdbcTemplate.update("""
                UPDATE rdm_contract_change SET status = 'APPROVED', approve_by = ?, approve_time = NOW()
                WHERE change_id = ? AND status = 'APPROVING'
                """, userId, changeId);

        refreshContractAmount(contractId);
        Long projectId = lng(ch.get("project_id"));
        if (projectId == null) projectId = lng(contract.get("project_id"));
        if (projectId != null) refreshProjectChange(projectId);

        /* 变更生效后自动补提质保应收——质保条款不会自己跟着合同额走 */
        Map<String, Object> retention = autoAppendRetention(userId, projectId, nz(dec(ch.get("amount"))));

        Map<String, Object> impact = projectId == null ? new LinkedHashMap<>() : projectImpact(projectId);
        impact.put("changeId", changeId);
        impact.put("changeAmount", ch.get("amount"));
        impact.put("contractAmountAfter", after);
        if (retention != null) impact.put("retentionAppended", retention);
        return impact;
    }

    /**
     * 变更生效后按原质保比例补提一张质保应收。
     *
     * <p>项目 1 暴露过这个漏洞：14.25 万质保按原合同 285 万提的 5%，
     * 后来 15 万变更生效，质保没人补，实际比例掉到 4.75%。
     * 质保金是压在客户手里的钱，合同涨了不补提，等于白送风险敞口。</p>
     *
     * <p>比例取既有质保应收金额 ÷ 合同<b>原值</b>（base_amount），
     * 不是 ÷ 刷新后的合同额——刷新后的额已经含了本次变更，用它会把比例越算越小。
     * 项目没有质保应收时不动，因为不知道该按多少提，乱造一张反而错。</p>
     *
     * <p>幂等由变更单状态机保证：APPROVING → APPROVED 只会成功一次，不会重复补提。</p>
     */
    private Map<String, Object> autoAppendRetention(Long userId, Long projectId, BigDecimal changeAmount) {
        if (projectId == null || changeAmount.compareTo(BigDecimal.ZERO) <= 0) return null;

        Map<String, Object> stat;
        try {
            stat = jdbcTemplate.queryForMap("""
                    SELECT IFNULL(SUM(r.amount), 0) AS ret_total,
                           IFNULL(SUM(IFNULL(NULLIF(c.base_amount, 0), c.amount)), 0) AS base_total,
                           MAX(r.due_date) AS due_date
                    FROM rdm_receivable r
                    LEFT JOIN rdm_contract c ON c.contract_id = r.contract_id
                    WHERE r.project_id = ? AND r.receivable_type = 'RETENTION' AND r.status <> 'CANCELLED'
                    """, projectId);
        } catch (EmptyResultDataAccessException e) {
            return null;
        }

        BigDecimal retTotal = nz(dec(stat.get("ret_total")));
        BigDecimal baseTotal = nz(dec(stat.get("base_total")));
        /* 没有质保应收，或者算不出正的比例，就不补——宁可少提让人对账，也不能瞎提 */
        if (retTotal.compareTo(BigDecimal.ZERO) <= 0 || baseTotal.compareTo(BigDecimal.ZERO) <= 0) return null;

        BigDecimal rate = retTotal.divide(baseTotal, 6, RoundingMode.HALF_UP);
        BigDecimal append = changeAmount.multiply(rate).setScale(2, RoundingMode.HALF_UP);
        if (append.compareTo(BigDecimal.ZERO) <= 0) return null;

        LocalDate now = LocalDate.now();
        LocalDate dueDate = stat.get("due_date") == null
                ? now.plusYears(1) : ((java.sql.Date) stat.get("due_date")).toLocalDate();
        String code = "YS" + YearMonth.from(now).toString().replace("-", "")
                + String.format("%04d", nextSeq("rdm_receivable", "receivable_code",
                        "YS" + YearMonth.from(now).toString().replace("-", "")));

        jdbcTemplate.update("""
                INSERT INTO rdm_receivable
                  (receivable_code, project_id, receivable_type, amount, tax_rate,
                   amount_excl_tax, tax_amount, bill_date, due_date, status, remark, create_by)
                VALUES (?,?, 'RETENTION', ?, 0.0600, ?, ?, ?, ?, 'OPEN', ?, ?)
                """,
                code, projectId, append,
                append.divide(BigDecimal.ONE.add(new BigDecimal("0.06")), 2, RoundingMode.HALF_UP),
                append.subtract(append.divide(BigDecimal.ONE.add(new BigDecimal("0.06")), 2, RoundingMode.HALF_UP)),
                now, dueDate,
                "合同变更生效，按质保比例 " + rate.multiply(BigDecimal.valueOf(100))
                        .stripTrailingZeros().toPlainString() + "% 自动补提",
                userId);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("receivableCode", code);
        result.put("amount", append);
        result.put("rate", rate);
        result.put("dueDate", dueDate.toString());
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public void rejectChange(Long userId, Long changeId, String reason) {
        Map<String, Object> ch = requireChange(changeId);
        if (!"APPROVING".equals(str(ch.get("status")))) throw new BusinessException("只有审批中的变更单可以驳回");
        if (reason == null || reason.isBlank()) throw new BusinessException("驳回必须填写原因");
        jdbcTemplate.update("""
                UPDATE rdm_contract_change SET status = 'REJECTED', approve_by = ?, approve_time = NOW(),
                       reject_reason = ?
                WHERE change_id = ?
                """, userId, reason, changeId);
    }

    /**
     * 变更影响预览：还没审批就能看到钱怎么动。
     * 审批人最想知道的就是"这一单批下去，毛利和提成会变成多少"。
     */
    public Map<String, Object> previewChange(Long contractId, BigDecimal amount) {
        Map<String, Object> contract = requireContract(contractId);
        Long projectId = lng(contract.get("project_id"));
        if (projectId == null) throw new BusinessException("该合同未关联项目，无法预览影响");

        Map<String, Object> before = projectImpact(projectId);
        Map<String, Object> after = projectImpact(projectId, nz(amount));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("revenueBefore", before.get("revenue"));
        data.put("revenueAfter", after.get("revenue"));
        data.put("grossBefore", before.get("grossProfit"));
        data.put("grossAfter", after.get("grossProfit"));
        data.put("commissionBefore", before.get("commissionEstimate"));
        data.put("commissionAfter", after.get("commissionEstimate"));
        data.put("unbilledBefore", before.get("unbilled"));
        data.put("unbilledAfter", after.get("unbilled"));
        return data;
    }

    /** 项目经营快照：收入、成本、毛利、提成池预估、未建应收 */
    private Map<String, Object> projectImpact(Long projectId) {
        return projectImpact(projectId, BigDecimal.ZERO);
    }

    private Map<String, Object> projectImpact(Long projectId, BigDecimal extraRevenue) {
        Map<String, Object> p = jdbcTemplate.queryForMap(
                "SELECT project_id, project_name, contract_amount, change_amount FROM rdm_project WHERE project_id = ?",
                projectId);
        BigDecimal revenue = nz(dec(p.get("contract_amount"))).add(nz(dec(p.get("change_amount")))).add(extraRevenue);
        BigDecimal cost = nz(jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(amount),0) FROM rdm_cost_ledger WHERE project_id = ? AND status = 'NORMAL'",
                BigDecimal.class, projectId));
        BigDecimal receivable = nz(jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(amount),0) FROM rdm_receivable WHERE project_id = ? AND status <> 'CANCELLED'",
                BigDecimal.class, projectId));
        BigDecimal gross = revenue.subtract(cost);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("projectName", p.get("project_name"));
        data.put("revenue", revenue);
        data.put("cost", cost);
        data.put("grossProfit", gross);
        data.put("grossRate", revenue.compareTo(BigDecimal.ZERO) > 0
                ? gross.divide(revenue, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
        data.put("commissionEstimate", estimateCommission(gross));
        data.put("unbilled", revenue.subtract(receivable));
        return data;
    }

    /** 只做阶梯预估，最终以正式计提为准，避免预览和实际两套算法打架 */
    private BigDecimal estimateCommission(BigDecimal gross) {
        if (gross.compareTo(BigDecimal.ZERO) <= 0) return BigDecimal.ZERO;
        BigDecimal rate = gross.compareTo(new BigDecimal("500000")) > 0 ? new BigDecimal("0.10")
                : gross.compareTo(new BigDecimal("200000")) > 0 ? new BigDecimal("0.08")
                : new BigDecimal("0.05");
        return gross.multiply(rate).setScale(2, RoundingMode.HALF_UP);
    }

    /* ==================== 分包 / 采购付款 ==================== */

    public List<Map<String, Object>> listPayments(Long contractId, Long projectId, String status) {
        StringBuilder sql = new StringBuilder("""
                SELECT pay.payment_id, pay.payment_code, pay.contract_id, pay.project_id,
                       pay.apply_amount, pay.approve_amount, pay.pay_date, pay.subject_id, pay.invoice_no,
                       pay.status, pay.ledger_id, pay.remark, pay.apply_by, pay.apply_time,
                       pay.approve_by, pay.approve_time, pay.reject_reason, pay.create_time,
                       c.contract_code, c.contract_name, c.contract_type, c.amount AS contract_amount,
                       c.retention_rate, pt.partner_name, p.project_name, s.subject_name
                FROM rdm_payment pay
                LEFT JOIN rdm_contract c ON c.contract_id = pay.contract_id
                LEFT JOIN rdm_partner pt ON pt.partner_id = c.partner_id
                LEFT JOIN rdm_project p ON p.project_id = pay.project_id
                LEFT JOIN rdm_cost_subject s ON s.subject_id = pay.subject_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (contractId != null) { sql.append(" AND pay.contract_id = ?"); args.add(contractId); }
        if (projectId != null) { sql.append(" AND pay.project_id = ?"); args.add(projectId); }
        if (status != null && !status.isBlank()) { sql.append(" AND pay.status = ?"); args.add(status); }
        sql.append(" ORDER BY pay.create_time DESC, pay.payment_id DESC");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            r.put("statusText", paymentStatusText(str(r.get("status"))));
            r.put("amount", r.get("approve_amount") == null ? r.get("apply_amount") : r.get("approve_amount"));
            r.put("riskLevel", switch (str(r.get("status"))) {
                case "PAID" -> "pass";
                case "APPROVED" -> "warn";
                case "REJECTED", "REVERSED" -> "block";
                default -> "todo";
            });
        }
        return rows;
    }

    private String paymentStatusText(String s) {
        return switch (s) {
            case "DRAFT" -> "草稿";
            case "APPROVING" -> "审批中";
            case "APPROVED" -> "已核准待付";
            case "PAID" -> "已付款";
            case "REJECTED" -> "已驳回";
            case "REVERSED" -> "已红冲";
            default -> s;
        };
    }

    /**
     * 分包/采购合同台账：合同额、已付、待付、质保留存、可付余额。
     * 这几个数就是"还能不能付"的全部依据。
     */
    public List<Map<String, Object>> subcontracts(Long projectId) {
        StringBuilder sql = new StringBuilder("""
                SELECT c.contract_id, c.contract_code, c.contract_name, c.contract_type, c.project_id,
                       c.amount, c.base_amount, c.change_amount, c.retention_rate, c.status, c.sign_date, c.end_date,
                       pt.partner_name, p.project_name,
                       IFNULL((SELECT SUM(IFNULL(pay.approve_amount, pay.apply_amount)) FROM rdm_payment pay
                               WHERE pay.contract_id = c.contract_id AND pay.status = 'PAID'), 0) AS paid_amount,
                       IFNULL((SELECT SUM(IFNULL(pay.approve_amount, pay.apply_amount)) FROM rdm_payment pay
                               WHERE pay.contract_id = c.contract_id AND pay.status = 'APPROVED'), 0) AS approved_amount,
                       IFNULL((SELECT COUNT(*) FROM rdm_payment pay WHERE pay.contract_id = c.contract_id), 0) AS payment_count
                FROM rdm_contract c
                LEFT JOIN rdm_partner pt ON pt.partner_id = c.partner_id
                LEFT JOIN rdm_project p ON p.project_id = c.project_id
                WHERE c.contract_type IN ('SUBCONTRACT', 'PURCHASE', 'LEASE')
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) { sql.append(" AND c.project_id = ?"); args.add(projectId); }
        sql.append(" ORDER BY c.contract_id DESC");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            BigDecimal amount = nz(dec(r.get("amount")));
            BigDecimal retentionRate = nz(dec(r.get("retention_rate")));
            BigDecimal retention = amount.multiply(retentionRate).setScale(2, RoundingMode.HALF_UP);
            BigDecimal payableCap = amount.subtract(retention);
            BigDecimal paid = nz(dec(r.get("paid_amount")));
            BigDecimal approved = nz(dec(r.get("approved_amount")));
            r.put("retentionAmount", retention);
            r.put("payableCap", payableCap);
            r.put("remaining", payableCap.subtract(paid).subtract(approved).max(BigDecimal.ZERO));
            r.put("payProgress", payableCap.compareTo(BigDecimal.ZERO) > 0
                    ? paid.divide(payableCap, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
            r.put("typeText", switch (str(r.get("contract_type"))) {
                case "SUBCONTRACT" -> "分包";
                case "PURCHASE" -> "采购";
                case "LEASE" -> "租赁";
                default -> str(r.get("contract_type"));
            });
        }
        return rows;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createPayment(Long userId, Map<String, Object> params) {
        Long contractId = lng(params.get("contractId"));
        if (contractId == null) throw new BusinessException("请选择分包/采购合同");
        Map<String, Object> contract = requireContract(contractId);
        if (!"SUBCONTRACT".equals(str(contract.get("contract_type")))
                && !"PURCHASE".equals(str(contract.get("contract_type")))
                && !"LEASE".equals(str(contract.get("contract_type")))) {
            throw new BusinessException("只有分包/采购/租赁合同才能走付款流程");
        }
        Long projectId = lng(contract.get("project_id"));
        if (projectId != null) scope.requireOperable(userId, projectId);
        /* 结项决算后不再受理新付款，否则成本会突破决算快照 */
        settlementGuard.assertOpen(projectId);

        BigDecimal amount = dec(params.get("applyAmount"));
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("付款金额必须大于 0");
        }
        checkPayable(contract, amount, null);

        Long subjectId = lng(params.get("subjectId"));
        if (subjectId == null) subjectId = defaultSubject(contract);

        String code = "FK" + LocalDate.now().getYear()
                + String.format("%03d", nextSeq("rdm_payment", "payment_code", "FK" + LocalDate.now().getYear()));
        jdbcTemplate.update("""
                INSERT INTO rdm_payment
                  (payment_code, contract_id, project_id, apply_amount, pay_date, subject_id, invoice_no,
                   status, remark, create_time)
                VALUES (?,?,?,?,?,?,?,'DRAFT',?,NOW())
                """, code, contractId, projectId, amount, date(params.get("payDate")),
                subjectId, str(params.get("invoiceNo")), str(params.get("remark")));
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    @Transactional(rollbackFor = Exception.class)
    public void submitPayment(Long userId, Long paymentId) {
        Map<String, Object> pay = requirePayment(paymentId);
        if (!"DRAFT".equals(str(pay.get("status")))) throw new BusinessException("只有草稿可以提交");
        jdbcTemplate.update("""
                UPDATE rdm_payment SET status = 'APPROVING', apply_by = ?, apply_time = NOW()
                WHERE payment_id = ? AND status = 'DRAFT'
                """, userId, paymentId);
    }

    /**
     * 核准：只代表"同意付"，还没付出去，所以不动成本。
     * 额度校验在这里做，因为核准之后金额就锁定了。
     */
    @Transactional(rollbackFor = Exception.class)
    public void approvePayment(Long userId, Long paymentId, BigDecimal approveAmount) {
        Map<String, Object> pay = requirePayment(paymentId);
        if (!"APPROVING".equals(str(pay.get("status")))) throw new BusinessException("只有审批中的付款单可以核准");
        Map<String, Object> contract = requireContract(lng(pay.get("contract_id")));
        BigDecimal finalAmount = approveAmount == null ? nz(dec(pay.get("apply_amount"))) : approveAmount;
        if (finalAmount.compareTo(BigDecimal.ZERO) <= 0) throw new BusinessException("核准金额必须大于 0");
        checkPayable(contract, finalAmount, paymentId);

        jdbcTemplate.update("""
                UPDATE rdm_payment SET status = 'APPROVED', approve_amount = ?, approve_by = ?, approve_time = NOW()
                WHERE payment_id = ? AND status = 'APPROVING'
                """, finalAmount, userId, paymentId);
    }

    /**
     * 付款执行：钱真的出去了，这一步才计成本。
     *
     * <p>成本流水的 {@code accrual_key} 是唯一索引，重复点"确认付款"不会记两遍账。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> payPayment(Long userId, Long paymentId) {
        Map<String, Object> pay = requirePayment(paymentId);
        if (!"APPROVED".equals(str(pay.get("status")))) {
            throw new BusinessException("只有已核准的付款单才能执行付款");
        }
        BigDecimal amount = nz(dec(pay.get("approve_amount")));
        if (amount.compareTo(BigDecimal.ZERO) <= 0) throw new BusinessException("核准金额为空，无法付款");

        LocalDate payDate = date(pay.get("pay_date"));
        if (payDate == null) payDate = LocalDate.now();

        jdbcTemplate.update("""
                UPDATE rdm_payment SET status = 'PAID', pay_date = ?
                WHERE payment_id = ? AND status = 'APPROVED'
                """, payDate, paymentId);

        Long ledgerId = writeCost(pay, amount, payDate, userId);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("paymentId", paymentId);
        result.put("amount", amount);
        result.put("ledgerId", ledgerId);
        result.put("payDate", payDate.toString());
        Long projectId = lng(pay.get("project_id"));
        if (projectId != null) result.put("impact", projectImpact(projectId));
        return result;
    }

    /** 红冲：原流水置 REVERSED 再记一笔负数，账面留痕而不是删掉 */
    @Transactional(rollbackFor = Exception.class)
    public void reversePayment(Long userId, Long paymentId, String reason) {
        Map<String, Object> pay = requirePayment(paymentId);
        if (!"PAID".equals(str(pay.get("status")))) throw new BusinessException("只有已付款的单据可以红冲");
        if (reason == null || reason.isBlank()) throw new BusinessException("红冲必须填写原因");

        BigDecimal amount = nz(dec(pay.get("approve_amount")));
        jdbcTemplate.update("""
                UPDATE rdm_cost_ledger SET status = 'REVERSED' WHERE accrual_key = ? AND status = 'NORMAL'
                """, "PAY:" + paymentId);
        jdbcTemplate.update("""
                INSERT INTO rdm_cost_ledger
                  (project_id, subject_id, amount, qty, unit_price, source_type, source_id, occur_date,
                   biz_period, accrual_key, status, remark, create_by)
                VALUES (?,?,?,1,?, 'SUBCONTRACT', ?, CURDATE(), DATE_FORMAT(CURDATE(), '%Y-%m'),
                        ?, 'NORMAL', ?, ?)
                """,
                lng(pay.get("project_id")), lng(pay.get("subject_id")), amount.negate(), amount.negate(),
                paymentId, "PAY-REV:" + paymentId + ":" + System.currentTimeMillis(),
                "付款红冲：" + reason, userId);
        jdbcTemplate.update("""
                UPDATE rdm_payment SET status = 'REVERSED', reject_reason = ? WHERE payment_id = ?
                """, reason, paymentId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void rejectPayment(Long userId, Long paymentId, String reason) {
        Map<String, Object> pay = requirePayment(paymentId);
        if (!"APPROVING".equals(str(pay.get("status")))) throw new BusinessException("只有审批中的付款单可以驳回");
        if (reason == null || reason.isBlank()) throw new BusinessException("驳回必须填写原因");
        jdbcTemplate.update("""
                UPDATE rdm_payment SET status = 'REJECTED', approve_by = ?, approve_time = NOW(), reject_reason = ?
                WHERE payment_id = ?
                """, userId, reason, paymentId);
    }

    public Map<String, Object> paymentSummary(Long contractId) {
        Map<String, Object> contract = requireContract(contractId);
        BigDecimal amount = nz(dec(contract.get("amount")));
        BigDecimal retentionRate = nz(dec(contract.get("retention_rate")));
        BigDecimal retention = amount.multiply(retentionRate).setScale(2, RoundingMode.HALF_UP);
        Map<String, Object> sums = jdbcTemplate.queryForMap("""
                SELECT IFNULL(SUM(CASE WHEN status = 'PAID' THEN IFNULL(approve_amount, apply_amount) ELSE 0 END), 0) AS paid,
                       IFNULL(SUM(CASE WHEN status = 'APPROVED' THEN IFNULL(approve_amount, apply_amount) ELSE 0 END), 0) AS approved,
                       IFNULL(SUM(CASE WHEN status IN ('DRAFT','APPROVING') THEN apply_amount ELSE 0 END), 0) AS pending
                FROM rdm_payment WHERE contract_id = ?
                """, contractId);

        BigDecimal paid = nz(dec(sums.get("paid")));
        BigDecimal approved = nz(dec(sums.get("approved")));
        BigDecimal cap = amount.subtract(retention);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("contractAmount", amount);
        data.put("retentionAmount", retention);
        data.put("payableCap", cap);
        data.put("paidAmount", paid);
        data.put("approvedAmount", approved);
        data.put("pendingAmount", sums.get("pending"));
        data.put("remaining", cap.subtract(paid).subtract(approved).max(BigDecimal.ZERO));
        data.put("progress", cap.compareTo(BigDecimal.ZERO) > 0
                ? paid.divide(cap, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
        return data;
    }

    /* ==================== 内部 ==================== */

    /**
     * 额度校验：累计已付 + 已核准 + 本次 ≤ 合同额 × (1 - 质保留存)。
     * 质保金是压在业主/供应商手里的钱，不能提前付出去。
     */
    private void checkPayable(Map<String, Object> contract, BigDecimal thisAmount, Long excludePaymentId) {
        BigDecimal amount = nz(dec(contract.get("amount")));
        BigDecimal retentionRate = nz(dec(contract.get("retention_rate")));
        BigDecimal cap = amount.subtract(amount.multiply(retentionRate).setScale(2, RoundingMode.HALF_UP));

        StringBuilder sql = new StringBuilder("""
                SELECT IFNULL(SUM(IFNULL(approve_amount, apply_amount)), 0) FROM rdm_payment
                WHERE contract_id = ? AND status IN ('APPROVED', 'PAID')
                """);
        List<Object> args = new ArrayList<>();
        args.add(contract.get("contract_id"));
        if (excludePaymentId != null) {
            sql.append(" AND payment_id <> ?");
            args.add(excludePaymentId);
        }
        BigDecimal used = nz(jdbcTemplate.queryForObject(sql.toString(), BigDecimal.class, args.toArray()));
        BigDecimal remaining = cap.subtract(used);
        if (thisAmount.compareTo(remaining) > 0) {
            throw new BusinessException("本次付款 " + thisAmount + " 元超出可付余额 " + remaining
                    + " 元（合同额 " + amount + "，质保留存 " + amount.multiply(retentionRate) + "）");
        }
    }

    /** 分包默认进"外包开发"，采购默认进"软件与工具"，避免成本记到空科目 */
    private Long defaultSubject(Map<String, Object> contract) {
        String type = str(contract.get("contract_type"));
        String subjectName = "PURCHASE".equals(type) ? "软件与工具" : "外包开发";
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT subject_id FROM rdm_cost_subject WHERE subject_name = ? LIMIT 1", Long.class, subjectName);
        } catch (EmptyResultDataAccessException e) {
            return null;
        }
    }

    /** 写成本流水，accrual_key 唯一保证幂等 */
    private Long writeCost(Map<String, Object> pay, BigDecimal amount, LocalDate payDate, Long userId) {
        String key = "PAY:" + pay.get("payment_id");
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_cost_ledger WHERE accrual_key = ?", Integer.class, key);
        if (exists != null && exists > 0) {
            return jdbcTemplate.queryForObject(
                    "SELECT ledger_id FROM rdm_cost_ledger WHERE accrual_key = ? LIMIT 1", Long.class, key);
        }
        jdbcTemplate.update("""
                INSERT INTO rdm_cost_ledger
                  (project_id, subject_id, amount, qty, unit_price, source_type, source_id, occur_date,
                   biz_period, accrual_key, status, remark, create_by)
                VALUES (?,?,?,1,?, 'SUBCONTRACT', ?, ?, DATE_FORMAT(?, '%Y-%m'), ?, 'NORMAL', ?, ?)
                """,
                lng(pay.get("project_id")), lng(pay.get("subject_id")), amount, amount,
                pay.get("payment_id"), payDate, payDate, key,
                "分包付款：" + str(pay.get("payment_code")), userId);
        Long ledgerId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbcTemplate.update("UPDATE rdm_payment SET ledger_id = ? WHERE payment_id = ?",
                ledgerId, pay.get("payment_id"));
        return ledgerId;
    }

    private void refreshContractAmount(Long contractId) {
        Map<String, Object> c = requireContract(contractId);
        BigDecimal base = nz(dec(c.get("base_amount")));
        if (base.compareTo(BigDecimal.ZERO) <= 0) base = nz(dec(c.get("amount")));
        BigDecimal change = nz(jdbcTemplate.queryForObject("""
                SELECT IFNULL(SUM(amount), 0) FROM rdm_contract_change
                WHERE contract_id = ? AND status = 'APPROVED'
                """, BigDecimal.class, contractId));
        jdbcTemplate.update("""
                UPDATE rdm_contract SET base_amount = ?, change_amount = ?, amount = ? WHERE contract_id = ?
                """, base, change, base.add(change), contractId);
    }

    /** 项目变更额重算：提成基数与毛利都读 rdm_project.change_amount */
    private void refreshProjectChange(Long projectId) {
        BigDecimal change = nz(jdbcTemplate.queryForObject("""
                SELECT IFNULL(SUM(amount), 0) FROM rdm_contract_change
                WHERE project_id = ? AND status = 'APPROVED'
                """, BigDecimal.class, projectId));
        jdbcTemplate.update("UPDATE rdm_project SET change_amount = ? WHERE project_id = ?", change, projectId);
    }

    private Map<String, Object> requireContract(Long contractId) {
        try {
            return jdbcTemplate.queryForMap("SELECT * FROM rdm_contract WHERE contract_id = ?", contractId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("合同不存在：" + contractId);
        }
    }

    private Map<String, Object> requireChange(Long changeId) {
        try {
            return jdbcTemplate.queryForMap("SELECT * FROM rdm_contract_change WHERE change_id = ?", changeId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("变更单不存在：" + changeId);
        }
    }

    private Map<String, Object> requirePayment(Long paymentId) {
        try {
            return jdbcTemplate.queryForMap("SELECT * FROM rdm_payment WHERE payment_id = ?", paymentId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("付款单不存在：" + paymentId);
        }
    }

    private int nextSeq(String table, String column, String prefix) {
        Integer max = jdbcTemplate.queryForObject(
                "SELECT IFNULL(MAX(CAST(SUBSTRING(" + column + ", " + (prefix.length() + 1)
                        + ") AS UNSIGNED)), 0) FROM " + table + " WHERE " + column + " LIKE CONCAT(?, '%')",
                Integer.class, prefix);
        return (max == null ? 0 : max) + 1;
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
        if (v instanceof java.sql.Timestamp t) return t.toLocalDateTime().toLocalDate();
        try {
            return LocalDate.parse(String.valueOf(v).trim().substring(0, 10));
        } catch (Exception e) {
            return null;
        }
    }
}
