package com.oacloud.rdm.service;

import com.alibaba.fastjson2.JSON;
import com.oacloud.api.process.ProcessClient;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import com.oacloud.rdm.support.RdmCode;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 立项管理：立项单 → 审批 → 生成项目 + 下达目标成本 + 组建项目成员。
 *
 * <p>立项是整个工程业务的枢纽动作：项目从这一刻起才成为核算单元。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmSetupService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final RdmCode code;
    private final ProcessClient processClient;

    public List<Map<String, Object>> list(Long userId, String status, String keyword, String projectType) {
        Set<Long> teams = scope.visibleDeptIds(userId);
        StringBuilder sql = new StringBuilder("""
                SELECT s.*, d.dept_name AS team_name, p.project_code, p.status AS project_status,
                       pa.partner_name AS partner_name, cu.user_realname AS create_name,
                       mu.user_realname AS manager_name
                FROM rdm_project_setup s
                LEFT JOIN aoa_dept d ON d.dept_id = s.team_id
                LEFT JOIN rdm_project p ON p.project_id = s.project_id
                LEFT JOIN rdm_partner pa ON pa.partner_id = s.owner_partner_id
                LEFT JOIN aoa_user cu ON cu.user_id = s.create_by
                LEFT JOIN aoa_user mu ON mu.user_id = s.manager_user_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (!teams.isEmpty() && !scope.isAllScope(userId)) {
            sql.append(" AND s.team_id IN (%s)".formatted(placeholders(teams.size())));
            args.addAll(teams);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND s.status = ?");
            args.add(status);
        }
        if (projectType != null && !projectType.isBlank()) {
            sql.append(" AND s.project_type = ?");
            args.add(projectType);
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (s.project_name LIKE ? OR s.setup_code LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY s.setup_id DESC");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        // 演示数据兼容: 优先级缺省置中
        for (Map<String, Object> row : rows) {
            if (row.get("priority") == null) row.put("priority", "MEDIUM");
        }
        return rows;
    }

    /** 立项申请导出（CSV，含 BOM） */
    public String exportCsv(Long userId, String status, String keyword, String projectType) {
        List<Map<String, Object>> rows = list(userId, status, keyword, projectType);
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("立项编号,项目名称,项目类型,优先级,立项状态,项目经理,承担小组,对方单位,预算金额,申请人,创建时间\n");
        for (Map<String, Object> r : rows) {
            sb.append(csv(r.get("setup_code"))).append(',')
              .append(csv(r.get("project_name"))).append(',')
              .append(csv(r.get("project_type"))).append(',')
              .append(csv(r.get("priority"))).append(',')
              .append(csv(r.get("status"))).append(',')
              .append(csv(r.get("manager_name"))).append(',')
              .append(csv(r.get("team_name"))).append(',')
              .append(csv(r.get("partner_name"))).append(',')
              .append(r.get("budget_amount") == null ? "" : r.get("budget_amount")).append(',')
              .append(csv(r.get("create_name"))).append(',')
              .append(csv(r.get("create_time")))
              .append('\n');
        }
        return sb.toString();
    }

    private String csv(Object v) {
        if (v == null) return "";
        String s = String.valueOf(v).replace("\"", "\"\"");
        return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s + "\"" : s;
    }

    public Map<String, Object> detail(Long setupId) {
        Map<String, Object> s = jdbcTemplate.queryForMap(
                "SELECT s.*, d.dept_name AS team_name, cu.user_realname AS create_name, " +
                        "cc.contract_code, cc.contract_name " +
                        "FROM rdm_project_setup s " +
                        "LEFT JOIN aoa_dept d ON d.dept_id = s.team_id " +
                        "LEFT JOIN aoa_user cu ON cu.user_id = s.create_by " +
                        "LEFT JOIN rdm_contract cc ON cc.contract_id = s.contract_id " +
                        "WHERE s.setup_id = ?", setupId);
        if (s.get("budget_json") != null) {
            try {
                s.put("budgetItems", JSON.parseArray(String.valueOf(s.get("budget_json"))));
            } catch (Exception ignored) {
            }
        }
        if (s.get("wbs_json") != null) {
            try {
                s.put("wbsItems", JSON.parseArray(String.valueOf(s.get("wbs_json"))));
            } catch (Exception ignored) {
            }
        }
        if (s.get("members") != null) {
            try {
                s.put("memberList", JSON.parseArray(String.valueOf(s.get("members"))));
            } catch (Exception ignored) {
            }
        }
        if (s.get("priority") == null) s.put("priority", "MEDIUM");
        return s;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(Long userId, Map<String, Object> params) {
        String setupCode = code.next("rdm_project_setup", "setup_code", "LX", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_project_setup (setup_code, project_name, project_type, team_id, owner_partner_id,
                        contract_amount, budget_amount, manager_user_id, contact_person, contact_phone, priority,
                        target_cost_total, plan_start_date, plan_end_date, status, members, budget_json,
                        wbs_json, description, remark, bid_id, create_by,
                        project_category, portfolio_id, contract_id)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                setupCode, str(params.get("projectName")), str(params.get("projectType")),
                lng(params.get("teamId")), lng(params.get("ownerPartnerId")),
                dec(params.get("contractAmount")), dec(params.get("budgetAmount")), lng(params.get("managerUserId")),
                str(params.get("contactPerson")), str(params.get("contactPhone")),
                str(params.get("priority")) == null ? "MEDIUM" : str(params.get("priority")),
                dec(params.get("targetCostTotal")),
                str(params.get("planStartDate")), str(params.get("planEndDate")),
                "DRAFT",
                params.get("members") == null ? null : JSON.toJSONString(params.get("members")),
                params.get("budgetItems") == null ? null : JSON.toJSONString(params.get("budgetItems")),
                params.get("wbsItems") == null ? null : JSON.toJSONString(params.get("wbsItems")),
                str(params.get("description")), str(params.get("remark")), lng(params.get("bidId")), userId,
                str(params.get("projectCategory")), str(params.get("portfolioId")), lng(params.get("contractId")));
        return jdbcTemplate.queryForObject("SELECT setup_id FROM rdm_project_setup WHERE setup_code = ?", Long.class, setupCode);
    }

    private void requireDraftOwner(Long userId, Long setupId) {
        Map<String, Object> s = jdbcTemplate.queryForMap(
                "SELECT status, create_by FROM rdm_project_setup WHERE setup_id = ?", setupId);
        if (!"DRAFT".equals(String.valueOf(s.get("status")))) {
            throw new BusinessException("仅草稿状态的立项单可编辑/删除");
        }
    }

    /** 编辑立项单（仅草稿可改） */
    @Transactional(rollbackFor = Exception.class)
    public void update(Long userId, Long setupId, Map<String, Object> params) {
        requireDraftOwner(userId, setupId);
        jdbcTemplate.update("""
                UPDATE rdm_project_setup SET project_name = IFNULL(?, project_name), project_type = IFNULL(?, project_type),
                       team_id = IFNULL(?, team_id), owner_partner_id = IFNULL(?, owner_partner_id),
                       contract_amount = IFNULL(?, contract_amount), budget_amount = IFNULL(?, budget_amount),
                       manager_user_id = IFNULL(?, manager_user_id), contact_person = IFNULL(?, contact_person),
                       contact_phone = IFNULL(?, contact_phone), priority = IFNULL(?, priority),
                       target_cost_total = IFNULL(?, target_cost_total),
                       plan_start_date = IFNULL(?, plan_start_date), plan_end_date = IFNULL(?, plan_end_date),
                       members = IFNULL(?, members), budget_json = IFNULL(?, budget_json),
                       wbs_json = IFNULL(?, wbs_json), description = IFNULL(?, description), remark = IFNULL(?, remark),
                       project_category = IFNULL(?, project_category), portfolio_id = IFNULL(?, portfolio_id),
                       contract_id = IFNULL(?, contract_id)
                WHERE setup_id = ?
                """,
                str(params.get("projectName")), str(params.get("projectType")),
                lng(params.get("teamId")), lng(params.get("ownerPartnerId")),
                dec(params.get("contractAmount")), dec(params.get("budgetAmount")), lng(params.get("managerUserId")),
                str(params.get("contactPerson")), str(params.get("contactPhone")),
                str(params.get("priority")), dec(params.get("targetCostTotal")),
                str(params.get("planStartDate")), str(params.get("planEndDate")),
                params.get("members") == null ? null : JSON.toJSONString(params.get("members")),
                params.get("budgetItems") == null ? null : JSON.toJSONString(params.get("budgetItems")),
                params.get("wbsItems") == null ? null : JSON.toJSONString(params.get("wbsItems")),
                str(params.get("description")), str(params.get("remark")),
                str(params.get("projectCategory")), str(params.get("portfolioId")), lng(params.get("contractId")),
                setupId);
    }

    /** 删除立项单（仅草稿可删） */
    @Transactional(rollbackFor = Exception.class)
    public void remove(Long userId, Long setupId) {
        requireDraftOwner(userId, setupId);
        jdbcTemplate.update("DELETE FROM rdm_project_setup WHERE setup_id = ?", setupId);
    }

    /**
     * 提交立项审批：创建单据 → 启动 rdm_setup 流程 → 单据置为审批中。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> submit(Long userId, Long setupId) {
        Map<String, Object> setup = detail(setupId);
        if (!"DRAFT".equals(String.valueOf(setup.get("status")))) {
            throw new BusinessException("该立项单已提交，不能重复提交");
        }
        Long bizId = createBizForm(userId, setup);
        Map<String, Object> startParams = new LinkedHashMap<>();
        startParams.put("bizType", "rdm_setup");
        startParams.put("bizId", bizId);
        startParams.put("projectId", setup.get("project_id"));
        startParams.put("userId", userId);
        startParams.put("title", setup.get("project_name") + " 立项申请");
        startParams.put("amount", setup.get("contract_amount"));
        startParams.put("formData", Map.of(
                "projectName", setup.get("project_name"),
                "contractAmount", setup.get("contract_amount"),
                "targetCostTotal", setup.get("target_cost_total"),
                "planStartDate", setup.get("plan_start_date"),
                "planEndDate", setup.get("plan_end_date")));
        R<Map<String, Object>> r = processClient.startBizProcess(startParams);
        if (r == null || r.getData() == null) throw new BusinessException("发起立项审批失败");
        jdbcTemplate.update("UPDATE rdm_project_setup SET status = 'APPROVING', process_id = ? WHERE setup_id = ?",
                lng(r.getData().get("processId")), setupId);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("setupId", setupId);
        res.put("bizId", bizId);
        res.putAll(r.getData());
        return res;
    }

    /**
     * 审批通过后的生效动作（由 RdmApprovalService 同步时调用）：
     * 生成项目、写入目标成本、组建项目成员。
     */
    @Transactional(rollbackFor = Exception.class)
    public Long activate(Long setupId) {
        Map<String, Object> setup = detail(setupId);
        Long projectId = lng(setup.get("project_id"));
        if (projectId == null) {
            String projectCode = code.next("rdm_project", "project_code", "P" + java.time.LocalDate.now().getYear() + "-", true);
            jdbcTemplate.update("""
                    INSERT INTO rdm_project (project_code, project_name, project_type, status, team_id, owner_partner_id,
                            contract_amount, target_cost_total, plan_start_date, plan_end_date, setup_code, bid_id, description, create_by)
                    VALUES (?,?,?,'ACTIVE',?,?,?,?,?,?,?,?,?,?)
                    """,
                    projectCode, str(setup.get("project_name")), str(setup.get("project_type")),
                    lng(setup.get("team_id")), lng(setup.get("owner_partner_id")),
                    dec(setup.get("contract_amount")), dec(setup.get("target_cost_total")),
                    str(setup.get("plan_start_date")), str(setup.get("plan_end_date")),
                    str(setup.get("setup_code")), lng(setup.get("bid_id")),
                    str(setup.get("description")), lng(setup.get("create_by")));
            projectId = jdbcTemplate.queryForObject("SELECT project_id FROM rdm_project WHERE project_code = ?",
                    Long.class, projectCode);
            jdbcTemplate.update("UPDATE rdm_project_setup SET project_id = ? WHERE setup_id = ?", projectId, setupId);
        }
        // 目标成本
        Object budgetJson = setup.get("budget_json");
        if (budgetJson != null) {
            jdbcTemplate.update("DELETE FROM rdm_budget WHERE project_id = ?", projectId);
            try {
                @SuppressWarnings("rawtypes")
                List<Map> items = JSON.parseArray(String.valueOf(budgetJson), Map.class);
                BigDecimal total = BigDecimal.ZERO;
                for (Map<String, Object> it : items) {
                    BigDecimal amount = new BigDecimal(String.valueOf(it.get("amount")));
                    jdbcTemplate.update("INSERT INTO rdm_budget (project_id, subject_id, amount, create_by) VALUES (?,?,?,?)",
                            projectId, Long.valueOf(String.valueOf(it.get("subjectId"))), amount, lng(setup.get("create_by")));
                    total = total.add(amount);
                }
                jdbcTemplate.update("UPDATE rdm_project SET target_cost_total = ? WHERE project_id = ?", total, projectId);
            } catch (Exception e) {
                log.warn("立项目标成本写入失败 setupId={}", setupId, e);
            }
        }
        // 项目成员
        Object membersJson = setup.get("members");
        if (membersJson != null) {
            try {
                @SuppressWarnings("rawtypes")
                List<Map> members = JSON.parseArray(String.valueOf(membersJson), Map.class);
                for (Map<String, Object> m : members) {
                    Long uid = Long.valueOf(String.valueOf(m.get("userId")));
                    String roleCode = String.valueOf(m.get("roleCode"));
                    Integer exists = jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM rdm_project_member WHERE project_id = ? AND user_id = ? AND role_code = ?",
                            Integer.class, projectId, uid, roleCode);
                    if (exists == null || exists == 0) {
                        jdbcTemplate.update("INSERT INTO rdm_project_member (project_id, user_id, role_code, status, join_time) VALUES (?,?,?,1,NOW())",
                                projectId, uid, roleCode);
                    }
                    if ("PROJECT_MANAGER".equals(roleCode)) {
                        jdbcTemplate.update("UPDATE rdm_project SET manager_user_id = ? WHERE project_id = ?", uid, projectId);
                    }
                }
            } catch (Exception e) {
                log.warn("立项成员写入失败 setupId={}", setupId, e);
            }
        }
        // 拟定项目经理兜底写入
        if (lng(setup.get("manager_user_id")) != null) {
            jdbcTemplate.update("UPDATE rdm_project SET manager_user_id = IFNULL(manager_user_id, ?) WHERE project_id = ?",
                    lng(setup.get("manager_user_id")), projectId);
            jdbcTemplate.update("""
                    INSERT INTO rdm_project_member (project_id, user_id, role_code, status, join_time)
                    SELECT ?, ?, 'PROJECT_MANAGER', 1, NOW()
                    WHERE NOT EXISTS (SELECT 1 FROM rdm_project_member WHERE project_id = ? AND user_id = ? AND role_code = 'PROJECT_MANAGER')
                    """, projectId, lng(setup.get("manager_user_id")), projectId, lng(setup.get("manager_user_id")));
        }
        // 立项时编制的 WBS 计划 → 项目任务/里程碑
        Object wbsJson = setup.get("wbs_json");
        if (wbsJson != null) {
            try {
                @SuppressWarnings("rawtypes")
                List<Map> items = JSON.parseArray(String.valueOf(wbsJson), Map.class);
                Map<Integer, Long> idxToId = new LinkedHashMap<>();
                int sort = 0;
                for (Map<String, Object> it : items) {
                    String type = String.valueOf(it.getOrDefault("type", "TASK"));
                    Integer parentIdx = it.get("parentIdx") == null ? null : Integer.valueOf(String.valueOf(it.get("parentIdx")));
                    jdbcTemplate.update("""
                            INSERT INTO rdm_project_task (project_id, parent_id, task_type, task_name, priority, status,
                                    progress, owner_id, plan_start, plan_end, sort_no, description, create_by)
                            VALUES (?,?,?,?,'MEDIUM','NOT_STARTED',0,?,?,?,?,?,?)
                            """,
                            projectId, parentIdx == null ? null : idxToId.get(parentIdx),
                            type, str(it.get("name")), lng(it.get("ownerId")),
                            str(it.get("start")), str(it.get("end")), sort,
                            str(it.get("description")), lng(setup.get("create_by")));
                    Long taskId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
                    if (parentIdx == null) idxToId.put(sort, taskId);
                    sort++;
                }
            } catch (Exception e) {
                log.warn("立项WBS写入失败 setupId={}", setupId, e);
            }
        }
        jdbcTemplate.update("UPDATE rdm_project_setup SET status = 'APPROVED' WHERE setup_id = ?", setupId);
        return projectId;
    }

    @Transactional(rollbackFor = Exception.class)
    public void reject(Long setupId) {
        jdbcTemplate.update("UPDATE rdm_project_setup SET status = 'REJECTED' WHERE setup_id = ?", setupId);
    }

    /** 在单据总线登记立项单据（共享库直接写，避免跨服务事务） */
    private Long createBizForm(Long userId, Map<String, Object> setup) {
        String bizCode = code.next("aoa_biz_form", "biz_code", "LX", true);
        jdbcTemplate.update("""
                INSERT INTO aoa_biz_form (biz_type, biz_code, title, amount, status, project_id, applicant_id, dept_id, form_data, version, create_by)
                VALUES ('rdm_setup',?,?,?,'APPROVING',?,?,?,?,0,?)
                """,
                bizCode, str(setup.get("project_name")) + " 立项申请", dec(setup.get("contract_amount")),
                lng(setup.get("project_id")), userId,
                jdbcTemplate.queryForObject("SELECT dept_id FROM aoa_user WHERE user_id = ?", Long.class, userId),
                JSON.toJSONString(Map.of("setupId", setup.get("setup_id"), "projectName", setup.get("project_name"))), userId);
        return jdbcTemplate.queryForObject("SELECT biz_id FROM aoa_biz_form WHERE biz_code = ?", Long.class, bizCode);
    }

    /* ==================== 工具 ==================== */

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
}
