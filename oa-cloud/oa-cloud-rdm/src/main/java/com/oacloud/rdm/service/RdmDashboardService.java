package com.oacloud.rdm.service;

import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 经营看板：软件研发公司经营总览。
 *
 * <p>商务经营（项目数、合同额、收款、应收） + 研发交付（需求、缺陷、迭代、测试用例、工时）。
 * 原成本科目构成、签证变更、投标保证金那套是房建工程指标，已移除。</p>
 *
 * <p><b>约定：所有指标（金额、完成率、工时）一律后端算好，前端只渲染。</b></p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmDashboardService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final RdmProjectService projectService;

    /** 公司级经营总览 */
    public Map<String, Object> overview(Long userId) {
        List<Map<String, Object>> projects = projectService.list(userId, null, null, null, null);
        List<Long> pids = new ArrayList<>();

        BigDecimal contractTotal = BigDecimal.ZERO;
        BigDecimal receivedTotal = BigDecimal.ZERO;
        BigDecimal receivableTotal = BigDecimal.ZERO;
        int activeCount = 0;

        for (Map<String, Object> p : projects) {
            Long pid = ((Number) p.get("project_id")).longValue();
            pids.add(pid);
            contractTotal = contractTotal.add(nvl((BigDecimal) p.get("contract_amount")));
            receivedTotal = receivedTotal.add(projectService.fundSum(pid, "IN", true));
            receivableTotal = receivableTotal.add(projectService.fundSum(pid, "IN", false));
            if ("ACTIVE".equals(String.valueOf(p.get("status")))) activeCount++;
        }

        Map<String, Object> m = new LinkedHashMap<>();
        // 商务经营
        m.put("projectCount", projects.size());
        m.put("activeCount", activeCount);
        m.put("contractTotal", contractTotal);
        m.put("receivedTotal", receivedTotal);
        m.put("receivableTotal", receivableTotal);
        // 研发交付
        m.put("requirementTotal", countIn(pids, "rdm_requirement", null));
        m.put("requirementDone", countIn(pids, "rdm_requirement", "status = 'DONE'"));
        m.put("bugTotal", countIn(pids, "rdm_bug", null));
        m.put("bugOpen", countIn(pids, "rdm_bug", "status <> 'CLOSED'"));
        m.put("iterationActive", countIn(pids, "rdm_iteration", "status = 'ACTIVE'"));
        m.put("testCaseTotal", countIn(pids, "rdm_test_case", null));
        m.put("worklogHours", sumHoursIn(pids));
        m.put("projects", projects);
        return m;
    }

    /** 项目排行：按已收款降序，同时给出各项目的交付情况 */
    public List<Map<String, Object>> ranking(Long userId) {
        List<Map<String, Object>> projects = projectService.list(userId, null, null, null, null);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> p : projects) {
            Long pid = ((Number) p.get("project_id")).longValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("projectId", p.get("project_id"));
            row.put("projectCode", p.get("project_code"));
            row.put("projectName", p.get("project_name"));
            row.put("status", p.get("status"));
            row.put("managerName", p.get("manager_name"));
            row.put("teamName", p.get("team_name"));
            row.put("progressPercent", p.get("progressPercent"));
            row.put("requirementTotal", countIn(List.of(pid), "rdm_requirement", null));
            row.put("requirementDone", countIn(List.of(pid), "rdm_requirement", "status = 'DONE'"));
            row.put("bugOpen", countIn(List.of(pid), "rdm_bug", "status <> 'CLOSED'"));
            row.put("receivedAmount", projectService.fundSum(pid, "IN", true));
            rows.add(row);
        }
        rows.sort((a, b) -> nvl((BigDecimal) b.get("receivedAmount"))
                .compareTo(nvl((BigDecimal) a.get("receivedAmount"))));
        return rows;
    }

    /** 单项目卡片：商务收支 + 研发交付 */
    public Map<String, Object> projectCard(Long userId, Long projectId) {
        Map<String, Object> detail = projectService.detail(userId, projectId);
        List<Long> one = List.of(projectId);

        Map<String, Object> card = new LinkedHashMap<>();
        card.put("projectId", projectId);
        card.put("projectCode", detail.get("project_code"));
        card.put("projectName", detail.get("project_name"));
        card.put("status", detail.get("status"));
        card.put("managerName", detail.get("manager_name"));
        card.put("teamName", detail.get("team_name"));
        card.put("ownerName", detail.get("owner_name"));
        card.put("progressPercent", detail.get("progressPercent"));
        card.put("receivedAmount", projectService.fundSum(projectId, "IN", true));
        card.put("receivableAmount", projectService.fundSum(projectId, "IN", false));
        card.put("requirementTotal", countIn(one, "rdm_requirement", null));
        card.put("requirementDone", countIn(one, "rdm_requirement", "status = 'DONE'"));
        card.put("bugTotal", countIn(one, "rdm_bug", null));
        card.put("bugOpen", countIn(one, "rdm_bug", "status <> 'CLOSED'"));
        card.put("iterationActive", countIn(one, "rdm_iteration", "status = 'ACTIVE'"));
        card.put("testCaseTotal", countIn(one, "rdm_test_case", null));
        card.put("worklogHours", sumHoursIn(one));
        return card;
    }

    /** 需求状态分布（看板的交付进度饼图；原成本科目构成是工程指标，已替换） */
    public List<Map<String, Object>> requirementStructure(Long userId) {
        Set<Long> ids = scope.visibleProjectIds(userId);
        if (ids.isEmpty()) return List.of();
        String ph = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT status, COUNT(*) AS total FROM rdm_requirement WHERE project_id IN (" + ph + ") GROUP BY status",
                ids.toArray());
        rows.sort((a, b) -> ((Number) b.get("total")).intValue() - ((Number) a.get("total")).intValue());
        return rows;
    }

    private int countIn(List<Long> pids, String table, String extra) {
        if (pids.isEmpty()) return 0;
        String ph = String.join(",", Collections.nCopies(pids.size(), "?"));
        String sql = "SELECT COUNT(*) FROM " + table + " WHERE project_id IN (" + ph + ")"
                + (extra == null ? "" : " AND " + extra);
        Integer n = jdbcTemplate.queryForObject(sql, Integer.class, pids.toArray());
        return n == null ? 0 : n;
    }

    private BigDecimal sumHoursIn(List<Long> pids) {
        if (pids.isEmpty()) return BigDecimal.ZERO;
        String ph = String.join(",", Collections.nCopies(pids.size(), "?"));
        BigDecimal v = jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(hours),0) FROM rdm_worklog WHERE project_id IN (" + ph + ")",
                BigDecimal.class, pids.toArray());
        return v == null ? BigDecimal.ZERO : v;
    }

    private BigDecimal nvl(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
