package com.oacloud.rdm.service;

import com.alibaba.fastjson2.JSON;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmCode;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 合同、签证变更、计量结算、资金收付。
 *
 * <p>工程业务的「钱」主线：合同 → 计量 → 签证 → 结算 → 收付款 → 成本归集。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmContractService {

    /** 分包费科目（rdm_cost_subject.subject_id），分包结算确认时自动归集成本 */
    private static final Long SUBJECT_SUBCONTRACT = 4L;

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final RdmCode code;

    /* ==================== 合同 ==================== */

    public List<Map<String, Object>> contracts(Long userId, Long projectId, String type, String status) {
        StringBuilder sql = new StringBuilder("""
                SELECT c.*, pa.partner_name, p.project_name, p.project_code,
                       DATEDIFF(c.end_date, CURDATE()) AS due_days
                FROM rdm_contract c
                LEFT JOIN rdm_partner pa ON pa.partner_id = c.partner_id
                LEFT JOIN rdm_project p ON p.project_id = c.project_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) {
            sql.append(" AND c.project_id = ?");
            args.add(projectId);
        } else {
            var ids = scope.visibleProjectIds(userId);
            if (ids.isEmpty()) return List.of();
            sql.append(" AND c.project_id IN (").append(placeholders(ids.size())).append(")");
            args.addAll(ids);
        }
        if (type != null && !type.isBlank()) {
            sql.append(" AND c.contract_type = ?");
            args.add(type);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND c.status = ?");
            args.add(status);
        }
        sql.append(" ORDER BY c.contract_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createContract(Long userId, Map<String, Object> p) {
        Long projectId = lng(p.get("projectId"));
        String type = str(p.get("contractType"));
        if (projectId == null || type == null) throw new BusinessException("项目与合同类别不能为空");
        String prefix = switch (type) {
            case "OWNER" -> "HT";
            case "SUBCONTRACT" -> "FB";
            case "PURCHASE" -> "CG";
            default -> "ZL";
        };
        String contractCode = code.next("rdm_contract", "contract_code", prefix, true);
        jdbcTemplate.update("""
                INSERT INTO rdm_contract (contract_code, contract_name, contract_type, project_id, partner_id, amount,
                        sign_date, start_date, end_date, payment_terms, status, file_ids, remark, create_by)
                VALUES (?,?,?,?,?,?,?,?,?,?,'DRAFT',?,?,?)
                """, contractCode, str(p.get("contractName")), type, projectId, lng(p.get("partnerId")),
                dec(p.get("amount")), str(p.get("signDate")), str(p.get("startDate")), str(p.get("endDate")),
                str(p.get("paymentTerms")), str(p.get("fileIds")), str(p.get("remark")), userId);
        return jdbcTemplate.queryForObject("SELECT contract_id FROM rdm_contract WHERE contract_code = ?", Long.class, contractCode);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateContract(Map<String, Object> p) {
        Long id = lng(p.get("contractId"));
        if (id == null) throw new BusinessException("合同ID不能为空");
        jdbcTemplate.update("""
                UPDATE rdm_contract SET contract_name = IFNULL(?, contract_name), partner_id = IFNULL(?, partner_id),
                       amount = IFNULL(?, amount), sign_date = IFNULL(?, sign_date), start_date = IFNULL(?, start_date),
                       end_date = IFNULL(?, end_date), payment_terms = IFNULL(?, payment_terms),
                       status = IFNULL(?, status), file_ids = IFNULL(?, file_ids), remark = IFNULL(?, remark)
                WHERE contract_id = ?
                """, str(p.get("contractName")), lng(p.get("partnerId")), dec(p.get("amount")),
                str(p.get("signDate")), str(p.get("startDate")), str(p.get("endDate")),
                str(p.get("paymentTerms")), str(p.get("status")), str(p.get("fileIds")), str(p.get("remark")), id);
    }

    /** 审批通过：合同生效 */
    @Transactional(rollbackFor = Exception.class)
    public void activate(Long contractId) {
        jdbcTemplate.update("UPDATE rdm_contract SET status = 'ACTIVE' WHERE contract_id = ?", contractId);
        // 收入合同生效即刷新项目合同额
        Map<String, Object> c = jdbcTemplate.queryForMap("SELECT * FROM rdm_contract WHERE contract_id = ?", contractId);
        if ("OWNER".equals(String.valueOf(c.get("contract_type")))) {
            jdbcTemplate.update("UPDATE rdm_project SET contract_amount = ? WHERE project_id = ?",
                    c.get("amount"), c.get("project_id"));
        }
    }



    /* ==================== 资金 ==================== */

    public List<Map<String, Object>> funds(Long userId, Long projectId, String direction, String status) {
        StringBuilder sql = new StringBuilder("""
                SELECT f.*, p.project_name, c.contract_name, pa.partner_name AS payee_name,
                       DATEDIFF(f.planned_date, CURDATE()) AS due_days
                FROM rdm_fund f
                LEFT JOIN rdm_project p ON p.project_id = f.project_id
                LEFT JOIN rdm_contract c ON c.contract_id = f.contract_id
                LEFT JOIN rdm_partner pa ON pa.partner_id = c.partner_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        var visible = scope.visibleProjectIds(userId);
        if (visible.isEmpty()) return List.of();
        if (projectId != null) {
            // 指定项目也要过可见性：否则前端改个 ID 就能看别的项目资金
            if (!visible.contains(projectId)) return List.of();
            sql.append(" AND f.project_id = ?");
            args.add(projectId);
        } else {
            sql.append(" AND f.project_id IN (").append(placeholders(visible.size())).append(")");
            args.addAll(visible);
        }
        if (direction != null && !direction.isBlank()) {
            sql.append(" AND f.direction = ?");
            args.add(direction);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND f.status = ?");
            args.add(status);
        }
        sql.append(" ORDER BY f.planned_date IS NULL, f.planned_date, f.fund_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createFund(Long userId, Map<String, Object> p) {
        String fundCode = code.next("rdm_fund", "fund_code", "ZJ", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date,
                        status, bank_account, remark, create_by)
                VALUES (?,?,?,?,?,?,?,'PLANNED',?,?,?)
                """, fundCode, lng(p.get("projectId")), lng(p.get("contractId")), str(p.get("direction")),
                str(p.get("fundType")), dec(p.get("amount")), str(p.get("plannedDate")),
                str(p.get("bankAccount")), str(p.get("remark")), userId);
        return jdbcTemplate.queryForObject("SELECT fund_id FROM rdm_fund WHERE fund_code = ?", Long.class, fundCode);
    }

    /** 付款执行：OUT 记为 PAID，IN 记为 RECEIVED */
    @Transactional(rollbackFor = Exception.class)
    public void markFundPaid(Long fundId) {
        String dir = jdbcTemplate.queryForObject("SELECT direction FROM rdm_fund WHERE fund_id = ?", String.class, fundId);
        jdbcTemplate.update("UPDATE rdm_fund SET status = ?, actual_date = CURDATE() WHERE fund_id = ?",
                "IN".equals(dir) ? "RECEIVED" : "PAID", fundId);
    }

    /**
     * 资金概览：应收/已收/应付/已付。
     *
     * <p>口径必须和台账一致——都按当前用户可见项目算。
     * 早先这里不加任何过滤，于是出现「统计卡 217 万、表格却空」的怪象：
     * 数字是全公司的，列表是零条。</p>
     */
    public Map<String, Object> fundSummary(Long userId, Long projectId) {
        var visible = scope.visibleProjectIds(userId);
        List<Long> ids;
        if (projectId == null) {
            ids = new ArrayList<>(visible);
        } else if (visible.contains(projectId)) {
            ids = List.of(projectId);
        } else {
            ids = List.of();
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("received", sum(ids, "IN", "'RECEIVED'"));
        m.put("receivable", sum(ids, "IN", "'PLANNED','APPROVING'"));
        m.put("paid", sum(ids, "OUT", "'PAID'"));
        m.put("payable", sum(ids, "OUT", "'PLANNED','APPROVING'"));
        return m;
    }

    private BigDecimal sum(List<Long> projectIds, String direction, String statusList) {
        if (projectIds == null || projectIds.isEmpty()) return BigDecimal.ZERO;
        String sql = "SELECT IFNULL(SUM(amount),0) FROM rdm_fund WHERE direction = ? AND status IN (" + statusList + ") "
                + "AND project_id IN (" + placeholders(projectIds.size()) + ")";
        List<Object> args = new ArrayList<>();
        args.add(direction);
        args.addAll(projectIds);
        BigDecimal v = jdbcTemplate.queryForObject(sql, BigDecimal.class, args.toArray());
        return v == null ? BigDecimal.ZERO : v;
    }

    /* ==================== 成本归集 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public void writeLedger(Long projectId, Long subjectId, BigDecimal amount, String sourceType, Long sourceId) {
        if (projectId == null || subjectId == null || amount == null || amount.signum() == 0) return;
        jdbcTemplate.update("""
                INSERT INTO rdm_cost_ledger (project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark)
                VALUES (?,?,?,?,?,CURDATE(),0,?)
                """, projectId, subjectId, amount, sourceType, sourceId, sourceType);
    }

    /** 成本流水列表 */
    public List<Map<String, Object>> ledger(Long projectId, Long subjectId) {
        StringBuilder sql = new StringBuilder("""
                SELECT l.*, s.subject_name FROM rdm_cost_ledger l
                LEFT JOIN rdm_cost_subject s ON s.subject_id = l.subject_id
                WHERE l.project_id = ?
                """);
        List<Object> args = new ArrayList<>();
        args.add(projectId);
        if (subjectId != null) {
            sql.append(" AND l.subject_id = ?");
            args.add(subjectId);
        }
        sql.append(" ORDER BY l.occur_date DESC, l.ledger_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    /** 到期提醒：合同到期 / 应收未收，天数由后端算 */
    public List<Map<String, Object>> reminders(Long userId) {
        var ids = scope.visibleProjectIds(userId);
        if (ids.isEmpty()) return List.of();
        return jdbcTemplate.queryForList("""
                SELECT 'CONTRACT_DUE' AS type, c.contract_id AS ref_id, c.contract_name AS title,
                       c.end_date AS due_date, DATEDIFF(c.end_date, CURDATE()) AS days_left, p.project_name
                FROM rdm_contract c JOIN rdm_project p ON p.project_id = c.project_id
                WHERE c.project_id IN (%s) AND c.status = 'ACTIVE' AND c.end_date IS NOT NULL
                  AND c.end_date BETWEEN CURDATE() AND DATE_ADD(CURDATE(), INTERVAL 30 DAY)
                UNION ALL
                SELECT 'RECEIVABLE' AS type, f.fund_id AS ref_id, CONCAT(p.project_name, ' ', f.fund_type) AS title,
                       f.planned_date AS due_date, DATEDIFF(f.planned_date, CURDATE()) AS days_left, p.project_name
                FROM rdm_fund f JOIN rdm_project p ON p.project_id = f.project_id
                WHERE f.project_id IN (%s) AND f.direction = 'IN' AND f.status IN ('PLANNED','APPROVING')
                  AND f.planned_date IS NOT NULL AND f.planned_date <= DATE_ADD(CURDATE(), INTERVAL 15 DAY)
                ORDER BY due_date
                """.formatted(placeholders(ids.size()), placeholders(ids.size())), concat(ids, ids).toArray());
    }

    /* ==================== 工具 ==================== */

    private List<Object> concat(java.util.Collection<Long> a, java.util.Collection<Long> b) {
        List<Object> list = new ArrayList<>(a);
        list.addAll(b);
        return list;
    }

    public String placeholders(int n) {
        return String.join(",", java.util.Collections.nCopies(n, "?"));
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private Long lng(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        return Long.valueOf(String.valueOf(o));
    }

    private BigDecimal dec(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        try {
            return new BigDecimal(String.valueOf(o));
        } catch (Exception e) {
            return null;
        }
    }

    public LocalDate today() {
        return LocalDate.now();
    }
}
