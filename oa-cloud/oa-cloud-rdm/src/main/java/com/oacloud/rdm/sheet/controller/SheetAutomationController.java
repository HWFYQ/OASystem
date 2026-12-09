package com.oacloud.rdm.sheet.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.sheet.workflow.SheetAutomationEngine;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 自动化规则（DAG）与运行日志。
 *
 * <p>只暴露 {@code SHEET_*} 规则：流程/考勤/会议等老规则仍在系统管理的自动化里维护，
 * 两边不重叠，避免同一条规则被两套引擎各跑一遍。</p>
 */
@Tag(name = "智能表格自动化", description = "规则节点与运行日志")
@RestController
@RequestMapping("/api/rdm/sheet/automation")
@RequiredArgsConstructor
public class SheetAutomationController {

    private final JdbcTemplate jdbcTemplate;
    private final SheetAutomationEngine engine;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "规则列表（含节点数与最近一次运行）")
    @GetMapping("/rules")
    public R<List<Map<String, Object>>> rules(@RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:rule:manage");
        return R.ok(jdbcTemplate.queryForList(
                "SELECT r.rule_id, r.rule_name, r.trigger_type, r.trigger_config, r.enabled, r.remark, " +
                        "r.last_run_time, r.last_run_result, r.run_count, r.hit_count, " +
                        "(SELECT COUNT(*) FROM aoa_automation_node n WHERE n.rule_id = r.rule_id AND n.enabled = 1) AS node_count, " +
                        "(SELECT MAX(x.status) FROM aoa_automation_run x WHERE x.rule_id = r.rule_id) AS last_status " +
                        "FROM aoa_automation_rule r " +
                        "WHERE r.is_deleted = 0 AND r.trigger_type LIKE 'SHEET\\_%' ORDER BY r.rule_id"));
    }

    @Operation(summary = "规则的节点（DAG）")
    @GetMapping("/rules/{ruleId}/nodes")
    public R<List<Map<String, Object>>> nodes(@PathVariable Long ruleId,
                                              @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:rule:manage");
        return R.ok(jdbcTemplate.queryForList(
                "SELECT node_id, rule_id, node_type, node_name, config, sort, enabled " +
                        "FROM aoa_automation_node WHERE rule_id=? ORDER BY sort", ruleId));
    }

    @Operation(summary = "手动执行一条规则（验收用，不受 cron 限制）")
    @PostMapping("/rules/{ruleId}/run")
    public R<Map<String, Object>> run(@PathVariable Long ruleId,
                                      @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:rule:manage");
        return R.ok(engine.runRule(ruleId, Map.of()));
    }

    @Operation(summary = "运行记录")
    @GetMapping("/runs")
    public R<List<Map<String, Object>>> runs(@RequestHeader("X-User-Id") Long userId,
                                             @RequestParam(required = false) Long ruleId,
                                             @RequestParam(defaultValue = "50") int limit) {
        permissionGuard.require(userId, "sheet:rule:manage");
        String sql = "SELECT u.run_id, u.rule_id, r.rule_name, u.trigger_type, u.status, u.target_count, " +
                "u.start_time, u.end_time, u.cost_ms, u.error_msg, " +
                "(SELECT COUNT(*) FROM aoa_automation_node_run n WHERE n.run_id = u.run_id) AS node_run_count " +
                "FROM aoa_automation_run u JOIN aoa_automation_rule r ON r.rule_id = u.rule_id ";
        if (ruleId != null) {
            return R.ok(jdbcTemplate.queryForList(sql + "WHERE u.rule_id=? ORDER BY u.run_id DESC LIMIT ?",
                    ruleId, Math.min(200, limit)));
        }
        return R.ok(jdbcTemplate.queryForList(sql + "WHERE r.trigger_type LIKE 'SHEET\\_%' ORDER BY u.run_id DESC LIMIT ?",
                Math.min(200, limit)));
    }

    @Operation(summary = "清空运行记录（连同节点留痕一起删）")
    @DeleteMapping("/runs")
    // 两步删除必须同事务：否则像之前那样第一条成功、第二条报错，
    // 会留下"运行记录还在、节点留痕没了"的半删状态
    @Transactional
    public R<Map<String, Object>> clearRuns(@RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:rule:manage");
        // 用多表 DELETE 而不是 WHERE run_id IN (SELECT ... FROM aoa_automation_run)：
        // MySQL 不允许子查询里引用正在删的同一张表，会报 1093
        // "You can't specify target table 'aoa_automation_run' for update in FROM clause"。
        // 先删子节点：node_run 靠 run_id 关联，父记录没了它们就成了查不到的孤儿。
        int nodes = jdbcTemplate.update(
                "DELETE n FROM aoa_automation_node_run n " +
                        "JOIN aoa_automation_run u ON u.run_id = n.run_id " +
                        "JOIN aoa_automation_rule r ON r.rule_id = u.rule_id " +
                        "WHERE r.trigger_type LIKE 'SHEET\\_%'");
        // 与列表同一口径：只清 SHEET_* 规则的运行，流程/考勤等老模块的记录不在本页也不动
        int runs = jdbcTemplate.update(
                "DELETE u FROM aoa_automation_run u " +
                        "JOIN aoa_automation_rule r ON r.rule_id = u.rule_id " +
                        "WHERE r.trigger_type LIKE 'SHEET\\_%'");
        return R.ok(Map.of("deletedRuns", runs, "deletedNodes", nodes));
    }

    @Operation(summary = "单次运行的节点明细（输入输出留痕，失败可查）")
    @GetMapping("/runs/{runId}/nodes")
    public R<List<Map<String, Object>>> runNodes(@PathVariable Long runId,
                                                 @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:rule:manage");
        return R.ok(jdbcTemplate.queryForList(
                "SELECT node_run_id, node_id, node_type, node_name, target_key, status, input, output, " +
                        "cost_ms, error_msg, create_time FROM aoa_automation_node_run " +
                        "WHERE run_id=? ORDER BY node_run_id", runId));
    }
}
