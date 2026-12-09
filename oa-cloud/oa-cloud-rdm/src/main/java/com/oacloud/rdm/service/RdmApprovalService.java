package com.oacloud.rdm.service;

import com.alibaba.fastjson2.JSON;
import com.oacloud.api.process.ProcessClient;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import com.oacloud.rdm.support.RdmCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 审批总线：把工程业务单据接到统一流程引擎上。
 *
 * <p>两类动作：</p>
 * <ul>
 *   <li>{@link #start}：创建单据（aoa_biz_form）+ 启动流程（process_type 来自 aoa_biz_form_meta）；</li>
 *   <li>{@link #sync}：对账回调。流程终审后由本服务主动同步结果并触发业务生效动作
 *       （采用惰性对账而非强依赖回调，避免流程服务改造带来的耦合风险）。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmApprovalService {

    private final JdbcTemplate jdbcTemplate;
    private final ProcessClient processClient;
    private final RdmCode code;
    private final RdmSetupService setupService;
    private final RdmContractService contractService;
    private final RdmWeeklyService weeklyService;
    private final RdmRequirementService requirementService;
    private final RdmRequirementChangeService requirementChangeService;

    /** 已通过：status_key 3 已通过 / 5 已完成；已拒绝：4 */
    private static final List<String> APPROVED = List.of("3", "5", "APPROVED", "COMPLETED", "FINISHED");
    private static final List<String> REJECTED = List.of("4", "REJECTED");

    /**
     * 发起审批
     *
     * @param bizType  单据类型（已注册在 aoa_biz_form_meta）
     * @param userId   申请人
     * @param params   业务字段（projectId / title / amount / formData）
     */
    /**
     * 注意：不开启事务。单据必须先提交，流程服务才能回写同一行
     * （放在事务里会让流程侧卡在本事务行锁上，直到 Communications link failure）。
     */
    public Map<String, Object> start(String bizType, Long userId, Map<String, Object> params) {
        Map<String, Object> meta = jdbcTemplate.queryForMap(
                "SELECT * FROM aoa_biz_form_meta WHERE biz_type = ? AND status = 1", bizType);
        Long projectId = params.get("projectId") == null ? null : Long.valueOf(String.valueOf(params.get("projectId")));
        String title = params.get("title") == null ? String.valueOf(meta.get("biz_name")) : String.valueOf(params.get("title"));
        BigDecimal amount = params.get("amount") == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(params.get("amount")));

        String bizCode = code.next("aoa_biz_form", "biz_code", String.valueOf(meta.get("code_prefix")), false);
        jdbcTemplate.update("""
                INSERT INTO aoa_biz_form (biz_type, biz_code, title, amount, status, project_id, applicant_id, dept_id, form_data, version, create_by)
                VALUES (?,?,?,'APPROVING',?,?,?,?,?,0,?)
                """, bizType, bizCode, title, amount, projectId, userId,
                jdbcTemplate.queryForObject("SELECT dept_id FROM aoa_user WHERE user_id = ?", Long.class, userId),
                params.get("formData") == null ? null : JSON.toJSONString(params.get("formData")), userId);
        Long bizId = jdbcTemplate.queryForObject("SELECT biz_id FROM aoa_biz_form WHERE biz_code = ?", Long.class, bizCode);

        Map<String, Object> startParams = new LinkedHashMap<>();
        startParams.put("bizType", bizType);
        startParams.put("bizId", bizId);
        startParams.put("projectId", projectId);
        startParams.put("userId", userId);
        startParams.put("title", title);
        startParams.put("amount", amount);
        if (params.get("formData") != null) startParams.put("formData", params.get("formData"));
        R<Map<String, Object>> r;
        try {
            r = processClient.startBizProcess(startParams);
        } catch (Exception e) {
            jdbcTemplate.update("DELETE FROM aoa_biz_form WHERE biz_id = ?", bizId);
            throw e;
        }
        if (r == null || r.getData() == null) {
            jdbcTemplate.update("DELETE FROM aoa_biz_form WHERE biz_id = ?", bizId);
            throw new BusinessException("发起审批失败：" + bizType + (r == null ? "" : "：" + r.getMsg()));
        }

        Long processId = r.getData().get("processId") == null ? null
                : Long.valueOf(String.valueOf(r.getData().get("processId")));
        jdbcTemplate.update("UPDATE aoa_biz_form SET process_id = ? WHERE biz_id = ?", processId, bizId);
        jdbcTemplate.update("INSERT INTO aoa_biz_process_link (biz_type, biz_id, process_id, status) VALUES (?,?,?,'ACTIVE')",
                bizType, bizId, processId);

        // 业务表单记录审批状态
        String bizTable = bizTableOf(bizType);
        if (bizTable != null && params.get("recordId") != null) {
            jdbcTemplate.update("UPDATE " + bizTable + " SET status = 'APPROVING', process_id = ? WHERE " + pkColumnOf(bizTable) + " = ?",
                    processId, Long.valueOf(String.valueOf(params.get("recordId"))));
        }
        Map<String, Object> res = new LinkedHashMap<>(r.getData());
        res.put("bizId", bizId);
        res.put("bizCode", bizCode);
        return res;
    }

    /**
     * 审批结果对账：扫描审批中的单据，按流程终态触发业务生效动作。
     * 在列表/详情查询与定时任务中调用，保证即使回调丢失也不会卡住业务。
     */
    @Transactional(rollbackFor = Exception.class)
    public int sync() {
        List<Map<String, Object>> pending = jdbcTemplate.queryForList(
                "SELECT f.biz_id, f.biz_type, f.process_id, f.project_id, p.status_key " +
                        "FROM aoa_biz_form f JOIN aoa_process p ON p.process_id = f.process_id " +
                        "WHERE f.status = 'APPROVING'");
        int handled = 0;
        for (Map<String, Object> row : pending) {
            String statusKey = String.valueOf(row.get("status_key"));
            String bizType = String.valueOf(row.get("biz_type"));
            Long bizId = ((Number) row.get("biz_id")).longValue();
            if (APPROVED.contains(statusKey)) {
                applyApproved(bizType, bizId);
                jdbcTemplate.update("UPDATE aoa_biz_form SET status = 'APPROVED' WHERE biz_id = ?", bizId);
                handled++;
            } else if (REJECTED.contains(statusKey)) {
                applyRejected(bizType, bizId);
                jdbcTemplate.update("UPDATE aoa_biz_form SET status = 'REJECTED' WHERE biz_id = ?", bizId);
                handled++;
            }
        }
        return handled;
    }

    private void applyApproved(String bizType, Long bizId) {
        switch (bizType) {
            case "rdm_setup" -> {
                Long setupId = formDataLong(bizId, "setupId");
                if (setupId != null) setupService.activate(setupId);
            }
            case "rdm_contract" -> {
                Long contractId = formDataLong(bizId, "contractId");
                if (contractId != null) contractService.activate(contractId);
            }
            case "rdm_fund_pay" -> {
                Long fundId = formDataLong(bizId, "fundId");
                if (fundId != null) contractService.markFundPaid(fundId);
            }
            case "rdm_purchase" -> {
                Long purchaseId = formDataLong(bizId, "purchaseId");
                if (purchaseId != null) jdbcTemplate.update(
                        "UPDATE rdm_purchase SET status = 'APPROVED' WHERE purchase_id = ?", purchaseId);
            }
            case "rdm_weekly" -> {
                Long reportId = formDataLong(bizId, "recordId");
                if (reportId != null) weeklyService.approve(reportId);
            }
            case "rdm_req_review" -> {
                Long requirementId = formDataLong(bizId, "requirementId");
                if (requirementId != null) requirementService.onReviewApproved(requirementId);
            }
            case "rdm_req_change" -> {
                Long changeId = formDataLong(bizId, "changeId");
                if (changeId != null) requirementChangeService.approve(changeId);
            }
            case "ct_contract" -> {
                // 合同起草审批通过：合同生效（签署完成 → 已生效）
                Long contractId = formDataLong(bizId, "recordId");
                if (contractId != null) jdbcTemplate.update(
                        "UPDATE rdm_contract_doc SET status = 'EFFECT' WHERE contract_id = ?", contractId);
            }
            default -> log.debug("无需生效动作的单据类型 {}", bizType);
        }
    }

    private void applyRejected(String bizType, Long bizId) {
        if ("rdm_req_review".equals(bizType)) {
            Long requirementId = formDataLong(bizId, "requirementId");
            if (requirementId != null) requirementService.onReviewRejected(requirementId);
            return;
        }
        if ("rdm_req_change".equals(bizType)) {
            Long changeId = formDataLong(bizId, "changeId");
            if (changeId != null) requirementChangeService.reject(changeId);
            return;
        }
        String bizTable = bizTableOf(bizType);
        if (bizTable == null) return;
        Long recordId = formDataLong(bizId, "recordId");
        if (recordId != null) {
            // 合同起草驳回回到草稿，便于修改后重新提交
            String rejectedStatus = "ct_contract".equals(bizType) ? "DRAFT" : "REJECTED";
            jdbcTemplate.update("UPDATE " + bizTable + " SET status = ? WHERE " + pkColumnOf(bizTable) + " = ?",
                    rejectedStatus, recordId);
        }
        if ("rdm_setup".equals(bizType)) {
            Long setupId = formDataLong(bizId, "setupId");
            if (setupId != null) setupService.reject(setupId);
        }
    }

    /** 已注册的业务单据类型（供前端渲染审批入口） */
    public List<Map<String, Object>> metaList() {
        try {
            return jdbcTemplate.queryForList("SELECT biz_type, biz_name, code_prefix, process_type FROM aoa_biz_form_meta WHERE status = 1");
        } catch (Exception e) {
            return List.of();
        }
    }

    private Long formDataLong(Long bizId, String key) {
        try {
            String json = jdbcTemplate.queryForObject("SELECT form_data FROM aoa_biz_form WHERE biz_id = ?", String.class, bizId);
            if (json == null) return null;
            Map<String, Object> m = JSON.parseObject(json, Map.class);
            Object v = m.get(key);
            return v == null ? null : Long.valueOf(String.valueOf(v));
        } catch (Exception e) {
            return null;
        }
    }

    /** 单据类型 → 业务表名 */
    private String bizTableOf(String bizType) {
        return switch (bizType) {
            case "ct_contract" -> "rdm_contract_doc";
            case "rdm_setup" -> "rdm_project_setup";
            case "rdm_contract" -> "rdm_contract";
            case "rdm_fund_pay" -> "rdm_fund";
            case "rdm_purchase" -> "rdm_purchase";
            case "rdm_weekly" -> "rdm_weekly_report";
            default -> null;
        };
    }

    /** 业务表名 → 主键列名（默认 table_id，历史遗留表有自己的主键名） */
    private String pkColumnOf(String bizTable) {
        return switch (bizTable) {
            case "rdm_contract_doc" -> "contract_id";
            default -> bizTable + "_id";
        };
    }
}
