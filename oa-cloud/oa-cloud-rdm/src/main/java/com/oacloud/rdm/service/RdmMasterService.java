package com.oacloud.rdm.service;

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
 * 主数据：往来单位（业主/分包/供应商/租赁商）、物料、成本科目。
 * 主数据先行是整套工程业务的基础。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmMasterService {

    private final JdbcTemplate jdbcTemplate;

    /* ==================== 往来单位 ==================== */

    public List<Map<String, Object>> partners(String type, String keyword) {
        StringBuilder sql = new StringBuilder(
                "SELECT partner_id, partner_code, partner_name, partner_type, credit_code, contact, phone, address, status " +
                        "FROM rdm_partner WHERE status = 1");
        java.util.List<Object> args = new java.util.ArrayList<>();
        if (type != null && !type.isBlank()) {
            sql.append(" AND partner_type = ?");
            args.add(type);
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (partner_name LIKE ? OR partner_code LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY partner_id");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createPartner(Map<String, Object> p, Long userId) {
        String code = jdbcTemplate.queryForObject(
                "SELECT CONCAT('PT', LPAD(IFNULL(MAX(partner_id),0)+1, 3, '0')) FROM rdm_partner", String.class);
        jdbcTemplate.update(
                "INSERT INTO rdm_partner (partner_code, partner_name, partner_type, credit_code, contact, phone, address, bank_info, status, create_by) " +
                        "VALUES (?,?,?,?,?,?,?,?,1,?)",
                code, str(p.get("partnerName")), str(p.get("partnerType")), str(p.get("creditCode")),
                str(p.get("contact")), str(p.get("phone")), str(p.get("address")), str(p.get("bankInfo")), userId);
        return jdbcTemplate.queryForObject("SELECT partner_id FROM rdm_partner WHERE partner_code = ?", Long.class, code);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updatePartner(Long id, Map<String, Object> p) {
        jdbcTemplate.update(
                "UPDATE rdm_partner SET partner_name = IFNULL(?, partner_name), partner_type = IFNULL(?, partner_type), " +
                        "credit_code = IFNULL(?, credit_code), contact = IFNULL(?, contact), phone = IFNULL(?, phone), " +
                        "address = IFNULL(?, address), bank_info = IFNULL(?, bank_info) WHERE partner_id = ?",
                str(p.get("partnerName")), str(p.get("partnerType")), str(p.get("creditCode")),
                str(p.get("contact")), str(p.get("phone")), str(p.get("address")), str(p.get("bankInfo")), id);
    }

    /* ==================== 成本科目 ==================== */

    public List<Map<String, Object>> subjects() {
        return jdbcTemplate.queryForList(
                "SELECT subject_id, subject_code, subject_name, parent_id, sort_order FROM rdm_cost_subject " +
                        "WHERE status = 1 ORDER BY sort_order, subject_id");
    }

    /* ==================== 工具 ==================== */

    public Map<String, Object> options() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("partnerTypes", List.of(
                Map.of("value", "CUSTOMER", "label", "客户/甲方"),
                Map.of("value", "SUPPLIER", "label", "供应商"),
                Map.of("value", "OUTSOURCE", "label", "外包服务商"),
                Map.of("value", "PARTNER", "label", "生态合作伙伴")));
        m.put("projectTypes", List.of(
                Map.of("value", "PRODUCT", "label", "产品研发"),
                Map.of("value", "WEB", "label", "Web系统"),
                Map.of("value", "APP", "label", "移动APP"),
                Map.of("value", "AI", "label", "AI平台"),
                Map.of("value", "DATA", "label", "数据中台"),
                Map.of("value", "EMBEDDED", "label", "嵌入式")));
        m.put("projectCategories", List.of(
                Map.of("value", "NEW_PRODUCT", "label", "新产品研发"),
                Map.of("value", "TECH_UPGRADE", "label", "技术改造升级"),
                Map.of("value", "RESEARCH", "label", "预研课题"),
                Map.of("value", "INFORMATIZATION", "label", "信息化建设"),
                Map.of("value", "CUSTOM", "label", "定制开发")));
        m.put("portfolios", List.of(
                Map.of("value", "PF-SMART", "label", "智慧城市项目集"),
                Map.of("value", "PF-DIGITAL", "label", "企业数字化项目集"),
                Map.of("value", "PF-AI", "label", "AI创新项目集"),
                Map.of("value", "PF-OPS", "label", "运维服务项目集")));
        m.put("projectStatus", List.of(
                Map.of("value", "LEAD", "label", "需求线索"),
                Map.of("value", "BIDDING", "label", "方案评估"),
                Map.of("value", "WON", "label", "已立项未启动"),
                Map.of("value", "SIGNED", "label", "已排期"),
                Map.of("value", "ACTIVE", "label", "开发中"),
                Map.of("value", "SUSPENDED", "label", "已暂停"),
                Map.of("value", "DONE", "label", "已交付"),
                Map.of("value", "SETTLING", "label", "验收中"),
                Map.of("value", "CLOSED", "label", "已结项"),
                Map.of("value", "ARCHIVED", "label", "已归档")));
        m.put("requirementTypes", List.of(
                Map.of("value", "FUNC", "label", "功能需求"),
                Map.of("value", "PERF", "label", "性能需求"),
                Map.of("value", "TECH", "label", "技术需求"),
                Map.of("value", "INTERFACE", "label", "接口需求")));
        m.put("bugSeverity", List.of(
                Map.of("value", "BLOCKER", "label", "致命"),
                Map.of("value", "MAJOR", "label", "严重"),
                Map.of("value", "MINOR", "label", "一般"),
                Map.of("value", "TRIVIAL", "label", "轻微")));
        m.put("contractTypes", List.of(
                Map.of("value", "SOFTWARE", "label", "软件开发合同"),
                Map.of("value", "SALE", "label", "产品销售合同"),
                Map.of("value", "MAINTENANCE", "label", "运维服务合同"),
                Map.of("value", "OUTSOURCE", "label", "外包采购合同")));
        m.put("changeTypes", List.of(
                Map.of("value", "SCOPE", "label", "范围变更"),
                Map.of("value", "SCHEDULE", "label", "进度变更"),
                Map.of("value", "TECH", "label", "技术方案变更")));
        m.put("fundTypes", List.of(
                Map.of("value", "ADVANCE", "label", "预付款"),
                Map.of("value", "MILESTONE", "label", "里程碑款"),
                Map.of("value", "FINAL", "label", "验收尾款"),
                Map.of("value", "RETENTION", "label", "质保金")));
        m.put("subjects", subjects());
        return m;
    }

    protected String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    protected BigDecimal dec(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        try {
            return new BigDecimal(String.valueOf(o));
        } catch (Exception e) {
            return null;
        }
    }
}
