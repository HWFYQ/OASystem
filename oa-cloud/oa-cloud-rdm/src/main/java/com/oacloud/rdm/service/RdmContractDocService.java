package com.oacloud.rdm.service;

import com.alibaba.fastjson2.JSON;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 合同模块（仿 RuoYi）：合同模板库 + 合同台账/起草。
 *
 * <p>与旧 rdm_contract（项目维度合同）并存：本模块为公司维度合同单据，
 * 支持模板生成正文、合同明细、收付款计划、履约进度。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmContractDocService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmCode code;
    private final RdmApprovalService approvalService;

    /* ==================== 合同模板 ==================== */

    public List<Map<String, Object>> templates(String keyword, String type, String status) {
        StringBuilder sql = new StringBuilder("SELECT * FROM rdm_contract_tpl WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (tpl_name LIKE ? OR tpl_code LIKE ? OR IFNULL(description,'') LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        if (type != null && !type.isBlank()) {
            sql.append(" AND contract_type = ?");
            args.add(type);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND status = ?");
            args.add(status);
        }
        sql.append(" ORDER BY tpl_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    /** 模板类型统计（页签计数） */
    public Map<String, Object> templateStats() {
        Map<String, Object> m = new LinkedHashMap<>();
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM rdm_contract_tpl", Long.class);
        m.put("total", total == null ? 0 : total);
        jdbcTemplate.queryForList("SELECT contract_type t, COUNT(*) c FROM rdm_contract_tpl GROUP BY contract_type")
                .forEach(r -> m.put(String.valueOf(r.get("t")), ((Number) r.get("c")).longValue()));
        return m;
    }

    public Map<String, Object> templateDetail(Long tplId) {
        Map<String, Object> t = jdbcTemplate.queryForMap("SELECT * FROM rdm_contract_tpl WHERE tpl_id = ?", tplId);
        return t;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createTemplate(Long userId, Map<String, Object> p) {
        String tplCode = code.next("rdm_contract_tpl", "tpl_code", "TPL", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_contract_tpl (tpl_code, tpl_name, contract_type, category, version, content, description, create_by)
                VALUES (?,?,?,?,?,?,?,?)
                """, tplCode, req(p.get("tplName"), "模板名称不能为空"), req(p.get("contractType"), "合同类型不能为空"),
                str(p.get("category")), intVal(p.get("version"), 1), str(p.get("content")), str(p.get("description")), userId);
        return jdbcTemplate.queryForObject("SELECT tpl_id FROM rdm_contract_tpl WHERE tpl_code = ?", Long.class, tplCode);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateTemplate(Map<String, Object> p) {
        Long id = lng(p.get("tplId"));
        if (id == null) throw new BusinessException("模板ID不能为空");
        jdbcTemplate.update("""
                UPDATE rdm_contract_tpl SET tpl_name = IFNULL(?, tpl_name), contract_type = IFNULL(?, contract_type),
                       category = IFNULL(?, category), version = IFNULL(?, version),
                       content = IFNULL(?, content), description = IFNULL(?, description),
                       status = IFNULL(?, status)
                WHERE tpl_id = ?
                """, str(p.get("tplName")), str(p.get("contractType")), str(p.get("category")),
                intVal(p.get("version"), null), str(p.get("content")), str(p.get("description")),
                str(p.get("status")), id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteTemplate(Long tplId) {
        Long refs = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM rdm_contract_doc WHERE tpl_id = ?", Long.class, tplId);
        if (refs != null && refs > 0) throw new BusinessException("模板已被合同引用，不能删除，可改为停用");
        jdbcTemplate.update("DELETE FROM rdm_contract_tpl WHERE tpl_id = ?", tplId);
    }

    /* ==================== 合同台账/起草 ==================== */

    public List<Map<String, Object>> docs(String tab, String keyword, String type) {
        StringBuilder sql = new StringBuilder("""
                SELECT d.*, u.user_realname AS owner_name, cu.user_realname AS create_name,
                       (d.end_date < CURDATE() AND d.status NOT IN ('DONE','TERMINATED','ARCHIVED','VOIDED')) AS overdue
                FROM rdm_contract_doc d
                LEFT JOIN aoa_user u ON u.user_id = d.owner_id
                LEFT JOIN aoa_user cu ON cu.user_id = d.create_by
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (tab != null && !tab.isBlank() && !"ALL".equals(tab)) {
            sql.append(" AND d.status = ?");
            args.add(tab);
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (d.contract_name LIKE ? OR d.contract_code LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        if (type != null && !type.isBlank()) {
            sql.append(" AND d.contract_type = ?");
            args.add(type);
        }
        sql.append(" ORDER BY d.contract_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    /** 页签计数 */
    public Map<String, Object> docStats() {
        Map<String, Object> m = new LinkedHashMap<>();
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM rdm_contract_doc", Long.class);
        m.put("total", total == null ? 0 : total);
        jdbcTemplate.queryForList("SELECT status s, COUNT(*) c FROM rdm_contract_doc GROUP BY status")
                .forEach(r -> m.put(String.valueOf(r.get("s")), ((Number) r.get("c")).longValue()));
        return m;
    }

    public Map<String, Object> docDetail(Long contractId) {
        Map<String, Object> d = jdbcTemplate.queryForMap("""
                SELECT d.*, u.user_realname AS owner_name, t.tpl_name
                FROM rdm_contract_doc d
                LEFT JOIN aoa_user u ON u.user_id = d.owner_id
                LEFT JOIN rdm_contract_tpl t ON t.tpl_id = d.tpl_id
                WHERE d.contract_id = ?
                """, contractId);
        parseJson(d, "details_json", "details");
        parseJson(d, "plans_json", "plans");
        parseJson(d, "attachments_json", "attachments");
        return d;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createDoc(Long userId, Map<String, Object> p) {
        String contractCode = code.next("rdm_contract_doc", "contract_code", "HT", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_contract_doc (contract_code, contract_name, contract_type, contract_nature, category,
                        our_party, our_role, partner_id, partner_name, partner_type, credit_code, contact_person,
                        contact_phone, address, amount, currency, sign_date, start_date, end_date, owner_id, remark,
                        source, tpl_id, content, status, details_json, plans_json, attachments_json, create_by)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'DRAFT',?,?,?,?)
                """, contractCode, req(p.get("contractName"), "合同名称不能为空"), str(p.get("contractType")),
                str(p.get("contractNature")), str(p.get("category")), str(p.get("ourParty")), str(p.get("ourRole")),
                lng(p.get("partnerId")), str(p.get("partnerName")), str(p.get("partnerType")), str(p.get("creditCode")),
                str(p.get("contactPerson")), str(p.get("contactPhone")), str(p.get("address")), dec(p.get("amount")),
                str(p.get("currency")) == null ? "CNY" : str(p.get("currency")), str(p.get("signDate")),
                str(p.get("startDate")), str(p.get("endDate")), lng(p.get("ownerId")), str(p.get("remark")),
                str(p.get("source")), lng(p.get("tplId")), str(p.get("content")),
                json(p.get("details")), json(p.get("plans")), json(p.get("attachments")), userId);
        // 模板引用计数 +1
        Long tplId = lng(p.get("tplId"));
        if (tplId != null) jdbcTemplate.update("UPDATE rdm_contract_tpl SET ref_count = ref_count + 1 WHERE tpl_id = ?", tplId);
        return jdbcTemplate.queryForObject("SELECT contract_id FROM rdm_contract_doc WHERE contract_code = ?", Long.class, contractCode);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateDoc(Long contractId, Map<String, Object> p) {
        String status = jdbcTemplate.queryForObject("SELECT status FROM rdm_contract_doc WHERE contract_id = ?", String.class, contractId);
        if (!"DRAFT".equals(status)) throw new BusinessException("仅起草中的合同可编辑");
        jdbcTemplate.update("""
                UPDATE rdm_contract_doc SET contract_name = IFNULL(?, contract_name), contract_type = IFNULL(?, contract_type),
                       contract_nature = IFNULL(?, contract_nature), category = IFNULL(?, category),
                       our_party = IFNULL(?, our_party), our_role = IFNULL(?, our_role),
                       partner_id = IFNULL(?, partner_id), partner_name = IFNULL(?, partner_name),
                       partner_type = IFNULL(?, partner_type), credit_code = IFNULL(?, credit_code),
                       contact_person = IFNULL(?, contact_person), contact_phone = IFNULL(?, contact_phone),
                       address = IFNULL(?, address), amount = IFNULL(?, amount), currency = IFNULL(?, currency),
                       sign_date = IFNULL(?, sign_date), start_date = IFNULL(?, start_date), end_date = IFNULL(?, end_date),
                       owner_id = IFNULL(?, owner_id), remark = IFNULL(?, remark),
                       source = IFNULL(?, source), tpl_id = IFNULL(?, tpl_id), content = IFNULL(?, content),
                       details_json = IFNULL(?, details_json), plans_json = IFNULL(?, plans_json),
                       attachments_json = IFNULL(?, attachments_json)
                WHERE contract_id = ?
                """, str(p.get("contractName")), str(p.get("contractType")), str(p.get("contractNature")),
                str(p.get("category")), str(p.get("ourParty")), str(p.get("ourRole")),
                lng(p.get("partnerId")), str(p.get("partnerName")), str(p.get("partnerType")), str(p.get("creditCode")),
                str(p.get("contactPerson")), str(p.get("contactPhone")), str(p.get("address")), dec(p.get("amount")),
                str(p.get("currency")), str(p.get("signDate")), str(p.get("startDate")), str(p.get("endDate")),
                lng(p.get("ownerId")), str(p.get("remark")), str(p.get("source")), lng(p.get("tplId")), str(p.get("content")),
                json(p.get("details")), json(p.get("plans")), json(p.get("attachments")), contractId);
    }

    /** 提交：起草中 -> 签署中，并发起合同审批流程（部门经理→合约复核→公司领导批准） */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> submitDoc(Long userId, Long contractId) {
        String status = jdbcTemplate.queryForObject("SELECT status FROM rdm_contract_doc WHERE contract_id = ?", String.class, contractId);
        if (!"DRAFT".equals(status)) throw new BusinessException("仅起草中的合同可提交");
        Map<String, Object> d = jdbcTemplate.queryForMap("SELECT * FROM rdm_contract_doc WHERE contract_id = ?", contractId);

        Map<String, Object> formData = new LinkedHashMap<>();
        formData.put("recordId", contractId);
        formData.put("contractName", d.get("contract_name"));
        formData.put("contractType", d.get("contract_type"));
        formData.put("partnerName", d.get("partner_name"));
        formData.put("amount", d.get("amount"));
        formData.put("endDate", d.get("end_date"));

        Map<String, Object> startParams = new LinkedHashMap<>();
        startParams.put("recordId", contractId);
        startParams.put("amount", d.get("amount"));
        startParams.put("title", str(d.get("contract_name")) + " 合同审批");
        startParams.put("formData", formData);

        Map<String, Object> res = new LinkedHashMap<>(approvalService.start("ct_contract", userId, startParams));
        Long processId = res.get("processId") == null ? null : Long.valueOf(String.valueOf(res.get("processId")));
        // 流程跑通后单据进入签署中（终审通过后由审批总线置为已生效）
        jdbcTemplate.update("UPDATE rdm_contract_doc SET status = 'SIGNING', process_id = ? WHERE contract_id = ?",
                processId, contractId);
        return res;
    }

    /** 登记履约：回写进度并推进状态 */
    @Transactional(rollbackFor = Exception.class)
    public void recordProgress(Long contractId, java.math.BigDecimal progress) {
        if (progress == null || progress.doubleValue() < 0 || progress.doubleValue() > 100) {
            throw new BusinessException("履约进度需在 0-100 之间");
        }
        String status = jdbcTemplate.queryForObject("SELECT status FROM rdm_contract_doc WHERE contract_id = ?", String.class, contractId);
        String next = switch (status) {
            case "SIGNING", "PERFORMING" -> progress.doubleValue() >= 100 ? "DONE" : "PERFORMING";
            case "EFFECT" -> progress.doubleValue() >= 100 ? "DONE" : "PERFORMING";
            default -> throw new BusinessException("当前状态不可登记履约");
        };
        jdbcTemplate.update("UPDATE rdm_contract_doc SET progress = ?, status = ? WHERE contract_id = ?", progress, next, contractId);
    }

    /** 状态流转：确认完成/终止/归档/归销 */
    @Transactional(rollbackFor = Exception.class)
    public void changeStatus(Long contractId, String target) {
        if ("DONE".equals(target)) {
            jdbcTemplate.update("UPDATE rdm_contract_doc SET status = 'DONE', progress = 100 WHERE contract_id = ?", contractId);
            return;
        }
        jdbcTemplate.update("UPDATE rdm_contract_doc SET status = ? WHERE contract_id = ?", target, contractId);
    }

    /** 用模板生成正文：替换 {{占位符}} */
    public String renderTemplate(Map<String, Object> tpl, Map<String, Object> form) {
        String content = String.valueOf(tpl.getOrDefault("content", ""));
        Map<String, Object> ctx = new LinkedHashMap<>();
        ctx.put("我方主体", form.get("ourParty"));
        ctx.put("对方单位", form.get("partnerName"));
        ctx.put("合同名称", form.get("contractName"));
        ctx.put("合同金额", form.get("amount"));
        ctx.put("生效日期", form.get("startDate"));
        ctx.put("截止日期", form.get("endDate"));
        ctx.put("对方地址", form.get("address"));
        for (Map.Entry<String, Object> e : ctx.entrySet()) {
            content = content.replace("{{" + e.getKey() + "}}", e.getValue() == null ? "____" : String.valueOf(e.getValue()));
        }
        return content;
    }

    /* ==================== 签署扫描件 ==================== */

    /** 允许上传扫描件的状态：签署动作已经完成，纸质件才存在 */
    private static final List<String> SCAN_ALLOWED_STATUS = List.of("EFFECT", "PERFORMING", "DONE", "ARCHIVED");

    /**
     * 登记签署扫描件。
     *
     * <p>文件本身已由文件服务保存，这里只把 fileId 挂到合同附件上并标记 isScan。
     * 不走 updateDoc，是因为那条路只允许起草中的合同编辑，而已生效的合同正是要传扫描件的对象。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> setScan(Long contractId, Map<String, Object> body, Long userId) {
        Map<String, Object> d = jdbcTemplate.queryForMap(
                "SELECT status, attachments_json FROM rdm_contract_doc WHERE contract_id = ?", contractId);
        String status = String.valueOf(d.get("status"));
        if (!SCAN_ALLOWED_STATUS.contains(status)) {
            throw new BusinessException("合同签署完成后才能上传扫描件，当前状态：" + status);
        }
        Long fileId = lng(body.get("fileId"));
        if (fileId == null) throw new BusinessException("缺少文件 ID");
        String fileName = str(body.get("fileName"));
        if (fileName == null || fileName.isBlank()) fileName = "签署扫描件";

        List<Map<String, Object>> list = readAttachments(d.get("attachments_json"));
        // 一份合同只留一份扫描件，后来的覆盖先前的
        list.removeIf(a -> a != null && Boolean.TRUE.equals(a.get("isScan")));

        Map<String, Object> scan = new LinkedHashMap<>();
        scan.put("fileId", fileId);
        scan.put("fileName", fileName);
        scan.put("fileSize", body.get("fileSize"));
        scan.put("uploadTime", java.time.LocalDateTime.now().toString());
        scan.put("uploadBy", userId);
        scan.put("isScan", true);
        list.add(scan);

        jdbcTemplate.update("UPDATE rdm_contract_doc SET attachments_json = ? WHERE contract_id = ?",
                json(list), contractId);
        return new LinkedHashMap<>(scan);
    }

    /** 移除签署扫描件，其余附件不动 */
    @Transactional(rollbackFor = Exception.class)
    public void clearScan(Long contractId) {
        String raw = jdbcTemplate.queryForObject(
                "SELECT attachments_json FROM rdm_contract_doc WHERE contract_id = ?", String.class, contractId);
        List<Map<String, Object>> list = readAttachments(raw);
        list.removeIf(a -> a != null && Boolean.TRUE.equals(a.get("isScan")));
        jdbcTemplate.update("UPDATE rdm_contract_doc SET attachments_json = ? WHERE contract_id = ?",
                json(list), contractId);
    }

    private List<Map<String, Object>> readAttachments(Object raw) {
        List<Map<String, Object>> list = new ArrayList<>();
        if (raw == null || String.valueOf(raw).isBlank()) return list;
        try {
            for (Object o : JSON.parseArray(String.valueOf(raw))) {
                if (o instanceof Map) list.add((Map<String, Object>) o);
            }
        } catch (Exception e) {
            log.warn("附件 JSON 解析失败，按空列表处理: {}", e.getMessage());
        }
        return list;
    }

    /* ==================== 工具 ==================== */

    private void parseJson(Map<String, Object> row, String col, String key) {
        if (row.get(col) != null) {
            try {
                row.put(key, JSON.parseArray(String.valueOf(row.get(col))));
            } catch (Exception ignored) {
            }
        }
    }

    private String json(Object o) {
        return o == null ? null : JSON.toJSONString(o);
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private Long lng(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        return Long.valueOf(String.valueOf(o));
    }

    private Integer intVal(Object o, Integer dft) {
        if (o == null || String.valueOf(o).isBlank()) return dft;
        try {
            return Integer.valueOf(String.valueOf(o));
        } catch (Exception e) {
            return dft;
        }
    }

    private java.math.BigDecimal dec(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        try {
            return new java.math.BigDecimal(String.valueOf(o));
        } catch (Exception e) {
            return null;
        }
    }

    private String req(Object o, String msg) {
        if (o == null || String.valueOf(o).isBlank()) throw new BusinessException(msg);
        return String.valueOf(o);
    }
}
