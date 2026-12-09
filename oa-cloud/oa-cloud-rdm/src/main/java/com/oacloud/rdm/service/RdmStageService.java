package com.oacloud.rdm.service;

import com.alibaba.fastjson2.JSON;
import com.oacloud.api.process.ProcessClient;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import com.oacloud.rdm.support.RdmScope;
import com.oacloud.rdm.support.RdmStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 项目生命周期（SDLC）：阶段 / 门禁 / 产出物 / 追溯链。
 *
 * <p>核心约定，与 database/20261023_rdm_lifecycle.sql 一致：</p>
 * <ol>
 *   <li>七阶段：计划 → 需求 → 设计 → 编码 → 测试 → 部署运维 → 结项；</li>
 *   <li>门禁条件必须是系统里可验证的事实（查得到记录），不是主观打勾；</li>
 *   <li>产出物 = 结构化业务记录 + 附件 + 审批痕迹，缺一不算有效产出；</li>
 *   <li>阶段状态、门禁状态、进度、覆盖率一律后端算好落库，前端只渲染。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmStageService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final ProcessClient processClient;
    private final RdmNotifyService notify;
    private final RdmBaselineService baseline;
    /* 产出物审批结论会解除/重新卡住任务进度，审批收口时回算一次任务 */
    private final RdmTaskBoardService taskBoard;

    /** 产出物审批在流程中心里的业务类型，靠它匹配审批链（审批人 = 项目经理） */
    private static final String DLV_BIZ_TYPE = "rdm_deliverable";
    /** aoa_process.status_key：5 = 审批完成，4 = 已驳回 */
    private static final int PROCESS_DONE = 5;
    private static final int PROCESS_REJECTED = 4;

    /* ==================== 模板定义（与 SQL 初始化脚本同步） ==================== */

    public record StageDef(String code, String name, int seq, boolean agile) {}
    public record CheckDef(String key, String name, boolean required) {}
    public record DlvDef(String type, String name) {}

    /** 七阶段定义；agile=false 表示敏捷模板下跳过该阶段 */
    static final List<StageDef> STAGES = List.of(
            new StageDef("PLAN", "计划与立项", 1, true),
            new StageDef("REQUIREMENT", "需求分析", 2, true),
            new StageDef("DESIGN", "设计", 3, false),
            new StageDef("CODING", "编码", 4, true),
            new StageDef("TESTING", "测试", 5, true),
            new StageDef("DEPLOY", "部署与运维", 6, true),
            new StageDef("CLOSURE", "结项/废弃", 7, true)
    );

    /** 准出检查项：只定义当前系统能验证的事实，尚未建设的能力不在此登记（避免假绿） */
    static final Map<String, List<CheckDef>> EXIT_CHECKS = Map.of(
            "PLAN", List.of(
                    new CheckDef("setup_approved", "立项单已审批通过", true),
                    new CheckDef("budget_ready", "目标成本已编制", true),
                    new CheckDef("team_ready", "项目团队已组建", false)),
            "REQUIREMENT", List.of(
                    new CheckDef("req_approved", "需求已评审通过", true),
                    new CheckDef("req_criteria", "需求验收标准齐备", true),
                    new CheckDef("req_baseline", "需求基线已冻结", false)),
            "DESIGN", List.of(
                    new CheckDef("design_approved", "设计文档已审批", true),
                    new CheckDef("design_review_passed", "设计评审已通过（BLOCKER 项清零）", true),
                    new CheckDef("req_design_coverage", "需求已被设计全部覆盖", true)),
            "CODING", List.of(
                    new CheckDef("repo_bound", "代码仓库已绑定", true),
                    new CheckDef("commit_linked", "需求已关联代码提交", true),
                    new CheckDef("mr_reviewed", "合并请求均已评审通过", true)),
            "TESTING", List.of(
                    new CheckDef("case_ready", "测试用例已编写", true),
                    new CheckDef("case_executed", "测试用例已执行", true),
                    new CheckDef("bug_blocker_clear", "BLOCKER 缺陷已清零", true)),
            "DEPLOY", List.of(
                    new CheckDef("release_created", "版本发布记录已建立", true),
                    new CheckDef("release_review_passed", "发布评审已通过", true),
                    new CheckDef("env_ready", "部署环境已登记", true),
                    new CheckDef("deploy_done", "已有成功的部署记录", true),
                    new CheckDef("incident_cleared", "重大故障已闭环", true),
                    new CheckDef("ticket_closed", "运维工单已闭环", true),
                    new CheckDef("alert_cleared", "严重告警已认领", false)),
            "CLOSURE", List.of(
                    new CheckDef("accept_passed", "项目验收已通过", true),
                    new CheckDef("closure_report", "结项报告已归档", true),
                    new CheckDef("closure_review_passed", "结项评审已通过", true),
                    new CheckDef("deliverable_archived", "阶段产出物已归档", true))
    );

    /** 各阶段建议产出物（只做提示，不在系统里留空行） */
    static final Map<String, List<DlvDef>> DELIVERABLES = Map.of(
            "PLAN", List.of(
                    new DlvDef("SETUP", "立项书"),
                    new DlvDef("WBS", "WBS 工作分解"),
                    new DlvDef("MILESTONE", "里程碑计划"),
                    new DlvDef("BUDGET", "目标成本表")),
            "REQUIREMENT", List.of(
                    new DlvDef("REQ_SPEC", "需求规格说明书"),
                    new DlvDef("REQ_MATRIX", "需求追溯矩阵")),
            "DESIGN", List.of(
                    new DlvDef("ARCH", "架构设计"),
                    new DlvDef("HLD", "概要设计"),
                    new DlvDef("LLD", "详细设计"),
                    new DlvDef("API", "接口设计"),
                    new DlvDef("DB", "数据库设计"),
                    new DlvDef("UI", "界面设计")),
            "CODING", List.of(
                    new DlvDef("SOURCE_REPO", "源码仓库"),
                    new DlvDef("SELF_TEST", "自测报告")),
            "TESTING", List.of(
                    new DlvDef("TEST_PLAN", "测试计划"),
                    new DlvDef("TEST_CASE", "测试用例集"),
                    new DlvDef("TEST_REPORT", "测试报告")),
            "DEPLOY", List.of(
                    new DlvDef("DEPLOY_SHEET", "部署单"),
                    new DlvDef("VERIFY_REPORT", "上线验证报告")),
            "CLOSURE", List.of(
                    new DlvDef("ACCEPT_REPORT", "验收报告"),
                    new DlvDef("CLOSURE_REPORT", "结项/复盘报告"))
    );

    /* ==================== 阶段时间轴 ==================== */

    public List<Map<String, Object>> timeline(Long userId, Long projectId) {
        scope.requireProject(userId, projectId);
        return compute(projectId);
    }

    /** 重算并落库：外部数据变化后刷新门禁结论 */
    public List<Map<String, Object>> recheck(Long userId, Long projectId) {
        scope.requireProject(userId, projectId);
        return compute(projectId);
    }

    private List<Map<String, Object>> compute(Long projectId) {
        /* 阶段逾期按基线算：只按当前阶段日期判，改一下日期逾期就消失了。
           基线 stages 是 JSON 快照，用 JSON_TABLE 展开后按 stage_id 对上。 */
        List<Map<String, Object>> stages = jdbcTemplate.queryForList("""
                SELECT s.*, u.user_realname AS owner_name,
                       COALESCE(bs.plan_end, s.plan_end) AS baseline_plan_end,
                       DATEDIFF(CURDATE(), COALESCE(bs.plan_end, s.plan_end)) AS overdue_days
                FROM rdm_stage s
                LEFT JOIN aoa_user u ON u.user_id = s.owner_id
                LEFT JOIN rdm_baseline b ON b.project_id = s.project_id AND b.status = 'ACTIVE'
                LEFT JOIN JSON_TABLE(b.stages, '$[*]' COLUMNS (
                        stage_id BIGINT PATH '$.stage_id',
                        plan_end VARCHAR(10) PATH '$.plan_end'
                     )) AS bs ON bs.stage_id = s.stage_id
                WHERE s.project_id = ? ORDER BY s.seq
                """, projectId);
        if (stages.isEmpty()) return stages;
        for (Map<String, Object> st : stages) {
            Object days = st.get("overdue_days");
            String status = String.valueOf(st.get("status"));
            boolean finished = Set.of("PASSED", "CLOSED", "ARCHIVED", "SKIPPED").contains(status);
            st.put("overdue", !finished && days != null && ((Number) days).intValue() > 0);
        }

        List<Map<String, Object>> gates = jdbcTemplate.queryForList(
                "SELECT gate_id, stage_id, gate_type, gate_name, status FROM rdm_gate WHERE project_id = ?", projectId);
        Map<Long, List<Map<String, Object>>> checksByGate = loadChecksByGate(gates);
        Map<Long, Map<String, Object>> dlvStat = loadDeliverableStat(projectId);
        Map<Long, Map<String, Object>> taskStat = loadTaskStat(projectId);

        // 前面所有阶段里"准出被拒"的阶段名：瀑布模型下任何一个前置环节没过，下游都不该开工
        List<String> prevFail = new ArrayList<>();
        for (Map<String, Object> st : stages) {
            long stageId = ((Number) st.get("stage_id")).longValue();
            String code = String.valueOf(st.get("stage_code"));

            // 模板裁剪后跳过的阶段：不算门禁、不阻断下游，但仍要能看见它存在过
            if ("SKIPPED".equals(str(st.get("status")))) {
                st.put("entryGate", null);
                st.put("exitGate", null);
                st.put("progress", 0);
                st.put("blockReason", "");
                st.put("deliverableTotal", 0);
                st.put("deliverableApproved", 0);
                st.put("suggestedTotal", DELIVERABLES.getOrDefault(code, List.of()).size());
                st.put("suggestedDeliverables", DELIVERABLES.getOrDefault(code, List.of())
                        .stream().map(d -> Map.of("type", d.type(), "name", d.name())).toList());
                continue;
            }

            Map<String, Object> entryGate = findGate(gates, stageId, "ENTRY");
            Map<String, Object> exitGate = findGate(gates, stageId, "EXIT");

            String entryStatus = "NA";
            if (entryGate != null) {
                List<Map<String, Object>> items = checksByGate.getOrDefault(num(entryGate, "gate_id"), List.of());
                for (Map<String, Object> it : items) {
                    if ("prev_gate_passed".equals(it.get("check_key"))) {
                        // 准入口径：全部前置阶段的准出都要过，NA（无门禁要求）不阻断
                        boolean open = prevFail.isEmpty();
                        setResult(it, open ? "PASS" : "FAIL",
                                open ? "前置阶段准出均已通过" : "前置阶段未通过准出：" + String.join("、", prevFail));
                    }
                }
                entryStatus = summarize(items);
                entryGate.put("status", entryStatus);
                entryGate.put("checks", items);
            }

            String exitStatus = "NA";
            if (exitGate != null) {
                /* 任务完成率是通用准出项：实时算，不依赖初始化时有没有插这一行，
                   老项目也能立刻生效。阶段还没拆任务时降为非必过——不能因为没拆活就卡死准出 */
                List<Map<String, Object>> items = new ArrayList<>(
                        checksByGate.getOrDefault(num(exitGate, "gate_id"), List.of()));
                int taskTotal = count("SELECT COUNT(*) FROM rdm_project_task WHERE project_id = ? "
                        + "AND stage_id = ? AND archived <> 1", projectId, num(st, "stage_id"));
                Map<String, Object> taskCheck = new LinkedHashMap<>();
                taskCheck.put("check_id", 0L);
                taskCheck.put("check_key", "task_done");
                taskCheck.put("check_name", "本阶段任务已完成");
                /* 与库里的检查行同构：汇总口径读的是 required，字段名对不上会直接 NPE */
                taskCheck.put("required", taskTotal > 0 ? 1 : 0);
                taskCheck.put("is_required", taskTotal > 0 ? 1 : 0);
                items.add(taskCheck);

                for (Map<String, Object> it : items) {
                    CheckResult r = eval(projectId, num(st, "stage_id"), String.valueOf(it.get("check_key")));
                    setResult(it, r.result(), r.evidence());
                }
                exitStatus = summarize(items);
                exitGate.put("status", exitStatus);
                exitGate.put("checks", items);
            }
            // 只有真正被拒的阶段才阻断下游；尚未建设门禁的阶段（NA）不阻断
            if ("REJECT".equals(exitStatus)) {
                prevFail.add(String.valueOf(st.get("stage_name")));
            }

            String status;
            String blockReason = "";

            Map<String, Object> stat = dlvStat.get(stageId);
            int dlvTotal = stat == null ? 0 : ((Number) stat.get("total")).intValue();
            int dlvApproved = stat == null ? 0 : ((Number) stat.get("approved")).intValue();

            // 准入没过就是没过：哪怕下游数据已经齐了，也只说明是跳阶段做的，不能算通过
            boolean entryOpen = entryGate == null || GATE_OPEN.contains(entryStatus);
            int progress = stageProgress(num(st, "stage_id"), exitGate, dlvTotal, dlvApproved, taskStat);
            if (!entryOpen) {
                status = "BLOCKED";
                blockReason = "上游未过准出：" + String.join("、", prevFail);
            } else if (GATE_EXIT_PASS.contains(exitStatus)) {
                status = "PASSED";
            } else if ("REJECT".equals(exitStatus)) {
                status = "BLOCKED";
                blockReason = "准出未过：" + failedRequiredNames(exitGate);
            } else if (progress > 0) {
                status = "DOING";
            } else {
                status = "NOT_STARTED";
            }
            if ("PASSED".equals(status)) progress = 100;

            st.put("status", status);
            st.put("blockReason", blockReason);
            st.put("progress", progress);
            st.put("entryGate", entryGate);
            st.put("exitGate", exitGate);
            st.put("deliverableTotal", dlvTotal);
            st.put("deliverableApproved", dlvApproved);
            st.put("suggestedDeliverables", DELIVERABLES.getOrDefault(code, List.of())
                    .stream().map(d -> Map.of("type", d.type(), "name", d.name())).toList());
            st.put("suggestedTotal", DELIVERABLES.getOrDefault(code, List.of()).size());
        }
        persist(stages);
        return stages;
    }

    /* ==================== 阶段详情（门禁检查项 + 产出物清单） ==================== */

    public Map<String, Object> stageDetail(Long userId, Long stageId) {
        Map<String, Object> st = requireStage(userId, stageId);
        Long projectId = num(st, "project_id");
        Map<String, Object> detail = new LinkedHashMap<>(st);

        List<Map<String, Object>> gates = jdbcTemplate.queryForList("""
                SELECT gate_id, stage_id, gate_type, gate_name, status, conclusion, decided_by, decided_at
                FROM rdm_gate WHERE stage_id = ? ORDER BY gate_type DESC
                """, stageId);
        Map<Long, List<Map<String, Object>>> checks = loadChecksByGate(gates);
        List<Map<String, Object>> gateViews = new ArrayList<>();
        for (Map<String, Object> g : gates) {
            Map<String, Object> view = new LinkedHashMap<>(g);
            view.put("checks", checks.getOrDefault(num(g, "gate_id"), List.of()));
            gateViews.add(view);
        }
        detail.put("gates", gateViews);
        detail.put("deliverables", listDeliverables(stageId));
        detail.put("suggestedDeliverables", DELIVERABLES.getOrDefault(String.valueOf(st.get("stage_code")), List.of())
                .stream().map(d -> Map.of("type", d.type(), "name", d.name())).toList());
        return detail;
    }

    /* ==================== 阶段内的业务对象 ==================== */

    /**
     * 阶段里的业务对象清单。
     *
     * <p>点开一个阶段，看到的应该是门禁据以判断的那些记录本身——
     * 结论能追到源头才有人信，否则门禁只是个说不清道理的红绿灯。
     * 分组与每个阶段门禁检查项一一对应，界面上看到的和门禁查的是同一批数据。</p>
     */
    public List<Map<String, Object>> stageObjects(Long userId, Long stageId) {
        Map<String, Object> st = requireStage(userId, stageId);
        Long projectId = num(st, "project_id");
        return switch (str(st.get("stage_code"))) {
            case "PLAN" -> List.of(
                    objGroup("setup", "立项", null, "尚未立项，准出要求「立项单已审批通过」", """
                            SELECT setup_id AS id, project_name AS name, status,
                                   CONCAT(IFNULL(plan_start_date, '-'), ' ~ ', IFNULL(plan_end_date, '-')) AS meta
                            FROM rdm_project_setup WHERE project_id = ? ORDER BY setup_id DESC
                            """, projectId),
                    objGroup("budget", "预算", null, "尚未登记预算，准出要求「目标成本已编制」", """
                            SELECT budget_id AS id, CONCAT('预算 ', FORMAT(amount, 2)) AS name, '' AS status,
                                   DATE_FORMAT(create_time, '%Y-%m-%d') AS meta
                            FROM rdm_budget WHERE project_id = ? ORDER BY budget_id DESC
                            """, projectId));
            case "REQUIREMENT" -> List.of(
                    objGroup("requirement", "需求", "/rdm/requirement",
                            "尚未登记需求，准出要求「需求已评审通过」", """
                            SELECT r.requirement_id AS id, r.title AS name, r.status,
                                   CONCAT('负责人 ', IFNULL(u.user_realname, '未指派')) AS meta
                            FROM rdm_requirement r LEFT JOIN aoa_user u ON u.user_id = r.owner_id
                            WHERE r.project_id = ? ORDER BY r.requirement_id DESC
                            """, projectId),
                    objGroup("baseline", "需求基线", null, "尚未建立需求基线", """
                            SELECT baseline_id AS id, name, '' AS status,
                                   DATE_FORMAT(create_time, '%Y-%m-%d') AS meta
                            FROM rdm_requirement_baseline WHERE project_id = ? ORDER BY baseline_id DESC
                            """, projectId));
            case "DESIGN" -> List.of(
                    objGroup("design", "设计文档", "/rdm/design-detail?id={id}",
                            "尚未登记设计文档，准出要求「设计文档已审批」", """
                            SELECT d.design_id AS id, d.title AS name, d.status,
                                   CONCAT('负责人 ', IFNULL(u.user_realname, '未指派')) AS meta
                            FROM rdm_design d LEFT JOIN aoa_user u ON u.user_id = d.owner_id
                            WHERE d.project_id = ? ORDER BY d.design_id DESC
                            """, projectId));
            case "CODING" -> List.of(
                    objGroup("mr", "合并请求", "/rdm/mr-detail?id={id}",
                            "尚无合并请求，准出要求「合并请求均已评审通过」", """
                            SELECT mr_id AS id, title AS name, status,
                                   CONCAT(source_branch, ' → ', target_branch) AS meta
                            FROM rdm_merge_request WHERE project_id = ? ORDER BY mr_id DESC
                            """, projectId),
                    objGroup("repo", "代码仓库", null, "尚未绑定代码仓库", """
                            SELECT repo_id AS id, repo_name AS name, status, IFNULL(repo_url, '-') AS meta
                            FROM rdm_git_repo WHERE project_id = ? ORDER BY repo_id DESC
                            """, projectId));
            case "TESTING" -> List.of(
                    objGroup("testplan", "测试计划", null, "尚未制定测试计划", """
                            SELECT p.plan_id AS id, p.plan_name AS name, p.status,
                                   CONCAT('负责人 ', IFNULL(u.user_realname, '未指派')) AS meta
                            FROM rdm_test_plan p LEFT JOIN aoa_user u ON u.user_id = p.owner_id
                            WHERE p.project_id = ? ORDER BY p.plan_id DESC
                            """, projectId),
                    objGroup("testcase", "测试用例", null, "尚未编写测试用例，准出要求「测试用例已编写」", """
                            SELECT case_id AS id, title AS name, status,
                                   CONCAT('模块 ', IFNULL(module_name, '-')) AS meta
                            FROM rdm_test_case WHERE project_id = ? ORDER BY case_id DESC
                            """, projectId),
                    objGroup("bug", "缺陷", null, "尚无缺陷登记", """
                            SELECT b.bug_id AS id, b.title AS name, b.status,
                                   CONCAT('严重度 ', b.severity) AS meta
                            FROM rdm_bug b WHERE b.project_id = ? ORDER BY b.bug_id DESC
                            """, projectId));
            case "DEPLOY" -> List.of(
                    objGroup("release", "版本发布", "/rdm/release-detail?id={id}",
                            "尚无版本发布记录", """
                            SELECT release_id AS id, CONCAT(version_no, ' ', IFNULL(title, '')) AS name,
                                   status, CONCAT('目标环境 ', IFNULL(env, '-')) AS meta
                            FROM rdm_release WHERE project_id = ? ORDER BY release_id DESC
                            """, projectId),
                    objGroup("deploy", "部署记录", null, "尚无部署记录，准出要求「已有成功的部署记录」", """
                            SELECT d.deploy_id AS id, CONCAT(d.deploy_no, ' ', IFNULL(d.title, '')) AS name,
                                   d.status, IFNULL(e.env_name, '未指定环境') AS meta
                            FROM rdm_deploy d LEFT JOIN rdm_env e ON e.env_id = d.env_id
                            WHERE d.project_id = ? ORDER BY d.deploy_id DESC
                            """, projectId),
                    objGroup("env", "部署环境", null, "尚未登记部署环境", """
                            SELECT env_id AS id, env_name AS name, status, IFNULL(host_url, '-') AS meta
                            FROM rdm_env WHERE project_id = ? ORDER BY env_id DESC
                            """, projectId),
                    objGroup("incident", "线上故障", null, "尚无线上故障", """
                            SELECT incident_id AS id, title AS name, status,
                                   CONCAT('等级 ', level) AS meta
                            FROM rdm_incident WHERE project_id = ? ORDER BY incident_id DESC
                            """, projectId),
                    objGroup("ticket", "运维工单", null, "尚无运维工单", """
                            SELECT ticket_id AS id, title AS name, status,
                                   CONCAT('优先级 ', priority) AS meta
                            FROM rdm_ops_ticket WHERE project_id = ? ORDER BY ticket_id DESC
                            """, projectId),
                    objGroup("alert", "告警", null, "尚无告警记录", """
                            SELECT alert_id AS id, title AS name, status,
                                   CONCAT('级别 ', level) AS meta
                            FROM rdm_alert WHERE project_id = ? ORDER BY alert_id DESC
                            """, projectId));
            case "CLOSURE" -> List.of(
                    objGroup("acceptance", "验收记录", null, "尚无验收记录，准出要求「项目验收已通过」", """
                            SELECT accept_id AS id, name, result AS status,
                                   CONCAT('验收日期 ', IFNULL(accept_date, '-')) AS meta
                            FROM rdm_project_acceptance WHERE project_id = ? ORDER BY accept_id DESC
                            """, projectId),
                    objGroup("closure", "结项报告", "/rdm/closure?projectId=" + projectId,
                            "尚未填写结项报告", """
                            SELECT closure_id AS id, IFNULL(title, '结项报告') AS name, status,
                                   CONCAT('单号 ', IFNULL(closure_no, '-')) AS meta
                            FROM rdm_closure WHERE project_id = ? ORDER BY closure_id DESC
                            """, projectId),
                    objGroup("deliverable", "产出物归档", null, "尚未登记产出物", """
                            SELECT d.deliverable_id AS id, d.name, d.status,
                                   CONCAT(IFNULL(s.stage_name, '跨阶段'), ' · ', d.deliverable_type) AS meta
                            FROM rdm_deliverable d LEFT JOIN rdm_stage s ON s.stage_id = d.stage_id
                            WHERE d.project_id = ? ORDER BY d.deliverable_id DESC
                            """, projectId));
            default -> List.of();
        };
    }

    private Map<String, Object> objGroup(String key, String title, String link, String empty,
                                         String sql, Object... args) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, args);
        for (Map<String, Object> r : rows) {
            String s = str(r.get("status"));
            r.put("statusText", RdmStatus.text(s));
            r.put("statusKey", RdmStatus.key(s));
            if (link != null && !link.isBlank()) {
                r.put("link", link.replace("{id}", String.valueOf(r.get("id"))));
            }
        }
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("key", key);
        g.put("title", title);
        // 组级链接只在能直接落地时给：带 {id} 的模板要先落到具体记录，组头上点了没处去
        g.put("link", link != null && link.contains("{id}") ? null : link);
        g.put("empty", empty);
        g.put("count", rows.size());
        g.put("rows", rows);
        return g;
    }

    /**
     * 阶段产出物清单：只列<b>审批通过</b>的。
     *
     * <p>清单回答的是"这个阶段已经认可了什么"——草稿、审批中、被打回的都不算数，
     * 放在这里只会让人误以为交付已完成。提交人看自己交的东西走「交付物审批 → 我的交付物」，
     * 那里全状态可见；任务详情里也能看到本任务产出的全部产出物。</p>
     */
    private List<Map<String, Object>> listDeliverables(Long stageId) {
        return jdbcTemplate.queryForList("""
                SELECT d.*, u.user_realname AS owner_name, f.file_name, f.file_size,
                       tk.task_id, tk.task_name
                FROM rdm_deliverable d LEFT JOIN aoa_user u ON u.user_id = d.owner_id
                LEFT JOIN aoa_file_list f ON f.file_id = d.file_id
                LEFT JOIN rdm_project_task tk ON tk.task_id = d.biz_id AND d.biz_type = 'TASK'
                WHERE d.stage_id = ? AND d.status = 'APPROVED' ORDER BY d.deliverable_id
                """, stageId);
    }

    /**
     * 从任务登记产出物：员工在自己干活的地方交东西，不用先去搞明白"我的活属于哪个阶段"。
     *
     * <p>阶段归属由任务带出（rdm_project_task.stage_id），产出物同时记住来源任务
     * （biz_type='TASK' + biz_id），审批通过后自然落进该阶段的清单里。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public Long addDeliverableByTask(Long userId, Long taskId, Map<String, Object> p) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT task_id, project_id, task_name, stage_id, owner_id FROM rdm_project_task WHERE task_id = ?
                """, taskId);
        if (rows.isEmpty()) throw new BusinessException("任务不存在：" + taskId);
        Map<String, Object> task = rows.get(0);
        Long projectId = num(task, "project_id");
        scope.requireProject(userId, projectId);

        String name = str(p.get("name"));
        if (name.isEmpty()) throw new BusinessException("请填写产出物名称");
        String type = str(p.get("deliverableType"));
        if (type.isEmpty()) type = "OTHER";

        jdbcTemplate.update("""
                INSERT INTO rdm_deliverable
                  (project_id, stage_id, deliverable_type, name, biz_type, biz_id, file_id, file_ids,
                   owner_id, status, is_mandatory, remark, create_by)
                VALUES (?,?,?,?,'TASK',?,?,?,?,'DRAFT',?,?,?)
                """, projectId, longOrNull(task.get("stage_id")), type, name, taskId,
                longOrNull(p.get("fileId")), nullIfBlank(str(p.get("fileIds"))),
                longOrNull(p.get("ownerId")) == null ? longOrNull(task.get("owner_id")) : longOrNull(p.get("ownerId")),
                p.get("isMandatory") == null || !"false".equals(String.valueOf(p.get("isMandatory"))) ? 1 : 0,
                nullIfBlank(str(p.get("remark"))), userId);
        Long deliverableId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        /* 追溯链：任务产出（TASK→DLV），与 REQ→DESIGN / REQ→MR 同一张表同一套类型 */
        jdbcTemplate.update("""
                INSERT IGNORE INTO rdm_trace_link
                  (project_id, source_type, source_id, target_type, target_id, link_type, create_by)
                VALUES (?,'TASK',?,'DLV',?,'IMPLEMENT',?)
                """, projectId, taskId, deliverableId, userId);
        return deliverableId;
    }

    /* ==================== 阶段初始化 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public void init(Long userId, Long projectId, String template) {
        scope.requireProject(userId, projectId);
        boolean agile = "AGILE".equalsIgnoreCase(template);

        for (StageDef def : STAGES) {
            if (agile && !def.agile()) {
                // 敏捷模板下不建该阶段，已有的置为跳过
                jdbcTemplate.update("UPDATE rdm_stage SET status = 'SKIPPED' WHERE project_id = ? AND stage_code = ?",
                        projectId, def.code());
                continue;
            }
            jdbcTemplate.update("""
                    INSERT IGNORE INTO rdm_stage (project_id, stage_code, stage_name, seq, create_by)
                    VALUES (?,?,?,?,?)
                    """, projectId, def.code(), def.name(), def.seq(), userId);
        }

        Map<String, Long> stageIds = new HashMap<>();
        for (Map<String, Object> row : jdbcTemplate.queryForList(
                "SELECT stage_id, stage_code FROM rdm_stage WHERE project_id = ?", projectId)) {
            stageIds.put(String.valueOf(row.get("stage_code")), num(row, "stage_id"));
        }

        for (StageDef def : STAGES) {
            Long sid = stageIds.get(def.code());
            if (sid == null) continue;
            jdbcTemplate.update("""
                    INSERT IGNORE INTO rdm_gate (stage_id, project_id, gate_type, gate_name)
                    VALUES (?,?,'EXIT',?)
                    """, sid, projectId, def.name() + "准出");
            if (def.seq() > 1) {
                jdbcTemplate.update("""
                        INSERT IGNORE INTO rdm_gate (stage_id, project_id, gate_type, gate_name)
                        VALUES (?,?,'ENTRY',?)
                        """, sid, projectId, def.name() + "准入");
            }
        }

        for (StageDef def : STAGES) {
            Long sid = stageIds.get(def.code());
            if (sid == null) continue;
            Long exitGateId = gateId(sid, "EXIT");
            if (exitGateId != null) {
                for (CheckDef c : EXIT_CHECKS.getOrDefault(def.code(), List.of())) {
                    jdbcTemplate.update("""
                            INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
                            VALUES (?,?,?,?)
                            """, exitGateId, c.key(), c.name(), c.required() ? 1 : 0);
                }
            }
            if (def.seq() > 1) {
                Long entryGateId = gateId(sid, "ENTRY");
                if (entryGateId != null) {
                    jdbcTemplate.update("""
                            INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
                            VALUES (?, 'prev_gate_passed', '上一阶段准出已通过', 1)
                            """, entryGateId);
                }
            }
        }
        fillStagePlan(projectId);
        compute(projectId);
    }

    /**
     * 阶段计划日期：建阶段时按项目周期均分预填。
     *
     * <p>不做这一步，新项目的阶段 plan_start/plan_end 全是 NULL，阶段级逾期根本无从计算——
     * 项目看板就永远是绿的，只有走到项目截止日才暴露，那时已来不及处置。
     * 均分只是初始占位，项目经理可以再调；<b>已填过的不覆盖</b>。</p>
     */
    private void fillStagePlan(Long projectId) {
        Map<String, Object> p = jdbcTemplate.queryForMap(
                "SELECT plan_start_date, plan_end_date FROM rdm_project WHERE project_id = ?", projectId);
        if (p.get("plan_start_date") == null || p.get("plan_end_date") == null) return;
        LocalDate start = LocalDate.parse(String.valueOf(p.get("plan_start_date")));
        LocalDate end = LocalDate.parse(String.valueOf(p.get("plan_end_date")));
        List<Map<String, Object>> stages = jdbcTemplate.queryForList("""
                SELECT stage_id FROM rdm_stage
                WHERE project_id = ? AND status <> 'SKIPPED' AND plan_start IS NULL ORDER BY seq
                """, projectId);
        if (stages.isEmpty()) return;
        long span = ChronoUnit.DAYS.between(start, end);
        int n = stages.size();
        for (int i = 0; i < n; i++) {
            LocalDate s = start.plusDays(span * i / n);
            LocalDate e = (i == n - 1) ? end : start.plusDays(span * (i + 1) / n).minusDays(1);
            jdbcTemplate.update("UPDATE rdm_stage SET plan_start = ?, plan_end = ? WHERE stage_id = ?",
                    s.toString(), e.toString(), num(stages.get(i), "stage_id"));
        }
    }

    /**
     * 调整阶段计划日期。
     *
     * <p>阶段计划是承诺的一部分，改完必须冻结新基线——否则改一下阶段日期，
     * 阶段级逾期就凭空消失了。日期不能为空，开始不能晚于结束。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateStagePlan(Long userId, Long stageId, String planStart, String planEnd) {
        Map<String, Object> st = requireStage(userId, stageId);
        Long projectId = num(st, "project_id");
        if (planStart == null || planStart.isBlank() || planEnd == null || planEnd.isBlank()) {
            throw new BusinessException("阶段计划起止日期都不能为空");
        }
        if (planStart.compareTo(planEnd) > 0) {
            throw new BusinessException("阶段开始日期不能晚于结束日期");
        }
        jdbcTemplate.update("UPDATE rdm_stage SET plan_start = ?, plan_end = ? WHERE stage_id = ?",
                planStart, planEnd, stageId);
        baseline.freeze(projectId, userId, "CHANGE",
                "阶段「" + str(st.get("stage_name")) + "」计划调整，自动冻结新基线");
    }

    /* ==================== 产出物 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public Long addDeliverable(Long userId, Long stageId, Map<String, Object> p) {
        Map<String, Object> st = requireStage(userId, stageId);
        Long projectId = num(st, "project_id");
        String name = str(p.get("name"));
        if (name.isEmpty()) throw new BusinessException("请填写产出物名称");
        String type = str(p.get("deliverableType"));
        if (type.isEmpty()) type = "OTHER";

        jdbcTemplate.update("""
                INSERT INTO rdm_deliverable
                  (project_id, stage_id, deliverable_type, name, biz_type, biz_id, file_id, file_ids,
                   owner_id, status, is_mandatory, remark, create_by)
                VALUES (?,?,?,?,?,?,?,?,?,'DRAFT',?,?,?)
                """, projectId, stageId, type, name,
                nullIfBlank(str(p.get("bizType"))), longOrNull(p.get("bizId")),
                longOrNull(p.get("fileId")), nullIfBlank(str(p.get("fileIds"))),
                longOrNull(p.get("ownerId")),
                p.get("isMandatory") == null || !"false".equals(String.valueOf(p.get("isMandatory"))) ? 1 : 0,
                nullIfBlank(str(p.get("remark"))), userId);
        Long id = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        compute(projectId);
        return id;
    }

    /**
     * 提交产出物送审。
     *
     * <p>和"只改状态字段"的旧版相比，补齐了三件事：</p>
     * <ol>
     *   <li><b>打回后可重传</b>：REJECTED 允许再次提交，不会像以前那样静默更新 0 行；</li>
     *   <li><b>版本留档</b>：每次提交把当时的文件与说明冻结一份，重传时能对比改了什么；</li>
     *   <li><b>真起流程</b>：交给流程中心按项目经理节点审批，不再是本地改个状态就完事。</li>
     * </ol>
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> submitDeliverable(Long userId, Long deliverableId) {
        Long projectId = requireDeliverable(userId, deliverableId);
        Map<String, Object> d = deliverableRow(deliverableId);
        String status = str(d.get("status"));
        if (!"DRAFT".equals(status) && !"REJECTED".equals(status)) {
            throw new BusinessException("只有草稿或被打回的产出物可以提交（当前：" + status + "）");
        }
        int version = Integer.parseInt(String.valueOf(d.getOrDefault("version", 1))) + 1;

        /* 先冻结这一版，再改主记录——顺序反过来会丢掉"提交时的样子" */
        jdbcTemplate.update("""
                INSERT INTO rdm_deliverable_version
                  (deliverable_id, version, file_id, file_ids, remark, status, submit_by, submit_at)
                VALUES (?,?,?,?,?, 'APPROVING', ?, NOW())
                """, deliverableId, version, longOrNull(d.get("file_id")),
                nullIfBlank(str(d.get("file_ids"))), nullIfBlank(str(d.get("remark"))), userId);

        Long processId = startDeliverableProcess(userId, projectId, d, version);

        jdbcTemplate.update("""
                UPDATE rdm_deliverable
                   SET status = 'APPROVING', version = ?, submit_by = ?, owner_id = IFNULL(owner_id, ?),
                       submit_at = NOW(), process_id = ?, approve_by = NULL, approve_at = NULL, approve_remark = NULL
                 WHERE deliverable_id = ?
                """, version, userId, userId, processId, deliverableId);
        compute(projectId);

        Long manager = managerOf(projectId);
        if (manager != null) {
            notify.send(userId, List.of(manager), "产出物待审批：" + str(d.get("name")),
                    "项目「" + projectName(projectId) + "」提交了产出物，请审批。");
        }
        return Map.of("deliverableId", deliverableId, "version", version,
                "processId", processId == null ? 0L : processId);
    }

    /**
     * 审批产出物：推进流程中心的流程，再由流程终态回写业务状态。
     *
     * <p>不直接改状态字段——流程里批了、业务没跟上，会出现"流程显示已通过、门禁还是红的"。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void approveDeliverable(Long userId, Long deliverableId, boolean pass, String advice) {
        Long projectId = requireDeliverable(userId, deliverableId);
        Map<String, Object> d = deliverableRow(deliverableId);
        if (!"APPROVING".equals(str(d.get("status")))) throw new BusinessException("产出物不在审批中，无法审批");
        Long processId = longOrNull(d.get("process_id"));
        if (processId == null) {
            /* 流程中心不可用时提交会降级（processId 为空），这条路径必须有出口，
               否则产出物永远停在"审批中"、谁批都报"没有关联流程"，比直接放行还糟。 */
            concludeDeliverable(deliverableId, projectId, userId, pass, advice);
            return;
        }

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("result", pass ? "pass" : "reject");
        params.put("advice", advice == null ? "" : advice);
        R<Void> r = processClient.reviewProcessAs(userId, processId, params);
        if (r == null || r.getCode() == null || r.getCode() != 200) {
            throw new BusinessException("流程审批失败" + (r == null ? "" : "：" + r.getMsg()));
        }
        applyProcessResult(deliverableId, processId, projectId, userId, advice);
    }

    /** 我的交付物：我提交或负责的，被打回的排在最前面 */
    public List<Map<String, Object>> mine(Long userId) {
        return jdbcTemplate.queryForList("""
                SELECT d.deliverable_id, d.project_id, p.project_name, d.stage_id, s.stage_name,
                       d.deliverable_type, d.name, d.status, d.version, d.is_mandatory,
                       d.submit_at, d.approve_at, d.approve_remark, d.remark, d.file_ids,
                       /* 从任务登记的产出物，回看时能知道是哪个任务交的 */
                       tk.task_id, tk.task_name,
                       (SELECT JSON_ARRAYAGG(f.file_name) FROM aoa_file_list f
                         WHERE FIND_IN_SET(f.file_id, d.file_ids)) AS file_names,
                       a.user_realname AS approve_name
                FROM rdm_deliverable d
                JOIN rdm_project p ON p.project_id = d.project_id
                LEFT JOIN rdm_stage s ON s.stage_id = d.stage_id
                LEFT JOIN rdm_project_task tk ON tk.task_id = d.biz_id AND d.biz_type = 'TASK'
                LEFT JOIN aoa_user a ON a.user_id = d.approve_by
                WHERE d.owner_id = ? OR d.submit_by = ?
                ORDER BY FIELD(d.status, 'REJECTED', 'APPROVING', 'DRAFT', 'APPROVED'), d.update_time DESC
                """, userId, userId);
    }

    /** 待我审批：在我担任项目经理的项目下、处于审批中的产出物 */
    public List<Map<String, Object>> pending(Long userId) {
        return jdbcTemplate.queryForList("""
                SELECT d.deliverable_id, d.project_id, p.project_name, d.stage_id, s.stage_name,
                       d.deliverable_type, d.name, d.status, d.version, d.submit_at, d.remark, d.file_ids,
                       tk.task_id, tk.task_name,
                       (SELECT JSON_ARRAYAGG(f.file_name) FROM aoa_file_list f
                         WHERE FIND_IN_SET(f.file_id, d.file_ids)) AS file_names,
                       u.user_realname AS submit_name
                FROM rdm_deliverable d
                JOIN rdm_project p ON p.project_id = d.project_id
                LEFT JOIN rdm_stage s ON s.stage_id = d.stage_id
                LEFT JOIN rdm_project_task tk ON tk.task_id = d.biz_id AND d.biz_type = 'TASK'
                LEFT JOIN aoa_user u ON u.user_id = COALESCE(d.submit_by, d.owner_id)
                WHERE d.status = 'APPROVING'
                  AND (p.manager_user_id = ? OR EXISTS (
                        SELECT 1 FROM rdm_project_member m
                         WHERE m.project_id = d.project_id AND m.user_id = ?
                           AND m.role_code = 'PROJECT_MANAGER' AND m.status = 1))
                ORDER BY d.submit_at
                """, userId, userId);
    }

    /**
     * 我审批过的：我批过通过或打回的，按审批时间倒序。
     *
     * <p>「待我审批」只放待办，批完就消失是正常的；但没有这个视图，项目经理
     * 事后完全无法回溯自己批过什么、当时写的什么意见。</p>
     *
     * <p>口径走<b>版本表</b>而不是主表：主表只保留当前版状态，我打回的 V1 一旦被
     * 提交人重传成 V2 就被覆盖了，从我这里看等于凭空少一条审批记录。</p>
     */
    public List<Map<String, Object>> reviewed(Long userId) {
        return jdbcTemplate.queryForList("""
                SELECT d.deliverable_id, d.project_id, p.project_name, d.stage_id, s.stage_name,
                       d.deliverable_type, d.name, v.version, v.status, v.submit_at, v.approve_at,
                       v.approve_remark, v.remark, v.file_ids,
                       tk.task_id, tk.task_name,
                       (SELECT JSON_ARRAYAGG(f.file_name) FROM aoa_file_list f
                         WHERE FIND_IN_SET(f.file_id, v.file_ids)) AS file_names,
                       u.user_realname AS submit_name
                FROM rdm_deliverable_version v
                JOIN rdm_deliverable d ON d.deliverable_id = v.deliverable_id
                JOIN rdm_project p ON p.project_id = d.project_id
                LEFT JOIN rdm_stage s ON s.stage_id = d.stage_id
                LEFT JOIN rdm_project_task tk ON tk.task_id = d.biz_id AND d.biz_type = 'TASK'
                LEFT JOIN aoa_user u ON u.user_id = v.submit_by
                WHERE v.approve_by = ? AND v.status IN ('APPROVED', 'REJECTED')
                ORDER BY v.approve_at DESC
                """, userId);
    }

    /**
     * 更换附件：打回重传时不换文件，等于把同一份东西原样再交一遍，所以必须能换。
     *
     * <p>只允许草稿 / 被打回两种状态：审批中或已归档的被换掉，
     * 审批人正在看的那份就悄悄变了，比不改还糟。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void attachFile(Long userId, Long deliverableId, Long fileId) {
        requireDeliverable(userId, deliverableId);
        List<Integer> ids = parseFileIds(deliverableRow(deliverableId).get("file_ids"));
        requireEditable(userId, deliverableId);
        if (!ids.contains(fileId.intValue())) ids.add(fileId.intValue());
        saveFileIds(deliverableId, ids);
    }

    /** 解绑附件：只解除关联，不删文件中心的文件，那属于文件模块自己的生命周期 */
    @Transactional(rollbackFor = Exception.class)
    public void detachFile(Long userId, Long deliverableId, Long fileId) {
        requireDeliverable(userId, deliverableId);
        List<Integer> ids = parseFileIds(deliverableRow(deliverableId).get("file_ids"));
        requireEditable(userId, deliverableId);
        ids.remove(Integer.valueOf(fileId.intValue()));
        saveFileIds(deliverableId, ids);
    }

    private void requireEditable(Long userId, Long deliverableId) {
        Map<String, Object> d = deliverableRow(deliverableId);
        String status = str(d.get("status"));
        if (!"DRAFT".equals(status) && !"REJECTED".equals(status)) {
            throw new BusinessException("产出物已提交或已归档，不能更换附件（审批人看的就是这一份）");
        }
        Long owner = longOrNull(d.get("owner_id"));
        Long submitter = longOrNull(d.get("submit_by"));
        if (!userId.equals(owner) && !userId.equals(submitter)) {
            throw new BusinessException("只能更换自己负责或自己提交的产出物附件");
        }
    }

    /** file_ids 存的是逗号分隔的 ID；历史数据里也有 JSON 数组，两种都兼容 */
    private List<Integer> parseFileIds(Object raw) {
        List<Integer> ids = new ArrayList<>();
        if (raw == null) return ids;
        String s = String.valueOf(raw).trim();
        if (s.isEmpty() || "null".equals(s)) return ids;
        for (String p : s.replace("[", "").replace("]", "").replace("\"", "").split(",")) {
            try {
                int v = Integer.parseInt(p.trim());
                if (v > 0) ids.add(v);
            } catch (NumberFormatException ignore) {
                /* 脏数据跳过，不能因为一个坏 ID 就让整条产出物打不开 */
            }
        }
        return ids;
    }

    private void saveFileIds(Long deliverableId, List<Integer> ids) {
        String[] arr = new String[ids.size()];
        for (int i = 0; i < ids.size(); i++) arr[i] = String.valueOf(ids.get(i));
        jdbcTemplate.update("UPDATE rdm_deliverable SET file_ids = ? WHERE deliverable_id = ?",
                ids.isEmpty() ? null : String.join(",", arr), deliverableId);
    }

    /** 版本留档：倒序返回，最新的在前 */
    public List<Map<String, Object>> versions(Long userId, Long deliverableId) {
        requireDeliverable(userId, deliverableId);
        return jdbcTemplate.queryForList("""
                SELECT v.version_id, v.deliverable_id, v.version, v.file_id, v.file_ids, v.remark,
                       v.status, v.submit_by, v.submit_at, v.approve_by, v.approve_at, v.approve_remark,
                       s.user_realname AS submit_name, a.user_realname AS approve_name
                FROM rdm_deliverable_version v
                LEFT JOIN aoa_user s ON s.user_id = v.submit_by
                LEFT JOIN aoa_user a ON a.user_id = v.approve_by
                WHERE v.deliverable_id = ? ORDER BY v.version DESC
                """, deliverableId);
    }

    /* ==================== 产出物审批：内部实现 ==================== */

    /**
     * 按流程终态回写产出物。
     *
     * <p>既是本地审批的收口，也供流程中心回调复用。
     * 状态已经不是 APPROVING 就直接返回——重复回调不会把通过的结果改成打回。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void applyProcessResult(Long deliverableId, Long processId, Long projectId,
                                   Long approver, String advice) {
        Integer statusKey = jdbcTemplate.queryForObject(
                "SELECT status_key FROM aoa_process WHERE process_id = ?", Integer.class, processId);
        if (statusKey == null) return;
        boolean pass = statusKey == PROCESS_DONE;
        if (!pass && statusKey != PROCESS_REJECTED) return;
        concludeDeliverable(deliverableId, projectId, approver, pass, advice);
    }

    /**
     * 产出物审批收口：改主记录 + 同步版本记录 + 重算门禁 + 通知提交人。
     *
     * <p>流程审批（applyProcessResult）和降级本地审批（没有 processId）都走这里，
     * 保证两条路径的状态流转与通知口径完全一致。</p>
     */
    private void concludeDeliverable(Long deliverableId, Long projectId, Long approver,
                                     boolean pass, String advice) {
        Map<String, Object> d = deliverableRow(deliverableId);
        if (!"APPROVING".equals(str(d.get("status")))) return;
        int version = Integer.parseInt(String.valueOf(d.getOrDefault("version", 1)));
        String next = pass ? "APPROVED" : "REJECTED";
        String remark = nullIfBlank(advice);

        jdbcTemplate.update("""
                UPDATE rdm_deliverable SET status = ?, approve_by = ?, approve_at = NOW(), approve_remark = ?
                 WHERE deliverable_id = ? AND status = 'APPROVING'
                """, next, approver, remark, deliverableId);
        jdbcTemplate.update("""
                UPDATE rdm_deliverable_version SET status = ?, approve_by = ?, approve_at = NOW(), approve_remark = ?
                 WHERE deliverable_id = ? AND version = ?
                """, next, approver, remark, deliverableId, version);
        compute(projectId);

        /* 从任务登记的产出物：审批结论就是任务进度的一道门槛，
           通过即放行（自评 100% 这才生效），驳回也要重算——别让任务停在假完成 */
        if ("TASK".equals(str(d.get("biz_type"))) && d.get("biz_id") != null) {
            taskBoard.recomputeProgress(((Number) d.get("biz_id")).longValue());
        }

        Long submitter = submitterOf(d);
        if (submitter != null) {
            String title = (pass ? "产出物已通过：" : "产出物被打回：") + str(d.get("name"));
            String body = pass
                    ? "项目「" + projectName(projectId) + "」的产出物审批通过。"
                    : "项目「" + projectName(projectId) + "」的产出物被打回"
                      + (remark == null ? "。" : "，原因：" + remark + "。请修改后重新提交。");
            notify.send(approver, List.of(submitter), title, body);
        }
    }

    /** 起流程：把产出物挂到流程中心，审批人由流程中心按项目经理节点解析 */
    private Long startDeliverableProcess(Long userId, Long projectId, Map<String, Object> d, int version) {
        String bizCode = "DLV" + d.get("deliverable_id") + "-V" + version;
        Map<String, Object> formData = new LinkedHashMap<>();
        formData.put("deliverableId", d.get("deliverable_id"));
        formData.put("projectId", projectId);
        formData.put("name", str(d.get("name")));
        formData.put("type", str(d.get("deliverable_type")));
        formData.put("version", version);
        formData.put("fileIds", str(d.get("file_ids")));
        formData.put("remark", str(d.get("remark")));

        jdbcTemplate.update("""
                INSERT INTO aoa_biz_form (biz_type, biz_code, title, amount, status, project_id,
                                          applicant_id, dept_id, form_data, create_by)
                VALUES (?,?,?,0,'APPROVING',?,?,?,?,?)
                """, DLV_BIZ_TYPE, bizCode, str(d.get("name")), projectId, userId,
                deptIdOf(userId), JSON.toJSONString(formData), userId);
        Long bizId = jdbcTemplate.queryForObject(
                "SELECT biz_id FROM aoa_biz_form WHERE biz_code = ?", Long.class, bizCode);

        Map<String, Object> startParams = new LinkedHashMap<>();
        startParams.put("bizType", DLV_BIZ_TYPE);
        startParams.put("bizId", bizId);
        startParams.put("projectId", projectId);
        startParams.put("userId", userId);
        startParams.put("title", str(d.get("name")));
        startParams.put("amount", BigDecimal.ZERO);
        startParams.put("formData", formData);

        try {
            R<Map<String, Object>> r = processClient.startBizProcess(startParams);
            if (r == null || r.getData() == null) {
                jdbcTemplate.update("DELETE FROM aoa_biz_form WHERE biz_id = ?", bizId);
                throw new BusinessException("发起产出物审批失败" + (r == null ? "" : "：" + r.getMsg()));
            }
            Long processId = longOrNull(r.getData().get("processId"));
            jdbcTemplate.update("UPDATE aoa_biz_form SET process_id = ? WHERE biz_id = ?", processId, bizId);
            jdbcTemplate.update("""
                    INSERT INTO aoa_biz_process_link (biz_type, biz_id, process_id, status) VALUES (?,?,?,'ACTIVE')
                    """, DLV_BIZ_TYPE, bizId, processId);
            return processId;
        } catch (BusinessException e) {
            jdbcTemplate.update("DELETE FROM aoa_biz_form WHERE biz_id = ?", bizId);
            throw e;
        } catch (Exception e) {
            jdbcTemplate.update("DELETE FROM aoa_biz_form WHERE biz_id = ?", bizId);
            /* 流程中心不可用时降级为本地审批：不让提交整单失败，
               产出物停在 APPROVING，有 rdm:deliverable:approve 的人仍可直接在页面批。 */
            log.warn("[rdm] 产出物起流程失败，降级为本地审批, deliverableId={}, err={}",
                    d.get("deliverable_id"), e.getMessage());
            return null;
        }
    }

    private Map<String, Object> deliverableRow(Long deliverableId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM rdm_deliverable WHERE deliverable_id = ?", deliverableId);
        if (rows.isEmpty()) throw new BusinessException("产出物不存在：" + deliverableId);
        return rows.get(0);
    }

    private Long submitterOf(Map<String, Object> d) {
        Long submitBy = longOrNull(d.get("submit_by"));
        return submitBy != null ? submitBy : longOrNull(d.get("owner_id"));
    }

    private Long managerOf(Long projectId) {
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT manager_user_id FROM rdm_project WHERE project_id = ?", Long.class, projectId);
        } catch (Exception e) {
            return null;
        }
    }

    private String projectName(Long projectId) {
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT project_name FROM rdm_project WHERE project_id = ?", String.class, projectId);
        } catch (Exception e) {
            return "项目" + projectId;
        }
    }

    private Long deptIdOf(Long userId) {
        try {
            return jdbcTemplate.queryForObject("SELECT dept_id FROM aoa_user WHERE user_id = ?", Long.class, userId);
        } catch (Exception e) {
            return null;
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void removeDeliverable(Long userId, Long deliverableId) {
        Long projectId = requireDeliverable(userId, deliverableId);
        jdbcTemplate.update("DELETE FROM rdm_deliverable WHERE deliverable_id = ?", deliverableId);
        compute(projectId);
    }

    /* ==================== 追溯链 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public void link(Long userId, Long projectId, Map<String, Object> p) {
        scope.requireProject(userId, projectId);
        String srcType = str(p.get("sourceType"));
        String tgtType = str(p.get("targetType"));
        Long srcId = longOrNull(p.get("sourceId"));
        Long tgtId = longOrNull(p.get("targetId"));
        if (srcType.isEmpty() || tgtType.isEmpty() || srcId == null || tgtId == null) {
            throw new BusinessException("追溯关系的两端对象不能为空");
        }
        String linkType = str(p.get("linkType"));
        if (linkType.isEmpty()) linkType = "RELATE";
        jdbcTemplate.update("""
                INSERT IGNORE INTO rdm_trace_link
                  (project_id, source_type, source_id, target_type, target_id, link_type, create_by)
                VALUES (?,?,?,?,?,?,?)
                """, projectId, srcType, srcId, tgtType, tgtId, linkType, userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void unlink(Long userId, Long projectId, Map<String, Object> p) {
        scope.requireProject(userId, projectId);
        jdbcTemplate.update("""
                DELETE FROM rdm_trace_link WHERE project_id = ? AND source_type = ? AND source_id = ?
                  AND target_type = ? AND target_id = ? AND link_type = ?
                """, projectId, str(p.get("sourceType")), longOrNull(p.get("sourceId")),
                str(p.get("targetType")), longOrNull(p.get("targetId")),
                strOrDefault(p.get("linkType"), "RELATE"));
    }

    /**
     * 需求追溯矩阵：需求 → 任务 / 用例 / 缺陷 / 代码提交的覆盖情况。
     * 覆盖率一律后端算好，前端不做任何判断。
     */
    public List<Map<String, Object>> traceMatrix(Long userId, Long projectId) {
        scope.requireProject(userId, projectId);
        return jdbcTemplate.queryForList("""
                SELECT r.requirement_id, r.req_code, r.title, r.status, r.priority,
                       (SELECT COUNT(*) FROM rdm_trace_link l
                          WHERE l.source_type = 'REQ' AND l.source_id = r.requirement_id
                            AND l.target_type = 'DESIGN') AS design_cnt,
                       (SELECT COUNT(*) FROM rdm_project_task t
                          WHERE t.requirement_id = r.requirement_id) AS task_cnt,
                       (SELECT COUNT(*) FROM rdm_test_case c
                          WHERE c.requirement_id = r.requirement_id) AS case_cnt,
                       (SELECT COUNT(*) FROM rdm_test_execution e
                          JOIN rdm_test_case c2 ON c2.case_id = e.case_id
                          WHERE c2.requirement_id = r.requirement_id) AS exec_cnt,
                       (SELECT COUNT(*) FROM rdm_bug b
                          WHERE b.requirement_id = r.requirement_id) AS bug_cnt,
                       (SELECT COUNT(*) FROM rdm_bug b2
                          WHERE b2.requirement_id = r.requirement_id
                            AND b2.status NOT IN ('CLOSED','VERIFIED','REJECTED')) AS bug_open_cnt,
                       (SELECT COUNT(*) FROM rdm_commit_ref cr
                          WHERE cr.ref_type = 'REQ' AND cr.ref_id = r.requirement_id) AS commit_cnt,
                       (SELECT COUNT(*) FROM rdm_trace_link l
                          WHERE l.project_id = r.project_id AND l.source_type = 'REQ'
                            AND l.source_id = r.requirement_id) AS link_cnt
                FROM rdm_requirement r
                WHERE r.project_id = ?
                ORDER BY r.req_code, r.requirement_id
                """, projectId);
    }

    /* ==================== 门禁校验器：系统可验证的事实 ==================== */

    private record CheckResult(String result, String evidence) {}

    private CheckResult eval(Long projectId, Long stageId, String key) {
        switch (key) {
            case "task_done": {
                int total = count("SELECT COUNT(*) FROM rdm_project_task WHERE project_id = ? "
                        + "AND stage_id = ? AND archived <> 1", projectId, stageId);
                if (total == 0) return new CheckResult("NA", "本阶段尚未拆解任务");
                int done = count("SELECT COUNT(*) FROM rdm_project_task WHERE project_id = ? "
                        + "AND stage_id = ? AND archived <> 1 AND progress >= 100", projectId, stageId);
                return done >= total
                        ? new CheckResult("PASS", "本阶段任务已完成 " + done + "/" + total)
                        : new CheckResult("FAIL", "本阶段还有 " + (total - done) + " 个任务未完成");
            }
            case "setup_approved": {
                int n = count("SELECT COUNT(*) FROM rdm_project_setup WHERE project_id = ? AND status = 'APPROVED'", projectId);
                return n > 0 ? new CheckResult("PASS", "立项单已审批 " + n + " 份")
                        : new CheckResult("FAIL", "尚无已审批通过的立项单");
            }
            case "budget_ready": {
                int n = count("SELECT COUNT(*) FROM rdm_budget WHERE project_id = ?", projectId);
                return n > 0 ? new CheckResult("PASS", "目标成本 " + n + " 个科目")
                        : new CheckResult("FAIL", "目标成本未编制");
            }
            case "team_ready": {
                int n = count("SELECT COUNT(*) FROM rdm_project_member WHERE project_id = ? AND status = 1", projectId);
                return n >= 2 ? new CheckResult("PASS", "项目成员 " + n + " 人")
                        : new CheckResult("FAIL", "项目成员仅 " + n + " 人");
            }
            case "req_approved": {
                int total = count("SELECT COUNT(*) FROM rdm_requirement WHERE project_id = ?", projectId);
                int ok = count("SELECT COUNT(*) FROM rdm_requirement WHERE project_id = ? " +
                        "AND status IN ('APPROVED','DEV','TESTING','DONE')", projectId);
                if (total == 0) return new CheckResult("FAIL", "尚未登记需求");
                return ok == total ? new CheckResult("PASS", "需求全部通过评审 " + ok + "/" + total)
                        : new CheckResult("FAIL", "需求已通过 " + ok + "/" + total);
            }
            case "req_criteria": {
                int total = count("SELECT COUNT(*) FROM rdm_requirement WHERE project_id = ?", projectId);
                if (total == 0) return new CheckResult("FAIL", "尚未登记需求");
                int ok = count("SELECT COUNT(*) FROM rdm_requirement WHERE project_id = ? " +
                        "AND criteria IS NOT NULL AND criteria <> ''", projectId);
                return ok == total ? new CheckResult("PASS", "验收标准齐备 " + ok + "/" + total)
                        : new CheckResult("FAIL", "缺验收标准的需求 " + (total - ok) + " 条");
            }
            case "req_baseline": {
                int n = count("SELECT COUNT(*) FROM rdm_requirement_baseline WHERE project_id = ?", projectId);
                return n > 0 ? new CheckResult("PASS", "需求基线 " + n + " 条")
                        : new CheckResult("FAIL", "需求基线未冻结");
            }
            case "design_approved": {
                int n = count("SELECT COUNT(*) FROM rdm_design WHERE project_id = ? AND status = 'APPROVED'", projectId);
                return n > 0 ? new CheckResult("PASS", "已审批设计文档 " + n + " 份")
                        : new CheckResult("FAIL", "尚无已审批的设计文档");
            }
            case "design_review_passed": {
                // 结论为通过的评审，且其 BLOCKER 项必须全部闭环（conclude 已卡一道，这里是复查）
                // 评审必须绑在仍然有效的设计上：设计被作废/删除后，这条评审不能再支撑门禁
                int n = count("""
                        SELECT COUNT(*) FROM rdm_review r
                        JOIN rdm_design d ON d.design_id = r.target_id
                        WHERE r.project_id = ? AND r.review_type = 'DESIGN' AND r.status = 'CLOSED'
                          AND r.conclusion IN ('PASS', 'PASS_WITH_ISSUE')
                          AND d.status = 'APPROVED'
                          AND NOT EXISTS (SELECT 1 FROM rdm_review_item i
                                WHERE i.review_id = r.review_id AND i.severity = 'BLOCKER'
                                  AND i.status IN ('OPEN', 'RESOLVED'))
                        """, projectId);
                return n > 0 ? new CheckResult("PASS", "设计评审通过 " + n + " 次，阻塞项已清零")
                        : new CheckResult("FAIL", "尚无阻塞项清零的设计评审结论");
            }
            case "req_design_coverage": {
                int total = count("SELECT COUNT(*) FROM rdm_requirement WHERE project_id = ?", projectId);
                if (total == 0) return new CheckResult("FAIL", "尚未登记需求");
                int covered = count("""
                        SELECT COUNT(DISTINCT l.source_id) FROM rdm_trace_link l
                        WHERE l.project_id = ? AND l.source_type = 'REQ' AND l.target_type = 'DESIGN'
                        """, projectId);
                return covered >= total ? new CheckResult("PASS", "需求已被设计覆盖 " + covered + "/" + total)
                        : new CheckResult("FAIL", "仍有 " + (total - covered) + " 条需求未被设计覆盖");
            }
            case "repo_bound": {
                int n = count("SELECT COUNT(*) FROM rdm_git_repo WHERE project_id = ? AND status = 'ENABLED'", projectId);
                return n > 0 ? new CheckResult("PASS", "已绑定仓库 " + n + " 个")
                        : new CheckResult("FAIL", "尚未绑定代码仓库");
            }
            case "commit_linked": {
                int n = count("SELECT COUNT(*) FROM rdm_commit_ref cr JOIN rdm_git_repo g ON g.repo_id = cr.repo_id " +
                        "WHERE g.project_id = ? AND cr.ref_type = 'REQ'", projectId);
                return n > 0 ? new CheckResult("PASS", "需求关联提交 " + n + " 次")
                        : new CheckResult("FAIL", "尚无与需求关联的代码提交");
            }
            case "mr_reviewed": {
                // 没有 MR 记录就是没走评审流程，记为未接入；不算通过，但也不冤枉正在开发的项目
                int total = count("SELECT COUNT(*) FROM rdm_merge_request " +
                        "WHERE project_id = ? AND status IN ('OPEN', 'MERGED')", projectId);
                if (total == 0) return new CheckResult("NA", "尚无合并请求记录");
                int passed = count("""
                        SELECT COUNT(*) FROM rdm_merge_request m
                        JOIN rdm_review r ON r.review_id = m.review_id
                        WHERE m.project_id = ? AND m.status IN ('OPEN', 'MERGED')
                          AND r.status = 'CLOSED' AND r.conclusion IN ('PASS', 'PASS_WITH_ISSUE')
                        """, projectId);
                return passed >= total
                        ? new CheckResult("PASS", total + " 个合并请求均已评审通过")
                        : new CheckResult("FAIL", "还有 " + (total - passed) + " 个合并请求未通过评审");
            }
            case "case_ready": {
                int n = count("SELECT COUNT(*) FROM rdm_test_case WHERE project_id = ?", projectId);
                return n > 0 ? new CheckResult("PASS", "测试用例 " + n + " 条")
                        : new CheckResult("FAIL", "尚未编写测试用例");
            }
            case "case_executed": {
                int n = count("SELECT COUNT(*) FROM rdm_test_execution e JOIN rdm_test_case c ON c.case_id = e.case_id " +
                        "WHERE c.project_id = ?", projectId);
                return n > 0 ? new CheckResult("PASS", "用例执行 " + n + " 次")
                        : new CheckResult("FAIL", "测试用例尚未执行");
            }
            case "bug_blocker_clear": {
                int n = count("SELECT COUNT(*) FROM rdm_bug WHERE project_id = ? AND severity = 'BLOCKER' " +
                        "AND status NOT IN ('CLOSED','VERIFIED','REJECTED')", projectId);
                return n == 0 ? new CheckResult("PASS", "无未关闭的阻塞级缺陷")
                        : new CheckResult("FAIL", "仍有 " + n + " 个阻塞级缺陷未关闭");
            }
            case "release_created": {
                int n = count("SELECT COUNT(*) FROM rdm_release WHERE project_id = ?", projectId);
                return n > 0 ? new CheckResult("PASS", "版本发布记录 " + n + " 条")
                        : new CheckResult("FAIL", "尚无版本发布记录");
            }
            case "env_ready": {
                int n = count("SELECT COUNT(*) FROM rdm_env WHERE project_id = ? AND status = 'ACTIVE'", projectId);
                return n > 0 ? new CheckResult("PASS", "已登记可用环境 " + n + " 套")
                        : new CheckResult("NA", "尚未登记可用环境");
            }
            case "deploy_done": {
                // 回滚过的部署不算成功上线，只有 SUCCESS 才作数
                int n = count("SELECT COUNT(*) FROM rdm_deploy WHERE project_id = ? AND status = 'SUCCESS'", projectId);
                if (n == 0) return new CheckResult("NA", "尚无成功的部署记录");
                int failed = count("SELECT COUNT(*) FROM rdm_deploy " +
                        "WHERE project_id = ? AND status IN ('FAILED', 'ROLLBACK')", projectId);
                return new CheckResult("PASS", "成功部署 " + n + " 次"
                        + (failed > 0 ? "，另有 " + failed + " 次失败/回滚" : ""));
            }
            case "accept_passed": {
                int n = count("SELECT COUNT(*) FROM rdm_project_acceptance WHERE project_id = ? " +
                        "AND result IN ('PASS','CONDITIONAL')", projectId);
                return n > 0 ? new CheckResult("PASS", "验收通过 " + n + " 项")
                        : new CheckResult("FAIL", "项目验收尚未通过");
            }
            case "release_review_passed": {
                // 只算还没回滚掉的版本，回滚过的不算有效发布
                int total = count("SELECT COUNT(*) FROM rdm_release " +
                        "WHERE project_id = ? AND status IN ('PLANNING','TESTING','RELEASED')", projectId);
                if (total == 0) return new CheckResult("NA", "尚无版本发布记录");
                int passed = count("""
                        SELECT COUNT(*) FROM rdm_release r
                        WHERE r.project_id = ? AND r.status IN ('PLANNING','TESTING','RELEASED')
                          AND EXISTS (SELECT 1 FROM rdm_review v
                                WHERE v.target_type = 'RELEASE' AND v.target_id = r.release_id
                                  AND v.status = 'CLOSED' AND v.conclusion IN ('PASS','PASS_WITH_ISSUE'))
                        """, projectId);
                return passed >= total ? new CheckResult("PASS", "版本发布均已通过评审（" + passed + " 个）")
                        : new CheckResult("FAIL", "还有 " + (total - passed) + " 个版本未通过发布评审");
            }
            case "incident_cleared": {
                int total = count("SELECT COUNT(*) FROM rdm_incident WHERE project_id = ?", projectId);
                if (total == 0) return new CheckResult("NA", "尚无故障记录");
                int open = count("SELECT COUNT(*) FROM rdm_incident WHERE project_id = ? " +
                        "AND level IN ('P0','P1') AND status <> 'CLOSED'", projectId);
                return open == 0 ? new CheckResult("PASS", "重大故障均已闭环（共 " + total + " 起）")
                        : new CheckResult("FAIL", "还有 " + open + " 起 P0/P1 故障未闭环");
            }
            case "ticket_closed": {
                int total = count("SELECT COUNT(*) FROM rdm_ops_ticket WHERE project_id = ?", projectId);
                if (total == 0) return new CheckResult("NA", "尚无运维工单");
                int open = count("SELECT COUNT(*) FROM rdm_ops_ticket WHERE project_id = ? " +
                        "AND status <> 'CLOSED'", projectId);
                return open == 0 ? new CheckResult("PASS", "运维工单均已闭环（" + total + " 单）")
                        : new CheckResult("FAIL", "还有 " + open + " 单工单未闭环");
            }
            case "alert_cleared": {
                int total = count("SELECT COUNT(*) FROM rdm_alert WHERE project_id = ?", projectId);
                if (total == 0) return new CheckResult("NA", "尚无告警记录");
                int unacked = count("SELECT COUNT(*) FROM rdm_alert WHERE project_id = ? " +
                        "AND level IN ('CRITICAL','MAJOR') AND status = 'FIRING'", projectId);
                return unacked == 0 ? new CheckResult("PASS", "严重告警均已认领（共 " + total + " 条）")
                        : new CheckResult("FAIL", "还有 " + unacked + " 条严重告警没人认领");
            }
            case "closure_report": {
                int total = count("SELECT COUNT(*) FROM rdm_closure WHERE project_id = ?", projectId);
                if (total == 0) return new CheckResult("NA", "尚未填写结项报告");
                int done = count("SELECT COUNT(*) FROM rdm_closure WHERE project_id = ? " +
                        "AND status = 'ARCHIVED'", projectId);
                return done > 0 ? new CheckResult("PASS", "结项报告已归档")
                        : new CheckResult("FAIL", "结项报告尚未归档");
            }
            case "closure_review_passed": {
                int total = count("SELECT COUNT(*) FROM rdm_closure WHERE project_id = ?", projectId);
                if (total == 0) return new CheckResult("NA", "尚未发起结项评审");
                int n = count("""
                        SELECT COUNT(*) FROM rdm_closure c
                        JOIN rdm_review r ON r.review_id = c.review_id
                        WHERE c.project_id = ? AND r.status = 'CLOSED'
                          AND r.conclusion IN ('PASS','PASS_WITH_ISSUE')
                          AND NOT EXISTS (SELECT 1 FROM rdm_review_item i
                                WHERE i.review_id = r.review_id AND i.severity = 'BLOCKER'
                                  AND i.status IN ('OPEN','RESOLVED'))
                        """, projectId);
                return n > 0 ? new CheckResult("PASS", "结项评审已通过，阻塞项已清零")
                        : new CheckResult("FAIL", "结项评审尚未通过");
            }
            case "deliverable_archived": {
                int total = count("SELECT COUNT(*) FROM rdm_deliverable WHERE project_id = ? " +
                        "AND is_mandatory = 1", projectId);
                if (total == 0) return new CheckResult("NA", "尚未登记必需产出物");
                int archived = count("SELECT COUNT(*) FROM rdm_deliverable WHERE project_id = ? " +
                        "AND is_mandatory = 1 AND status = 'ARCHIVED'", projectId);
                return archived >= total
                        ? new CheckResult("PASS", "必需产出物已归档 " + archived + "/" + total)
                        : new CheckResult("FAIL", "还有 " + (total - archived) + " 项产出物未归档");
            }
            default:
                // 未接入的校验器一律记 NA，绝不算通过，避免"假绿"
                return new CheckResult("NA", "该检查项尚未接入系统数据");
        }
    }

    /* ==================== 内部工具 ==================== */

    /** 准入放行口径：上一环节无门禁要求（NA）视为放行，不阻塞后续 */
    private static final Set<String> GATE_OPEN = Set.of("PASS", "PASS_WITH_ISSUE", "NA");
    /** 准出通过口径：没有门禁要求的阶段不能算"已完成"，NA 绝不等于通过 */
    private static final Set<String> GATE_EXIT_PASS = Set.of("PASS", "PASS_WITH_ISSUE");

    private Map<Long, List<Map<String, Object>>> loadChecksByGate(List<Map<String, Object>> gates) {
        if (gates.isEmpty()) return Map.of();
        String ph = String.join(",", Collections.nCopies(gates.size(), "?"));
        Long[] ids = gates.stream().map(g -> num(g, "gate_id")).toArray(Long[]::new);
        List<Map<String, Object>> all = jdbcTemplate.queryForList(
                "SELECT check_id, gate_id, check_key, check_name, required, result, evidence " +
                        "FROM rdm_gate_check WHERE gate_id IN (" + ph + ") ORDER BY check_id", (Object[]) ids);
        Map<Long, List<Map<String, Object>>> byGate = new HashMap<>();
        for (Map<String, Object> c : all) {
            byGate.computeIfAbsent(num(c, "gate_id"), k -> new ArrayList<>()).add(c);
        }
        return byGate;
    }

    /**
     * 阶段进度：本阶段任务按预估工时加权的完成率。
     *
     * <p>阶段"走到哪了"应该由活干了多少说话，而不是只数门禁检查项——
     * 检查项全绿但任务一个没动，进度条却是 100%，这是最误导人的一种绿。
     * 没有任务的阶段（还没拆活）退回原口径，按门禁检查项算。</p>
     */
    private int stageProgress(Long stageId, Map<String, Object> exitGate, int dlvTotal, int dlvApproved,
                              Map<Long, Map<String, Object>> taskStat) {
        Map<String, Object> ts = taskStat.get(stageId);
        if (ts != null) {
            Object total = ts.get("total");
            if (total != null && ((Number) total).intValue() > 0) {
                double w = ts.get("wsum") == null ? 0 : ((Number) ts.get("wsum")).doubleValue();
                double p = ts.get("psum") == null ? 0 : ((Number) ts.get("psum")).doubleValue();
                if (w > 0) return (int) Math.round(p / w);
            }
        }
        return progressOf(exitGate, dlvTotal, dlvApproved);
    }

    /** 各阶段任务完成率（按预估工时加权；没估工时的按 1 计） */
    private Map<Long, Map<String, Object>> loadTaskStat(Long projectId) {
        Map<Long, Map<String, Object>> map = new HashMap<>();
        for (Map<String, Object> row : jdbcTemplate.queryForList("""
                SELECT stage_id, COUNT(*) AS total,
                       SUM(IFNULL(estimated_hours, 1)) AS wsum,
                       SUM(IFNULL(estimated_hours, 1) * IFNULL(progress, 0)) AS psum
                FROM rdm_project_task
                WHERE project_id = ? AND stage_id IS NOT NULL AND archived <> 1
                GROUP BY stage_id
                """, projectId)) {
            map.put(num(row, "stage_id"), row);
        }
        return map;
    }

    private Map<Long, Map<String, Object>> loadDeliverableStat(Long projectId) {
        Map<Long, Map<String, Object>> map = new HashMap<>();
        for (Map<String, Object> row : jdbcTemplate.queryForList("""
                SELECT stage_id, COUNT(*) AS total,
                       SUM(CASE WHEN status = 'APPROVED' THEN 1 ELSE 0 END) AS approved
                FROM rdm_deliverable WHERE project_id = ? GROUP BY stage_id
                """, projectId)) {
            map.put(num(row, "stage_id"), row);
        }
        return map;
    }

    private Map<String, Object> findGate(List<Map<String, Object>> gates, Long stageId, String type) {
        for (Map<String, Object> g : gates) {
            if (stageId.equals(num(g, "stage_id")) && type.equals(g.get("gate_type"))) return g;
        }
        return null;
    }

    private void setResult(Map<String, Object> item, String result, String evidence) {
        item.put("result", result);
        item.put("evidence", evidence == null ? "" : (evidence.length() > 200 ? evidence.substring(0, 200) : evidence));
    }

    private String summarize(List<Map<String, Object>> items) {
        if (items.isEmpty()) return "NA";
        boolean failRequired = false, failOptional = false, allRequiredPass = true;
        for (Map<String, Object> it : items) {
            boolean required = ((Number) it.get("required")).intValue() == 1;
            String r = String.valueOf(it.get("result"));
            if ("FAIL".equals(r)) {
                if (required) failRequired = true; else failOptional = true;
            } else if (!"PASS".equals(r)) {
                if (required) allRequiredPass = false;
            }
        }
        if (failRequired) return "REJECT";
        if (allRequiredPass && failOptional) return "PASS_WITH_ISSUE";
        if (allRequiredPass) return "PASS";
        return "PENDING";
    }

    private int progressOf(Map<String, Object> exitGate, int dlvTotal, int dlvApproved) {
        if (exitGate != null) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = (List<Map<String, Object>>) exitGate.get("checks");
            if (items != null && !items.isEmpty()) {
                int required = 0, passed = 0;
                for (Map<String, Object> it : items) {
                    if (((Number) it.get("required")).intValue() != 1) continue;
                    required++;
                    if ("PASS".equals(it.get("result"))) passed++;
                }
                if (required > 0) return (int) Math.round(passed * 100.0 / required);
            }
        }
        if (dlvTotal > 0) return (int) Math.round(dlvApproved * 100.0 / dlvTotal);
        return 0;
    }

    /** 列出未通过的必过检查项，用于告诉用户"到底卡在哪一项" */
    private String failedRequiredNames(Map<String, Object> exitGate) {
        if (exitGate == null) return "门禁未完成";
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) exitGate.get("checks");
        if (items == null) return "门禁未完成";
        List<String> names = new ArrayList<>();
        for (Map<String, Object> it : items) {
            if (((Number) it.get("required")).intValue() == 1 && "FAIL".equals(it.get("result"))) {
                names.add(String.valueOf(it.get("check_name")));
            }
        }
        if (names.isEmpty()) return "门禁未完成";
        return names.size() <= 2
                ? String.join("、", names)
                : String.join("、", names.subList(0, 2)) + " 等 " + names.size() + " 项";
    }

    /** 落库：只在结论变化时才写，避免无效 UPDATE */
    private void persist(List<Map<String, Object>> stages) {
        for (Map<String, Object> st : stages) {
            for (String gateKey : new String[]{"entryGate", "exitGate"}) {
                @SuppressWarnings("unchecked")
                Map<String, Object> gate = (Map<String, Object>) st.get(gateKey);
                if (gate == null) continue;
                long gateId = num(gate, "gate_id");
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> items = (List<Map<String, Object>>) gate.get("checks");
                if (items != null) {
                    for (Map<String, Object> it : items) {
                        jdbcTemplate.update("""
                                UPDATE rdm_gate_check SET result = ?, evidence = ?, checked_at = NOW()
                                WHERE check_id = ? AND (result <> ? OR IFNULL(evidence,'') <> ?)
                                """, it.get("result"), it.get("evidence"), num(it, "check_id"),
                                it.get("result"), it.get("evidence"));
                    }
                }
                jdbcTemplate.update("UPDATE rdm_gate SET status = ? WHERE gate_id = ? AND status <> ?",
                        gate.get("status"), gateId, gate.get("status"));
            }
            jdbcTemplate.update("""
                    UPDATE rdm_stage SET status = ?, progress = ?
                    WHERE stage_id = ? AND (status <> ? OR progress <> ?)
                    """, st.get("status"), st.get("progress"), num(st, "stage_id"),
                    st.get("status"), st.get("progress"));
        }
    }

    private Map<String, Object> requireStage(Long userId, Long stageId) {
        Map<String, Object> st;
        try {
            st = jdbcTemplate.queryForMap("SELECT * FROM rdm_stage WHERE stage_id = ?", stageId);
        } catch (Exception e) {
            throw new BusinessException("阶段不存在：" + stageId);
        }
        scope.requireProject(userId, num(st, "project_id"));
        return st;
    }

    private Long requireDeliverable(Long userId, Long deliverableId) {
        Long projectId;
        try {
            projectId = jdbcTemplate.queryForObject("SELECT project_id FROM rdm_deliverable WHERE deliverable_id = ?",
                    Long.class, deliverableId);
        } catch (Exception e) {
            throw new BusinessException("产出物不存在：" + deliverableId);
        }
        scope.requireProject(userId, projectId);
        return projectId;
    }

    private Long gateId(Long stageId, String type) {
        try {
            return jdbcTemplate.queryForObject("SELECT gate_id FROM rdm_gate WHERE stage_id = ? AND gate_type = ?",
                    Long.class, stageId, type);
        } catch (Exception e) {
            return null;
        }
    }

    private int count(String sql, Object... args) {
        Integer n = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    private static Long num(Map<String, Object> row, String key) {
        Object v = row.get(key);
        return v == null ? null : ((Number) v).longValue();
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static String strOrDefault(Object v, String def) {
        String s = str(v);
        return s.isEmpty() ? def : s;
    }

    private static String nullIfBlank(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static Long longOrNull(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return null;
        try {
            return ((Number) v).longValue();
        } catch (Exception e) {
            return null;
        }
    }
}
