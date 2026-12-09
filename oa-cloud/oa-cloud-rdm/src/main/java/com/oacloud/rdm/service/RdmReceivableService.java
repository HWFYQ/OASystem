package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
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
 * 应收 / 开票 / 回款核销。
 *
 * <p>这一层不是记账，是把"钱"拆成三个不同的问题，各自有各自的规则：</p>
 * <ol>
 *   <li><b>应收</b>：客户欠我多少、什么时候到期。到期日决定账龄，账龄决定坏账准备，
 *       坏账准备直接影响利润和提成。</li>
 *   <li><b>开票</b>：受应收额度硬约束——一张应收最多开到"未开票余额"，
 *       超额开票在真实业务里是要被税务找上门的。价税分离在这里做，不在报表里做。</li>
 *   <li><b>核销</b>：一笔回款冲哪几张应收是多对多关系，可部分冲。核销之后"已收"才有意义，
 *       没核销的回款只是躺在账上的预收。</li>
 * </ol>
 *
 * <p>所有余额类字段（received_amount / invoiced_amount）都<b>从明细重算</b>，
 * 不做增量加法——业务上重复点击、并发提交都会让加法漂移，重算永远自洽。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmReceivableService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final com.oacloud.rdm.support.RdmSettlementGuard settlementGuard;

    /* ==================== 台账 ==================== */

    public Map<String, Object> overview() {
        Map<String, Object> total = jdbcTemplate.queryForMap("""
                SELECT COUNT(*) AS cnt,
                       IFNULL(SUM(amount), 0) AS total_amount,
                       IFNULL(SUM(received_amount), 0) AS received_amount,
                       IFNULL(SUM(invoiced_amount), 0) AS invoiced_amount,
                       IFNULL(SUM(amount - received_amount), 0) AS outstanding
                FROM rdm_receivable WHERE status <> 'CANCELLED'
                """);
        Map<String, Object> overdue = jdbcTemplate.queryForMap("""
                SELECT COUNT(*) AS cnt, IFNULL(SUM(amount - received_amount), 0) AS amount
                FROM rdm_receivable
                WHERE status IN ('OPEN', 'PARTIAL') AND due_date < CURDATE()
                """);
        BigDecimal contractTotal = nz(jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(amount), 0) FROM rdm_contract WHERE status = 'ACTIVE'", BigDecimal.class));

        BigDecimal totalAmount = nz(dec(total.get("total_amount")));
        BigDecimal received = nz(dec(total.get("received_amount")));
        BigDecimal outstanding = nz(dec(total.get("outstanding")));
        BigDecimal invoiced = nz(dec(total.get("invoiced_amount")));
        BigDecimal overdueAmount = nz(dec(overdue.get("amount")));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("receivableCount", total.get("cnt"));
        data.put("totalAmount", totalAmount);
        data.put("receivedAmount", received);
        data.put("outstanding", outstanding);
        data.put("invoicedAmount", invoiced);
        /* 未开票 = 应收总额 - 已开票，不是拿未收款去减，否则预收场景会算错 */
        data.put("uninvoicedAmount", totalAmount.subtract(invoiced).max(BigDecimal.ZERO));
        data.put("contractAmount", contractTotal);
        data.put("receiptRatio", contractTotal.compareTo(BigDecimal.ZERO) > 0
                ? received.divide(contractTotal, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
        data.put("invoiceRatio", totalAmount.compareTo(BigDecimal.ZERO) > 0
                ? invoiced.divide(totalAmount, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
        data.put("overdueCount", overdue.get("cnt"));
        data.put("overdueAmount", overdueAmount);
        data.put("overdueRatio", outstanding.compareTo(BigDecimal.ZERO) > 0
                ? overdueAmount.divide(outstanding, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
        data.put("badDebtProvision", aging().get("provisionTotal"));
        return data;
    }

    public List<Map<String, Object>> list(String status, Long projectId, Boolean overdueOnly) {
        StringBuilder sql = new StringBuilder("""
                SELECT r.receivable_id, r.receivable_code, r.contract_id, r.project_id, r.fund_id,
                       p.project_name, p.project_code, c.contract_code,
                       r.receivable_type, r.amount, r.tax_rate, r.amount_excl_tax, r.tax_amount,
                       r.invoiced_amount, r.received_amount, r.bill_date, r.due_date, r.status, r.remark,
                       (r.amount - r.received_amount) AS outstanding,
                       (r.amount - r.invoiced_amount) AS invoiceable,
                       DATEDIFF(CURDATE(), r.due_date) AS overdue_days
                FROM rdm_receivable r
                LEFT JOIN rdm_project p ON p.project_id = r.project_id
                LEFT JOIN rdm_contract c ON c.contract_id = r.contract_id
                WHERE r.status <> 'CANCELLED'
                """);
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) {
            sql.append(" AND r.status = ?");
            args.add(status);
        }
        if (projectId != null) {
            sql.append(" AND r.project_id = ?");
            args.add(projectId);
        }
        if (Boolean.TRUE.equals(overdueOnly)) {
            sql.append(" AND r.status IN ('OPEN','PARTIAL') AND r.due_date < CURDATE()");
        }
        sql.append(" ORDER BY r.due_date ASC, r.receivable_id ASC");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        List<Map<String, Object>> policies = policies();
        for (Map<String, Object> r : rows) {
            decorateRow(r, policies);
        }
        return rows;
    }

    /** 账龄分档、逾期语义、可开票余额全部在后端算好，前端只渲染 */
    private void decorateRow(Map<String, Object> r, List<Map<String, Object>> policies) {
        int days = r.get("overdue_days") == null ? 0 : ((Number) r.get("overdue_days")).intValue();
        Map<String, Object> bucket = bucketOf(days, policies);
        r.put("agingBucket", bucket.get("bucket_name"));
        r.put("agingDays", days);
        r.put("overdue", days > 0 && !"SETTLED".equals(String.valueOf(r.get("status"))));
        if ("SETTLED".equals(String.valueOf(r.get("status")))) {
            r.put("statusText", "已结清");
            r.put("riskLevel", "pass");
        } else if (days > 90) {
            r.put("statusText", "严重逾期");
            r.put("riskLevel", "block");
        } else if (days > 0) {
            r.put("statusText", "逾期 " + days + " 天");
            r.put("riskLevel", days > 30 ? "block" : "warn");
        } else if (nz(dec(r.get("received_amount"))).compareTo(BigDecimal.ZERO) > 0) {
            r.put("statusText", "部分收款");
            r.put("riskLevel", "warn");
        } else {
            r.put("statusText", "未收款");
            r.put("riskLevel", "todo");
        }
        r.put("typeText", typeText(String.valueOf(r.get("receivable_type"))));
        BigDecimal invoiceable = nz(dec(r.get("invoiceable")));
        r.put("invoiceable", invoiceable.max(BigDecimal.ZERO));
        r.put("canInvoice", invoiceable.compareTo(BigDecimal.ZERO) > 0
                && !"SETTLED".equals(String.valueOf(r.get("status"))));
    }

    private String typeText(String type) {
        return switch (type) {
            case "ADVANCE" -> "预付款";
            case "MILESTONE" -> "进度款";
            case "SETTLE" -> "结算款";
            case "FINAL" -> "尾款";
            case "RETENTION" -> "质保金";
            default -> type;
        };
    }

    /* ==================== 生成应收 ==================== */

    /**
     * 按收款计划生成应收单。资金计划是"打算什么时候收"，应收是"按合同现在就欠我"。
     * 幂等键是 fund_id，重复点击不会生成第二张。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> generateFromPlan(Long userId, Long projectId) {
        /* 已结项的项目不再新生成应收，避免冻结后账面还在长 */
        if (projectId != null) settlementGuard.assertOpen(projectId);
        List<Map<String, Object>> plans = jdbcTemplate.queryForList("""
                SELECT f.fund_id, f.fund_code, f.contract_id, f.project_id, f.fund_type, f.amount, f.planned_date
                FROM rdm_fund f
                WHERE f.direction = 'IN' AND f.status <> 'CANCELLED'
                  AND (? IS NULL OR f.project_id = ?)
                  AND NOT EXISTS (SELECT 1 FROM rdm_receivable r WHERE r.fund_id = f.fund_id)
                """, projectId, projectId);

        int created = 0;
        for (Map<String, Object> p : plans) {
            BigDecimal amount = nz(dec(p.get("amount")));
            if (amount.compareTo(BigDecimal.ZERO) <= 0) continue;
            BigDecimal excl = amount.divide(new BigDecimal("1.06"), 2, RoundingMode.HALF_UP);
            try {
                jdbcTemplate.update("""
                        INSERT INTO rdm_receivable
                          (receivable_code, contract_id, project_id, fund_id, receivable_type, amount, tax_rate,
                           amount_excl_tax, tax_amount, bill_date, due_date, status, remark, create_by)
                        VALUES (?,?,?,?,?,?,0.0600,?,?,?,?,'OPEN','由收款计划生成',?)
                        """,
                        "YS" + String.valueOf(p.get("fund_code")).substring(2),
                        lng(p.get("contract_id")), lng(p.get("project_id")), lng(p.get("fund_id")),
                        str(p.get("fund_type")), amount, excl, amount.subtract(excl),
                        p.get("planned_date"), p.get("planned_date"), userId);
                created++;
            } catch (DuplicateKeyException e) {
                log.debug("应收已存在，跳过 fund_id={}", p.get("fund_id"));
            }
        }
        /* 已回款的计划顺手核销掉，否则新生成的应收会一直挂"未收" */
        int settled = autoSettleReceived(userId);
        return Map.of("scanned", plans.size(), "created", created, "autoSettled", settled);
    }

    /** 已回款但还没核销的资金流水，自动核销到同项目的应收 */
    private int autoSettleReceived(Long userId) {
        List<Map<String, Object>> funds = jdbcTemplate.queryForList("""
                SELECT f.fund_id FROM rdm_fund f
                WHERE f.direction = 'IN' AND f.status = 'RECEIVED'
                  AND f.amount > IFNULL((SELECT SUM(w.amount) FROM rdm_receipt_writeoff w
                                         WHERE w.fund_id = f.fund_id), 0)
                """);
        int n = 0;
        for (Map<String, Object> f : funds) {
            try {
                Object cnt = autoWriteoff(userId, lng(f.get("fund_id"))).get("writeoffCount");
                if (cnt != null && ((Number) cnt).intValue() > 0) n++;
            } catch (Exception e) {
                log.warn("自动核销失败 fund_id={}，原因：{}", f.get("fund_id"), e.getMessage());
            }
        }
        return n;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(Long userId, Map<String, Object> params) {
        Long projectId = lng(params.get("projectId"));
        if (projectId == null) throw new BusinessException("请选择项目");
        scope.requireOperable(userId, projectId);
        settlementGuard.assertOpen(projectId);
        BigDecimal amount = nz(dec(params.get("amount")));
        if (amount.compareTo(BigDecimal.ZERO) <= 0) throw new BusinessException("应收金额必须大于 0");
        BigDecimal taxRate = dec(params.get("taxRate"));
        if (taxRate == null) taxRate = new BigDecimal("0.06");
        BigDecimal excl = amount.divide(BigDecimal.ONE.add(taxRate), 2, RoundingMode.HALF_UP);
        LocalDate dueDate = date(params.get("dueDate"));
        if (dueDate == null) throw new BusinessException("请选择到期日，账龄靠它算");

        String code = "YS" + YearMonth.from(LocalDate.now()).toString().replace("-", "")
                + String.format("%04d", nextSeq("rdm_receivable", "receivable_code", "YS"
                + YearMonth.from(LocalDate.now()).toString().replace("-", "")));
        jdbcTemplate.update("""
                INSERT INTO rdm_receivable
                  (receivable_code, contract_id, project_id, receivable_type, amount, tax_rate,
                   amount_excl_tax, tax_amount, bill_date, due_date, status, remark, create_by)
                VALUES (?,?,?,?,?,?,?,?,?,?,'OPEN',?,?)
                """,
                code, lng(params.get("contractId")), projectId,
                str(params.get("receivableType")) == null ? "MILESTONE" : str(params.get("receivableType")),
                amount, taxRate, excl, amount.subtract(excl),
                date(params.get("billDate")) == null ? LocalDate.now() : date(params.get("billDate")),
                dueDate, str(params.get("remark")), userId);
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    /* ==================== 开票 ==================== */

    /**
     * 开票：一张发票可以合并多张应收，但每张应收不能开到超过它的未开票余额。
     * 这是硬约束，不是提示。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> issueInvoice(Long userId, Map<String, Object> params) {
        Object itemsObj = params.get("items");
        if (!(itemsObj instanceof List<?> rawItems) || rawItems.isEmpty()) {
            throw new BusinessException("请选择要开票的应收");
        }
        Long projectId = lng(params.get("projectId"));
        Long contractId = lng(params.get("contractId"));
        BigDecimal taxRate = dec(params.get("taxRate"));
        if (taxRate == null) taxRate = new BigDecimal("0.06");
        LocalDate invoiceDate = date(params.get("invoiceDate"));
        if (invoiceDate == null) invoiceDate = LocalDate.now();

        List<Map<String, Object>> items = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Object o : rawItems) {
            if (!(o instanceof Map<?, ?> m)) continue;
            Long receivableId = lng(m.get("receivableId"));
            BigDecimal amount = nz(dec(m.get("amount")));
            if (receivableId == null || amount.compareTo(BigDecimal.ZERO) <= 0) continue;

            Map<String, Object> recv;
            try {
                recv = jdbcTemplate.queryForMap("SELECT * FROM rdm_receivable WHERE receivable_id = ?", receivableId);
            } catch (EmptyResultDataAccessException e) {
                throw new BusinessException("应收单不存在：" + receivableId);
            }
            if ("CANCELLED".equals(str(recv.get("status")))) throw new BusinessException("已作废的应收不能开票");
            BigDecimal invoiceable = nz(dec(recv.get("amount")))
                    .subtract(nz(dec(recv.get("invoiced_amount"))));
            if (amount.compareTo(invoiceable) > 0) {
                throw new BusinessException("应收 " + recv.get("receivable_code") + " 未开票余额只有 "
                        + invoiceable + " 元，不能开 " + amount + " 元");
            }
            if (projectId == null) projectId = lng(recv.get("project_id"));
            if (contractId == null) contractId = lng(recv.get("contract_id"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("receivableId", receivableId);
            item.put("amount", amount);
            items.add(item);
            total = total.add(amount);
        }
        if (items.isEmpty()) throw new BusinessException("开票明细为空");
        if (projectId == null) throw new BusinessException("无法确定开票项目");

        BigDecimal excl = total.divide(BigDecimal.ONE.add(taxRate), 2, RoundingMode.HALF_UP);
        String invoiceNo = str(params.get("invoiceNo"));
        if (invoiceNo == null || invoiceNo.isBlank()) {
            invoiceNo = nextInvoiceNo();
        }

        Long invoiceId;
        try {
            jdbcTemplate.update("""
                    INSERT INTO rdm_invoice
                      (invoice_no, invoice_type, contract_id, project_id, amount, tax_rate,
                       amount_excl_tax, tax_amount, invoice_date, buyer_name, status, create_by)
                    VALUES (?,?,?,?,?,?,?,?,?,?,'ISSUED',?)
                    """,
                    invoiceNo,
                    str(params.get("invoiceType")) == null ? "SPECIAL" : str(params.get("invoiceType")),
                    contractId, projectId, total, taxRate, excl, total.subtract(excl),
                    invoiceDate, str(params.get("buyerName")), userId);
            invoiceId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        } catch (DuplicateKeyException e) {
            throw new BusinessException("发票号 " + invoiceNo + " 已存在");
        }

        for (Map<String, Object> item : items) {
            Long receivableId = lng(item.get("receivableId"));
            BigDecimal amount = dec(item.get("amount"));
            jdbcTemplate.update(
                    "INSERT INTO rdm_invoice_item (invoice_id, receivable_id, amount) VALUES (?,?,?)",
                    invoiceId, receivableId, amount);
            refreshInvoiced(receivableId);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("invoiceId", invoiceId);
        result.put("invoiceNo", invoiceNo);
        result.put("amount", total);
        result.put("amountExclTax", excl);
        result.put("taxAmount", total.subtract(excl));
        result.put("itemCount", items.size());
        return result;
    }

    /**
     * 作废发票。钱已经收了的发票不能直接作废——那会让"已收款无票"，
     * 必须走红冲流程重开。
     */
    @Transactional(rollbackFor = Exception.class)
    public void voidInvoice(Long userId, Long invoiceId, String reason) {
        Map<String, Object> inv;
        try {
            inv = jdbcTemplate.queryForMap("SELECT * FROM rdm_invoice WHERE invoice_id = ?", invoiceId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("发票不存在：" + invoiceId);
        }
        if ("VOID".equals(str(inv.get("status")))) throw new BusinessException("发票已作废");
        if (reason == null || reason.isBlank()) throw new BusinessException("作废发票必须填写原因");

        List<Map<String, Object>> items = jdbcTemplate.queryForList(
                "SELECT * FROM rdm_invoice_item WHERE invoice_id = ?", invoiceId);
        for (Map<String, Object> it : items) {
            Map<String, Object> recv = jdbcTemplate.queryForMap(
                    "SELECT * FROM rdm_receivable WHERE receivable_id = ?", it.get("receivable_id"));
            if (nz(dec(recv.get("received_amount"))).compareTo(BigDecimal.ZERO) > 0) {
                throw new BusinessException("应收 " + recv.get("receivable_code")
                        + " 已收到回款，发票不能直接作废，请走红冲后重开");
            }
        }

        jdbcTemplate.update("""
                UPDATE rdm_invoice SET status = 'VOID', void_reason = ?, void_time = NOW() WHERE invoice_id = ?
                """, reason, invoiceId);
        for (Map<String, Object> it : items) {
            refreshInvoiced(lng(it.get("receivable_id")));
        }
    }

    public List<Map<String, Object>> invoices(Long projectId, String status) {
        StringBuilder sql = new StringBuilder("""
                SELECT i.invoice_id, i.invoice_no, i.invoice_type, i.contract_id, i.project_id,
                       p.project_name, i.amount, i.tax_rate, i.amount_excl_tax, i.tax_amount,
                       i.invoice_date, i.buyer_name, i.status, i.void_reason, i.void_time, i.create_time,
                       (SELECT COUNT(*) FROM rdm_invoice_item it WHERE it.invoice_id = i.invoice_id) AS item_count
                FROM rdm_invoice i LEFT JOIN rdm_project p ON p.project_id = i.project_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) {
            sql.append(" AND i.project_id = ?");
            args.add(projectId);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND i.status = ?");
            args.add(status);
        }
        sql.append(" ORDER BY i.invoice_date DESC, i.invoice_id DESC");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            r.put("statusText", switch (String.valueOf(r.get("status"))) {
                case "ISSUED" -> "已开具";
                case "VOID" -> "已作废";
                default -> "草稿";
            });
            r.put("typeText", "SPECIAL".equals(str(r.get("invoice_type"))) ? "专用发票" : "普通发票");
        }
        return rows;
    }

    public List<Map<String, Object>> invoiceItems(Long invoiceId) {
        return jdbcTemplate.queryForList("""
                SELECT it.item_id, it.receivable_id, it.amount,
                       r.receivable_code, r.receivable_type, r.due_date, r.amount AS receivable_amount
                FROM rdm_invoice_item it
                JOIN rdm_receivable r ON r.receivable_id = it.receivable_id
                WHERE it.invoice_id = ?
                """, invoiceId);
    }

    /* ==================== 回款核销 ==================== */

    /** 待核销回款：已到账但还没冲完应收的资金流水 */
    public List<Map<String, Object>> pendingFunds() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT f.fund_id, f.fund_code, f.project_id, p.project_name, f.contract_id,
                       f.fund_type, f.amount, f.actual_date,
                       IFNULL((SELECT SUM(w.amount) FROM rdm_receipt_writeoff w
                               WHERE w.fund_id = f.fund_id), 0) AS written_off,
                       f.amount - IFNULL((SELECT SUM(w.amount) FROM rdm_receipt_writeoff w
                                          WHERE w.fund_id = f.fund_id), 0) AS pending_amount
                FROM rdm_fund f LEFT JOIN rdm_project p ON p.project_id = f.project_id
                WHERE f.direction = 'IN' AND f.status = 'RECEIVED'
                  AND f.amount > IFNULL((SELECT SUM(w.amount) FROM rdm_receipt_writeoff w
                                         WHERE w.fund_id = f.fund_id), 0)
                ORDER BY f.actual_date DESC
                """);
        for (Map<String, Object> r : rows) {
            r.put("typeText", typeText(str(r.get("fund_type"))));
        }
        return rows;
    }

    /**
     * 自动核销：按到期日先进先出，把剩余回款依次冲给最早到期的应收。
     * 冲不完的留在账上叫"预收"，不硬塞。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> autoWriteoff(Long userId, Long fundId) {
        Map<String, Object> fund = requireFund(fundId);
        BigDecimal pending = nz(dec(fund.get("pending")));
        if (pending.compareTo(BigDecimal.ZERO) <= 0) {
            return Map.of("fundId", fundId, "writeoffCount", 0, "writtenOff", BigDecimal.ZERO,
                    "unapplied", BigDecimal.ZERO, "message", "该笔回款已全部核销");
        }

        List<Map<String, Object>> candidates = jdbcTemplate.queryForList("""
                SELECT receivable_id, receivable_code, amount, received_amount, due_date
                FROM rdm_receivable
                WHERE project_id = ? AND status IN ('OPEN', 'PARTIAL') AND amount > received_amount
                ORDER BY due_date ASC, receivable_id ASC
                """, fund.get("project_id"));

        BigDecimal remaining = pending;
        List<Map<String, Object>> applied = new ArrayList<>();
        for (Map<String, Object> c : candidates) {
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) break;
            BigDecimal outstanding = nz(dec(c.get("amount"))).subtract(nz(dec(c.get("received_amount"))));
            BigDecimal alloc = remaining.min(outstanding);
            if (alloc.compareTo(BigDecimal.ZERO) <= 0) continue;
            jdbcTemplate.update("""
                    INSERT INTO rdm_receipt_writeoff (fund_id, receivable_id, amount, writeoff_date, remark, create_by)
                    VALUES (?,?,?,?, '自动核销', ?)
                    ON DUPLICATE KEY UPDATE amount = amount + VALUES(amount)
                    """, fundId, c.get("receivable_id"), alloc,
                    fund.get("actual_date") == null ? LocalDate.now() : fund.get("actual_date"), userId);
            refreshReceived(lng(c.get("receivable_id")));
            remaining = remaining.subtract(alloc);
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("receivableId", c.get("receivable_id"));
            a.put("receivableCode", c.get("receivable_code"));
            a.put("amount", alloc);
            applied.add(a);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("fundId", fundId);
        result.put("writeoffCount", applied.size());
        result.put("writtenOff", pending.subtract(remaining));
        result.put("unapplied", remaining);
        result.put("details", applied);
        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            result.put("message", "还有 " + remaining + " 元未匹配到应收，已挂预收");
        }
        return result;
    }

    /**
     * 手工核销：指定哪笔钱冲哪张应收，允许部分核销。
     * 两道校验——核销总额不能超过这笔回款，单张应收不能超出未收余额。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> manualWriteoff(Long userId, Map<String, Object> params) {
        Long fundId = lng(params.get("fundId"));
        if (fundId == null) throw new BusinessException("请选择回款单");
        Map<String, Object> fund = requireFund(fundId);
        BigDecimal pending = nz(dec(fund.get("pending")));

        Object itemsObj = params.get("items");
        if (!(itemsObj instanceof List<?> rawItems) || rawItems.isEmpty()) {
            throw new BusinessException("请填写核销明细");
        }

        BigDecimal sum = BigDecimal.ZERO;
        List<Map<String, Object>> normalized = new ArrayList<>();
        for (Object o : rawItems) {
            if (!(o instanceof Map<?, ?> m)) continue;
            Long receivableId = lng(m.get("receivableId"));
            BigDecimal amount = nz(dec(m.get("amount")));
            if (receivableId == null || amount.compareTo(BigDecimal.ZERO) <= 0) continue;

            Map<String, Object> recv = jdbcTemplate.queryForMap(
                    "SELECT * FROM rdm_receivable WHERE receivable_id = ?", receivableId);
            if (!"OPEN".equals(str(recv.get("status"))) && !"PARTIAL".equals(str(recv.get("status")))) {
                throw new BusinessException("应收 " + recv.get("receivable_code") + " 已结清或已作废");
            }
            BigDecimal outstanding = nz(dec(recv.get("amount"))).subtract(nz(dec(recv.get("received_amount"))));
            if (amount.compareTo(outstanding) > 0) {
                throw new BusinessException("应收 " + recv.get("receivable_code") + " 未收余额只有 "
                        + outstanding + " 元，不能核销 " + amount + " 元");
            }
            sum = sum.add(amount);
            Map<String, Object> n = new LinkedHashMap<>();
            n.put("receivableId", receivableId);
            n.put("amount", amount);
            normalized.add(n);
        }
        if (normalized.isEmpty()) throw new BusinessException("核销明细为空");
        if (sum.compareTo(pending) > 0) {
            throw new BusinessException("核销合计 " + sum + " 元超过这笔回款的可核销金额 " + pending + " 元");
        }

        for (Map<String, Object> n : normalized) {
            jdbcTemplate.update("""
                    INSERT INTO rdm_receipt_writeoff (fund_id, receivable_id, amount, writeoff_date, remark, create_by)
                    VALUES (?,?,?,?, '手工核销', ?)
                    ON DUPLICATE KEY UPDATE amount = amount + VALUES(amount)
                    """, fundId, n.get("receivableId"), n.get("amount"),
                    fund.get("actual_date") == null ? LocalDate.now() : fund.get("actual_date"), userId);
            refreshReceived(lng(n.get("receivableId")));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("fundId", fundId);
        result.put("writtenOff", sum);
        result.put("unapplied", pending.subtract(sum));
        return result;
    }

    public List<Map<String, Object>> writeoffDetails(Long receivableId) {
        return jdbcTemplate.queryForList("""
                SELECT w.writeoff_id, w.fund_id, w.amount, w.writeoff_date, w.remark,
                       f.fund_code, u.user_realname AS operator
                FROM rdm_receipt_writeoff w
                LEFT JOIN rdm_fund f ON f.fund_id = w.fund_id
                LEFT JOIN aoa_user u ON u.user_id = w.create_by
                WHERE w.receivable_id = ? ORDER BY w.writeoff_date DESC
                """, receivableId);
    }

    private Map<String, Object> requireFund(Long fundId) {
        try {
            Map<String, Object> fund = jdbcTemplate.queryForMap("""
                    SELECT f.*, IFNULL((SELECT SUM(w.amount) FROM rdm_receipt_writeoff w
                                        WHERE w.fund_id = f.fund_id), 0) AS written,
                           f.amount - IFNULL((SELECT SUM(w.amount) FROM rdm_receipt_writeoff w
                                              WHERE w.fund_id = f.fund_id), 0) AS pending
                    FROM rdm_fund f WHERE f.fund_id = ?
                    """, fundId);
            if (!"IN".equals(str(fund.get("direction")))) throw new BusinessException("只有收款才能核销");
            if (!"RECEIVED".equals(str(fund.get("status")))) throw new BusinessException("该笔款项尚未到账，不能核销");
            return fund;
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessException("回款记录不存在：" + fundId);
        }
    }

    /* ==================== 账龄 / 催收 / 预测 ==================== */

    /** 账龄分析：分档金额 + 坏账准备（质保金按更低比例计提） */
    public Map<String, Object> aging() {
        List<Map<String, Object>> policies = policies();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT receivable_id, receivable_type, amount - received_amount AS outstanding,
                       DATEDIFF(CURDATE(), due_date) AS overdue_days
                FROM rdm_receivable
                WHERE status IN ('OPEN', 'PARTIAL') AND amount > received_amount
                """);

        BigDecimal provisionTotal = BigDecimal.ZERO;
        BigDecimal outstandingTotal = BigDecimal.ZERO;
        Map<String, Map<String, Object>> bucketMap = new LinkedHashMap<>();
        for (Map<String, Object> p : policies) {
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("bucketName", p.get("bucket_name"));
            b.put("daysFrom", p.get("days_from"));
            b.put("daysTo", p.get("days_to"));
            b.put("provisionRate", dec(p.get("provision_rate")));
            b.put("amount", BigDecimal.ZERO);
            b.put("provision", BigDecimal.ZERO);
            b.put("count", 0);
            bucketMap.put(String.valueOf(p.get("bucket_name")), b);
        }

        for (Map<String, Object> r : rows) {
            int days = r.get("overdue_days") == null ? 0 : ((Number) r.get("overdue_days")).intValue();
            BigDecimal amount = nz(dec(r.get("outstanding")));
            Map<String, Object> policy = bucketOf(days, policies);
            String key = String.valueOf(policy.get("bucket_name"));
            Map<String, Object> bucket = bucketMap.get(key);
            if (bucket == null) continue;

            BigDecimal rate = dec(policy.get("provision_rate"));
            if ("RETENTION".equals(str(r.get("receivable_type"))) && policy.get("retention_rate") != null) {
                rate = dec(policy.get("retention_rate"));
            }
            BigDecimal provision = amount.multiply(nz(rate)).setScale(2, RoundingMode.HALF_UP);
            bucket.put("amount", nz(dec(bucket.get("amount"))).add(amount));
            bucket.put("provision", nz(dec(bucket.get("provision"))).add(provision));
            bucket.put("count", ((Number) bucket.get("count")).intValue() + 1);
            provisionTotal = provisionTotal.add(provision);
            outstandingTotal = outstandingTotal.add(amount);
        }

        List<Map<String, Object>> buckets = new ArrayList<>(bucketMap.values());
        for (Map<String, Object> b : buckets) {
            BigDecimal amt = nz(dec(b.get("amount")));
            b.put("ratio", outstandingTotal.compareTo(BigDecimal.ZERO) > 0
                    ? amt.divide(outstandingTotal, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("buckets", buckets);
        data.put("outstanding", outstandingTotal);
        data.put("provisionTotal", provisionTotal);
        data.put("provisionRatio", outstandingTotal.compareTo(BigDecimal.ZERO) > 0
                ? provisionTotal.divide(outstandingTotal, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
        data.put("count", rows.size());
        return data;
    }

    /**
     * 催收清单：按"逾期天数 × 未收金额"排优先级。
     * 排序逻辑本身就是要回答"先追哪一笔"。
     */
    public List<Map<String, Object>> dunning() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT r.receivable_id, r.receivable_code, r.project_id, p.project_name, r.receivable_type,
                       r.amount, r.received_amount, r.amount - r.received_amount AS outstanding,
                       r.due_date, DATEDIFF(CURDATE(), r.due_date) AS overdue_days,
                       r.invoiced_amount, r.contract_id
                FROM rdm_receivable r LEFT JOIN rdm_project p ON p.project_id = r.project_id
                WHERE r.status IN ('OPEN', 'PARTIAL') AND r.due_date < CURDATE()
                ORDER BY (DATEDIFF(CURDATE(), r.due_date) * (r.amount - r.received_amount)) DESC
                """);
        for (Map<String, Object> r : rows) {
            int days = ((Number) r.get("overdue_days")).intValue();
            BigDecimal outstanding = nz(dec(r.get("outstanding")));
            r.put("typeText", typeText(str(r.get("receivable_type"))));
            r.put("priority", days > 60 ? "HIGH" : days > 30 ? "MEDIUM" : "LOW");
            r.put("priorityText", days > 60 ? "高" : days > 30 ? "中" : "低");
            r.put("action", "未开票".equals(invoiceState(r))
                    ? "先开票再催款" : "联系业主确认付款计划");
        }
        return rows;
    }

    private String invoiceState(Map<String, Object> r) {
        BigDecimal invoiced = nz(dec(r.get("invoiced_amount")));
        return invoiced.compareTo(BigDecimal.ZERO) <= 0 ? "未开票" : "已开票";
    }

    /** 未来 N 周现金流预测：按到期日把未收金额排到周 */
    public Map<String, Object> forecast(int weeks) {
        if (weeks <= 0 || weeks > 52) weeks = 8;
        LocalDate today = LocalDate.now();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT receivable_id, amount - received_amount AS outstanding, due_date
                FROM rdm_receivable
                WHERE status IN ('OPEN', 'PARTIAL') AND amount > received_amount
                """);

        List<Map<String, Object>> buckets = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (int i = 0; i < weeks; i++) {
            LocalDate from = today.plusWeeks(i);
            LocalDate to = from.plusWeeks(1).minusDays(1);
            String label = (i == 0 ? "本周" : from.getMonthValue() + "/" + from.getDayOfMonth());
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("label", label);
            b.put("from", from.toString());
            b.put("to", to.toString());
            b.put("amount", BigDecimal.ZERO);
            b.put("count", 0);
            buckets.add(b);
        }
        /* 已逾期的钱算在"本周"，因为它本来就该到了 */
        Map<String, Object> first = buckets.get(0);
        for (Map<String, Object> r : rows) {
            LocalDate due = date(r.get("due_date"));
            if (due == null) continue;
            BigDecimal amount = nz(dec(r.get("outstanding")));
            int idx = 0;
            if (due.isAfter(today)) {
                long days = java.time.temporal.ChronoUnit.DAYS.between(today, due);
                idx = (int) (days / 7);
                if (idx >= weeks) continue;
            }
            Map<String, Object> b = buckets.get(idx);
            b.put("amount", nz(dec(b.get("amount"))).add(amount));
            b.put("count", ((Number) b.get("count")).intValue() + 1);
            total = total.add(amount);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("buckets", buckets);
        data.put("total", total);
        data.put("overdueIncluded", first.get("amount"));
        return data;
    }

    /* ==================== 内部工具 ==================== */

    /** 余额从明细重算，避免增量加法漂移 */
    private void refreshReceived(Long receivableId) {
        jdbcTemplate.update("""
                UPDATE rdm_receivable r
                SET r.received_amount = (SELECT IFNULL(SUM(w.amount), 0) FROM rdm_receipt_writeoff w
                                         WHERE w.receivable_id = r.receivable_id),
                    r.status = CASE
                      WHEN (SELECT IFNULL(SUM(w.amount), 0) FROM rdm_receipt_writeoff w
                            WHERE w.receivable_id = r.receivable_id) <= 0 THEN 'OPEN'
                      WHEN (SELECT IFNULL(SUM(w.amount), 0) FROM rdm_receipt_writeoff w
                            WHERE w.receivable_id = r.receivable_id) >= r.amount THEN 'SETTLED'
                      ELSE 'PARTIAL' END
                WHERE r.receivable_id = ? AND r.status <> 'CANCELLED'
                """, receivableId);
    }

    private void refreshInvoiced(Long receivableId) {
        jdbcTemplate.update("""
                UPDATE rdm_receivable r
                SET r.invoiced_amount = (SELECT IFNULL(SUM(it.amount), 0) FROM rdm_invoice_item it
                                         JOIN rdm_invoice i ON i.invoice_id = it.invoice_id AND i.status = 'ISSUED'
                                         WHERE it.receivable_id = r.receivable_id)
                WHERE r.receivable_id = ?
                """, receivableId);
    }

    private List<Map<String, Object>> policies() {
        return jdbcTemplate.queryForList("SELECT * FROM rdm_bad_debt_policy ORDER BY sort_order");
    }

    /** 按逾期天数命中的账龄档；负数为未到期 */
    private Map<String, Object> bucketOf(int days, List<Map<String, Object>> policies) {
        for (Map<String, Object> p : policies) {
            int from = ((Number) p.get("days_from")).intValue();
            Object toObj = p.get("days_to");
            int to = toObj == null ? Integer.MAX_VALUE : ((Number) toObj).intValue();
            if (days >= from && days <= to) return p;
        }
        return policies.isEmpty() ? Map.of("bucket_name", "未分档", "provision_rate", 0) : policies.get(0);
    }

    private String nextInvoiceNo() {
        String year = String.valueOf(LocalDate.now().getYear());
        String prefix = "FP" + year + "-";
        Integer max = jdbcTemplate.queryForObject(
                "SELECT IFNULL(MAX(CAST(SUBSTRING(invoice_no, 8) AS UNSIGNED)), 0) FROM rdm_invoice WHERE invoice_no LIKE CONCAT(?, '%')",
                Integer.class, prefix);
        return prefix + String.format("%04d", (max == null ? 0 : max) + 1);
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
