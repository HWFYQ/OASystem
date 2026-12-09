package com.oacloud.rdm.sheet.review;

import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.sheet.client.RdmInternalClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 计划体检（规则版，免费档）。
 *
 * <p>不调用任何大模型：五类检查全部是确定性规则——
 * 逾期、门禁、燃尽（时间进度 vs 完成进度）、资源冲突、计划缺失。</p>
 *
 * <p>两条口径约束：
 * <ol>
 *   <li><b>阶段状态只读不重算</b>：{@code rdm_stage.status} 由 RdmStageService 推导，
 *       这里只用它的结果（BLOCKED = 门禁未过），门禁判定仍然只有一份；</li>
 *   <li><b>结论必须留痕</b>：报告与问题清单落 {@code sheet_plan_review} / {@code sheet_plan_review_item}，
 *       可以看历史、可以对比两次体检的变化，不做"一次性吐个字符串给你看"。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PlanReviewService {

    private static final int PENALTY_BLOCKER = 8;
    private static final int PENALTY_MAJOR = 4;
    private static final int PENALTY_MINOR = 1;
    private static final int OVERDUE_BLOCKER_DAYS = 7;
    private static final int OVERDUE_MAJOR_DAYS = 3;
    private static final double GAP_MAJOR = 15;
    private static final double GAP_BLOCKER = 30;
    private static final int RESOURCE_WARN_OPEN = 4;

    private final JdbcTemplate jdbcTemplate;
    private final RdmInternalClient rdmClient;
    private final ReviewTodoRepository todoRepository;

    /* ==================== 对外 ==================== */

    /** 执行一次体检并留痕 */
    public Map<String, Object> review(Long userId, Long projectId) {
        Long pid = resolveProject(userId, projectId);
        Map<String, Object> project = loadProject(pid);
        List<Map<String, Object>> tasks = loadTasks(pid);
        List<Map<String, Object>> stages = loadStages(pid);
        LocalDate today = LocalDate.now();

        List<Map<String, Object>> issues = new ArrayList<>();
        /* ① 逾期任务 */
        int overdueCount = 0;
        int maxOverdue = 0;
        int openTasks = 0;
        for (Map<String, Object> t : tasks) {
            String status = str(t.get("status"));
            if ("DONE".equals(status)) continue;
            openTasks++;
            LocalDate end = date(t.get("plan_end"));
            if (end == null || !end.isBefore(today)) continue;
            int days = (int) ChronoUnit.DAYS.between(end, today);
            overdueCount++;
            maxOverdue = Math.max(maxOverdue, days);
            issues.add(issue("OVERDUE", days >= OVERDUE_BLOCKER_DAYS ? "BLOCKER"
                            : days >= OVERDUE_MAJOR_DAYS ? "MAJOR" : "MINOR",
                    "TASK", t.get("task_id"), str(t.get("task_name")),
                    "逾期 " + days + " 天未完成（计划完成 " + end + "，负责人 " + str(t.get("owner_name")) + "）",
                    days >= OVERDUE_BLOCKER_DAYS
                            ? "超过 7 天：与负责人确认是延期还是砍范围，并在计划里落新的完成日"
                            : "与负责人确认进度，必要时调整计划完成日"));
        }

        /* ② 阶段门禁（状态只读，不重算）
           阶段是链式推进的：第一个卡点会让后面所有阶段都变 BLOCKED（准入未过一律 BLOCKED），
           所以只对"第一个卡住的阶段"计阻塞项，其余合并成一条提示——
           否则同一个根因会被重复扣 6 次分，评分直接失去区分度。 */
        int gateBlocked = 0;
        Map<String, Object> firstBlocked = null;
        int blockedDownstream = 0;
        for (Map<String, Object> s : stages) {
            String status = str(s.get("status"));
            if ("BLOCKED".equals(status)) {
                gateBlocked++;
                if (firstBlocked == null) firstBlocked = s;
                else blockedDownstream++;
            } else if ("NOT_STARTED".equals(status)) {
                LocalDate start = date(s.get("plan_start"));
                if (start != null && start.isBefore(today)) {
                    issues.add(issue("GATE", "MAJOR", "STAGE", s.get("stage_id"), str(s.get("stage_name")),
                            "计划开始日 " + start + " 已过但仍未启动",
                            "确认是否因前置阶段受阻：受阻就写明原因，否则尽快启动"));
                }
            }
        }
        if (firstBlocked != null) {
            issues.add(issue("GATE", "BLOCKER", "STAGE", firstBlocked.get("stage_id"),
                    str(firstBlocked.get("stage_name")),
                    "阶段门禁未通过（前置阶段未过或门禁必过项未闭环）",
                    "打开阶段详情，按门禁检查项逐条闭环；NA 不算通过"));
        }
        if (blockedDownstream > 0) {
            issues.add(issue("GATE", "MINOR", "PROJECT", pid, str(project.get("project_name")),
                    "后续 " + blockedDownstream + " 个阶段因前置未通过而受阻（同属上面那个卡点）",
                    "先把卡点闭环，后续阶段会自然解锁"));
        }

        /* ③ 燃尽：时间进度 vs 完成进度 */
        LocalDate pStart = date(project.get("plan_start_date"));
        LocalDate pEnd = date(project.get("plan_end_date"));
        Double timeProgress = timeProgress(pStart, pEnd, today);
        Double doneProgress = doneProgress(tasks);
        Double gap = (timeProgress == null || doneProgress == null) ? null
                : round(doneProgress - timeProgress);
        if (gap != null) {
            if (gap >= GAP_BLOCKER) {
                issues.add(issue("BURNDOWN", "BLOCKER", "PROJECT", pid, str(project.get("project_name")),
                        "进度落后 " + gap + " 个百分点（时间进度 " + timeProgress + "%，完成进度 " + doneProgress + "%）",
                        "落后超过 30 个百分点：重排里程碑，明确延期范围或加人"));
            } else if (gap >= GAP_MAJOR) {
                issues.add(issue("BURNDOWN", "MAJOR", "PROJECT", pid, str(project.get("project_name")),
                        "进度落后 " + gap + " 个百分点（时间进度 " + timeProgress + "%，完成进度 " + doneProgress + "%）",
                        "落后超过 15 个百分点：检查关键路径上的任务是否需要调整"));
            }
        }

        /* ④ 资源冲突：同一负责人未完成任务数与计划区间重叠 */
        Map<Long, List<Map<String, Object>>> byOwner = new LinkedHashMap<>();
        for (Map<String, Object> t : tasks) {
            if ("DONE".equals(str(t.get("status")))) continue;
            Object owner = t.get("owner_id");
            if (owner == null) continue;
            byOwner.computeIfAbsent(((Number) owner).longValue(), k -> new ArrayList<>()).add(t);
        }
        int conflictUsers = 0;
        for (Map.Entry<Long, List<Map<String, Object>>> e : byOwner.entrySet()) {
            List<Map<String, Object>> mine = e.getValue();
            int overlaps = 0;
            for (int i = 0; i < mine.size(); i++) {
                for (int j = i + 1; j < mine.size(); j++) {
                    if (overlap(mine.get(i), mine.get(j))) overlaps++;
                }
            }
            if (overlaps > 0 || mine.size() >= RESOURCE_WARN_OPEN) {
                conflictUsers++;
                String name = str(mine.get(0).get("owner_name"));
                issues.add(issue("RESOURCE", overlaps > 0 ? "MAJOR" : "MINOR", "USER", e.getKey(), name,
                        "在办任务 " + mine.size() + " 个，计划区间重叠 " + overlaps + " 对",
                        overlaps > 0 ? "同期并行的任务存在时间重叠，建议错峰排期或调整负责人"
                                : "在办任务偏多，注意并行度与交付质量"));
            }
        }

        /* ⑤ 计划缺失：未完成任务缺开始/完成日 */
        List<String> missing = new ArrayList<>();
        for (Map<String, Object> t : tasks) {
            if ("DONE".equals(str(t.get("status")))) continue;
            if (date(t.get("plan_start")) == null || date(t.get("plan_end")) == null) {
                missing.add(str(t.get("task_name")));
            }
        }
        if (!missing.isEmpty()) {
            issues.add(issue("PLAN_MISSING", "MINOR", "PROJECT", pid, str(project.get("project_name")),
                    missing.size() + " 个未完成任务缺少计划起止日：" + joinTop(missing, 3),
                    "补齐计划起止日期，否则甘特与燃尽都算不准"));
        }

        /* 评分 */
        int blocker = 0;
        int major = 0;
        int minor = 0;
        for (Map<String, Object> i : issues) {
            switch (str(i.get("severity"))) {
                case "BLOCKER" -> blocker++;
                case "MAJOR" -> major++;
                default -> minor++;
            }
        }
        int score = Math.max(0, 100 - blocker * PENALTY_BLOCKER - major * PENALTY_MAJOR - minor * PENALTY_MINOR);
        String grade = score >= 90 ? "A" : score >= 75 ? "B" : score >= 60 ? "C" : "D";

        JSONObject metrics = new JSONObject();
        metrics.put("taskTotal", tasks.size());
        metrics.put("taskOpen", openTasks);
        metrics.put("overdue", overdueCount);
        metrics.put("maxOverdueDays", maxOverdue);
        metrics.put("gateBlocked", gateBlocked);
        metrics.put("stageTotal", stages.size());
        metrics.put("timeProgress", timeProgress);
        metrics.put("doneProgress", doneProgress);
        metrics.put("gap", gap);
        metrics.put("conflictUsers", conflictUsers);
        metrics.put("planMissing", missing.size());

        String summary = "共 " + issues.size() + " 项问题：" + blocker + " 阻塞 / " + major + " 严重 / " + minor
                + " 提示；逾期任务 " + overdueCount + " 个，门禁未通过阶段 " + gateBlocked + " 个"
                + (gap == null ? "，项目缺计划起止日无法算燃尽" : "，进度缺口 " + gap + " 个百分点");

        jdbcTemplate.update(
                "INSERT INTO sheet_plan_review(project_id, mode, score, grade, summary, issue_count, " +
                        "blocker_count, major_count, minor_count, metrics, create_by) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                pid, "RULE", score, grade, summary, issues.size(), blocker, major, minor,
                metrics.toJSONString(), userId);
        Long reportId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        for (Map<String, Object> i : issues) {
            jdbcTemplate.update(
                    "INSERT INTO sheet_plan_review_item(report_id, check_type, severity, object_type, object_id, " +
                            "object_name, detail, suggestion) VALUES(?,?,?,?,?,?,?,?)",
                    reportId, i.get("checkType"), i.get("severity"), i.get("objectType"),
                    i.get("objectId"), i.get("objectName"), i.get("detail"), i.get("suggestion"));
        }
        log.info("[sheet] 计划体检完成 projectId={} score={} issues={}", pid, score, issues.size());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reportId", reportId);
        out.put("projectId", pid);
        out.put("projectName", str(project.get("project_name")));
        out.put("mode", "RULE");
        out.put("score", score);
        out.put("grade", grade);
        out.put("summary", summary);
        out.put("metrics", metrics);
        out.put("checks", groupChecks(issues));
        out.put("issueCount", issues.size());
        out.put("blockerCount", blocker);
        out.put("majorCount", major);
        out.put("minorCount", minor);
        return out;
    }

    /** 当前用户可见的项目下拉（体检选择项目用，口径同 rdm 行级可见） */
    public List<Map<String, Object>> projects(Long userId) {
        List<Long> visible = rdmClient.visibleProjectIds(userId);
        if (visible.isEmpty()) return List.of();
        String in = String.join(",", visible.stream().map(String::valueOf).toList());
        return jdbcTemplate.queryForList(
                "SELECT project_id AS projectId, project_name AS projectName, status " +
                        "FROM rdm_project WHERE project_id IN (" + in + ") ORDER BY project_id");
    }

    /** 历史报告（报告头 + 整改落地情况，明细点开再看） */
    public List<Map<String, Object>> history(Long userId, Long projectId) {
        Long pid = resolveProject(userId, projectId);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT report_id, project_id, mode, score, grade, summary, issue_count, blocker_count, " +
                        "major_count, minor_count, create_time, ai_reason FROM sheet_plan_review " +
                        "WHERE project_id=? ORDER BY report_id DESC LIMIT 30", pid);
        // 一次 GROUP BY 取回所有报告的完成率，不做 30 次单查
        Map<Long, Map<String, Object>> progress = todoRepository.progressOf(ReviewTodoRepository.ids(rows));
        for (Map<String, Object> row : rows) {
            Object id = row.get("report_id");
            row.put("todoProgress", id instanceof Number n ? progress.get(n.longValue()) : null);
        }
        return rows;
    }

    /**
     * 分数趋势：该项目最近若干次体检的分数。
     *
     * <p>按时间<b>升序</b>返回（老的在前），前端直接画折线不用再 reverse。
     * 默认取最近 30 次、最多 60 次：再往前翻对决策没有帮助，图上也会挤成一团。
     * 每次体检都留了痕，所以这条曲线是"计划健康度"的真实历史，不是拟合出来的。</p>
     */
    public List<Map<String, Object>> trend(Long userId, Long projectId, Integer limit) {
        Long pid = resolveProject(userId, projectId);
        int size = limit == null ? 30 : Math.max(1, Math.min(60, limit));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT report_id AS reportId, score, grade, mode, create_time AS createTime, " +
                        "blocker_count AS blockerCount, major_count AS majorCount, " +
                        "minor_count AS minorCount, ai_reason AS aiReason " +
                        "FROM sheet_plan_review WHERE project_id = ? ORDER BY report_id DESC LIMIT ?",
                pid, size);
        Collections.reverse(rows);
        return rows;
    }

    /** 单份报告明细 */
    public Map<String, Object> report(Long userId, Long reportId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM sheet_plan_review WHERE report_id=?", reportId);
        if (rows.isEmpty()) throw new BusinessException("体检报告不存在：" + reportId);
        Map<String, Object> head = rows.get(0);
        resolveProject(userId, longOf(head.get("project_id")));
        List<Map<String, Object>> items = jdbcTemplate.queryForList(
                "SELECT check_type AS checkType, severity, object_type AS objectType, object_id AS objectId, " +
                        "object_name AS objectName, detail, suggestion FROM sheet_plan_review_item " +
                        "WHERE report_id=? ORDER BY FIELD(severity,'BLOCKER','MAJOR','MINOR'), item_id", reportId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reportId", head.get("report_id"));
        out.put("projectId", head.get("project_id"));
        out.put("mode", head.get("mode"));
        out.put("score", head.get("score"));
        out.put("grade", head.get("grade"));
        out.put("summary", head.get("summary"));
        out.put("issueCount", head.get("issue_count"));
        out.put("blockerCount", head.get("blocker_count"));
        out.put("majorCount", head.get("major_count"));
        out.put("minorCount", head.get("minor_count"));
        out.put("createTime", head.get("create_time"));
        // 当时为什么没有 AI 结论（未启用/额度不足/失败），历史报告也要说得清
        out.put("aiReason", head.get("ai_reason"));
        out.put("metrics", parseJson(head.get("metrics")));
        out.put("checks", groupChecks(items));
        // 已转待办清单 + 完成率：待办状态在 aoa_task 里随时会变，所以读时实时 join 现算，
        // 不把状态写进报告（报告是历史快照，分数不能被后来的待办进度改写）
        List<Map<String, Object>> todos = todoRepository.list(reportId);
        out.put("todos", todos);
        out.put("todoProgress", todoRepository.progress(todos));
        return out;
    }

    /** 仪表盘：一次算好，前端只画图 */
    public Map<String, Object> dashboard(Long userId, Long projectId) {
        Long pid = resolveProject(userId, projectId);
        Map<String, Object> project = loadProject(pid);
        List<Map<String, Object>> tasks = loadTasks(pid);
        List<Map<String, Object>> stages = loadStages(pid);
        LocalDate today = LocalDate.now();

        /* 任务状态分布（含 0 值不补：状态全集由后端给出） */
        Map<String, Integer> count = new LinkedHashMap<>();
        for (Map<String, Object> t : tasks) {
            count.merge(str(t.get("status")), 1, Integer::sum);
        }
        List<Map<String, Object>> statusDist = new ArrayList<>();
        for (Map.Entry<String, Integer> e : count.entrySet()) {
            statusDist.add(Map.of("key", e.getKey(), "label", taskLabel(e.getKey()),
                    "count", e.getValue(), "colorToken", taskColor(e.getKey())));
        }

        /* 逾期 Top 5 */
        List<Map<String, Object>> overdue = new ArrayList<>();
        for (Map<String, Object> t : tasks) {
            if ("DONE".equals(str(t.get("status")))) continue;
            LocalDate end = date(t.get("plan_end"));
            if (end == null || !end.isBefore(today)) continue;
            overdue.add(Map.of("taskId", t.get("task_id"), "taskName", str(t.get("task_name")),
                    "ownerName", str(t.get("owner_name")),
                    "overdueDays", (int) ChronoUnit.DAYS.between(end, today),
                    "planEnd", String.valueOf(end)));
        }
        overdue.sort((a, b) -> Integer.compare((Integer) b.get("overdueDays"), (Integer) a.get("overdueDays")));
        List<Map<String, Object>> overdueTop = overdue.size() > 5 ? overdue.subList(0, 5) : overdue;

        /* 阶段门禁 */
        List<Map<String, Object>> stageGates = new ArrayList<>();
        for (Map<String, Object> s : stages) {
            stageGates.add(Map.of("stageId", s.get("stage_id"), "stageName", str(s.get("stage_name")),
                    "status", str(s.get("status")), "label", stageLabel(str(s.get("status"))),
                    "colorToken", stageColor(str(s.get("status")))));
        }

        /* 负责人负载 Top 6 */
        Map<String, int[]> load = new LinkedHashMap<>();
        for (Map<String, Object> t : tasks) {
            if ("DONE".equals(str(t.get("status")))) continue;
            String name = str(t.get("owner_name"));
            if (name.isBlank()) name = "未指派";
            load.computeIfAbsent(name, k -> new int[1])[0]++;
        }
        List<Map<String, Object>> workload = new ArrayList<>();
        load.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue()[0], a.getValue()[0]))
                .limit(6)
                .forEach(e -> workload.add(Map.of("ownerName", e.getKey(), "openCount", e.getValue()[0])));

        Double timeProgress = timeProgress(date(project.get("plan_start_date")),
                date(project.get("plan_end_date")), today);
        Double doneProgress = doneProgress(tasks);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("projectId", pid);
        out.put("projectName", str(project.get("project_name")));
        out.put("projectStatus", str(project.get("status")));
        out.put("managerName", str(project.get("manager_name")));
        out.put("taskTotal", tasks.size());
        out.put("taskOpen", tasks.stream().filter(t -> !"DONE".equals(str(t.get("status")))).count());
        out.put("overdueCount", overdue.size());
        out.put("gateBlocked", stages.stream().filter(s -> "BLOCKED".equals(str(s.get("status")))).count());
        out.put("timeProgress", timeProgress);
        out.put("doneProgress", doneProgress);
        out.put("gap", (timeProgress == null || doneProgress == null) ? null : round(doneProgress - timeProgress));
        out.put("statusDist", statusDist);
        out.put("overdueTop", overdueTop);
        out.put("stageGates", stageGates);
        out.put("workload", workload);
        List<Map<String, Object>> last = jdbcTemplate.queryForList(
                "SELECT report_id, score, grade, create_time FROM sheet_plan_review " +
                        "WHERE project_id=? ORDER BY report_id DESC LIMIT 1", pid);
        out.put("lastReview", last.isEmpty() ? null : last.get(0));
        return out;
    }

    /* ==================== 查询 ==================== */

    /** 项目范围：无参时取当前用户可见的第一个项目，越权直接拒绝 */
    private Long resolveProject(Long userId, Long projectId) {
        List<Long> visible = rdmClient.visibleProjectIds(userId);
        if (visible.isEmpty()) throw new BusinessException("当前账号没有可见的研发项目");
        if (projectId == null) return visible.get(0);
        if (!visible.contains(projectId)) throw new BusinessException("无权查看该项目：" + projectId);
        return projectId;
    }

    private Map<String, Object> loadProject(Long projectId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT p.project_id, p.project_name, p.status, p.plan_start_date, p.plan_end_date, " +
                        "p.manager_user_id, uo.user_realname AS manager_name FROM rdm_project p " +
                        "LEFT JOIN aoa_user uo ON uo.user_id = p.manager_user_id WHERE p.project_id = ?", projectId);
        if (rows.isEmpty()) throw new BusinessException("项目不存在：" + projectId);
        return rows.get(0);
    }

    private List<Map<String, Object>> loadTasks(Long projectId) {
        // 不查 consumed_hours：rdm_project_task 没有这一列，只有 actual_cost（元）。
        // 拿金额当工时算偏差会得出错误结论，而这里也确实没有用到"实际工时"，
        // 需要时应该先在 rdm 侧把这一列建出来，而不是在报表里替它凑一个。
        return jdbcTemplate.queryForList(
                "SELECT t.task_id, t.task_name, t.status, t.progress, t.plan_start, t.plan_end, t.owner_id, " +
                        "t.estimated_hours, t.parent_id, uo.user_realname AS owner_name " +
                        "FROM rdm_project_task t LEFT JOIN aoa_user uo ON uo.user_id = t.owner_id " +
                        "WHERE t.project_id = ? AND IFNULL(t.archived, 0) = 0 ORDER BY t.plan_start, t.task_id",
                projectId);
    }

    private List<Map<String, Object>> loadStages(Long projectId) {
        return jdbcTemplate.queryForList(
                "SELECT stage_id, stage_code, stage_name, status, plan_start, plan_end, seq " +
                        "FROM rdm_stage WHERE project_id = ? ORDER BY seq", projectId);
    }

    /* ==================== 计算 ==================== */

    /** 时间进度百分比：已过去的计划时间 / 总计划时间 */
    private Double timeProgress(LocalDate start, LocalDate end, LocalDate today) {
        if (start == null || end == null || !end.isAfter(start)) return null;
        long total = ChronoUnit.DAYS.between(start, end);
        long used = ChronoUnit.DAYS.between(start, today);
        double pct = 100.0 * used / total;
        return round(Math.max(0, Math.min(100, pct)));
    }

    /**
     * 完成进度：<b>全部</b>任务都有预估工时才按工时加权，否则取任务进度平均。
     *
     * <p>为什么不用"部分加权"：库里常见只有个别任务填了预估工时，
     * 部分加权会让这几条任务独占权重，算出来的进度反而更不准。</p>
     */
    private Double doneProgress(List<Map<String, Object>> tasks) {
        if (tasks.isEmpty()) return null;
        double weighted = 0;
        double hours = 0;
        double sum = 0;
        int withEstimate = 0;
        for (Map<String, Object> t : tasks) {
            double progress = t.get("progress") == null ? 0 : ((Number) t.get("progress")).doubleValue();
            double est = t.get("estimated_hours") == null ? 0 : ((Number) t.get("estimated_hours")).doubleValue();
            if (est > 0) {
                weighted += progress * est;
                hours += est;
                withEstimate++;
            }
            sum += progress;
        }
        boolean allEstimated = hours > 0 && withEstimate == tasks.size();
        return allEstimated ? round(weighted / hours) : round(sum / tasks.size());
    }

    private boolean overlap(Map<String, Object> a, Map<String, Object> b) {
        LocalDate aStart = date(a.get("plan_start"));
        LocalDate aEnd = date(a.get("plan_end"));
        LocalDate bStart = date(b.get("plan_start"));
        LocalDate bEnd = date(b.get("plan_end"));
        if (aStart == null || aEnd == null || bStart == null || bEnd == null) return false;
        return !aEnd.isBefore(bStart) && !bEnd.isBefore(aStart);
    }

    private Map<String, Object> issue(String checkType, String severity, String objectType, Object objectId,
                                      String objectName, String detail, String suggestion) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("checkType", checkType);
        m.put("severity", severity);
        m.put("objectType", objectType);
        m.put("objectId", objectId == null ? null : longOf(objectId));
        m.put("objectName", objectName);
        m.put("detail", detail);
        m.put("suggestion", suggestion);
        return m;
    }

    /** 按检查类型分组，前端直接渲染 */
    private List<Map<String, Object>> groupChecks(List<Map<String, Object>> issues) {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("OVERDUE", "逾期任务");
        labels.put("GATE", "阶段门禁");
        labels.put("BURNDOWN", "进度燃尽");
        labels.put("RESOURCE", "资源冲突");
        labels.put("PLAN_MISSING", "计划缺失");
        Map<String, List<Map<String, Object>>> groups = new LinkedHashMap<>();
        for (Map<String, Object> i : issues) {
            groups.computeIfAbsent(str(i.get("checkType")), k -> new ArrayList<>()).add(i);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<String, List<Map<String, Object>>> e : groups.entrySet()) {
            List<Map<String, Object>> items = e.getValue();
            String top = items.stream().map(i -> str(i.get("severity")))
                    .min(Comparator.comparingInt(this::severityRank)).orElse("MINOR");
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("checkType", e.getKey());
            g.put("label", labels.getOrDefault(e.getKey(), e.getKey()));
            g.put("count", items.size());
            g.put("severity", top);
            g.put("items", items);
            out.add(g);
        }
        out.sort(Comparator.comparingInt(g -> severityRank(str(g.get("severity")))));
        return out;
    }

    private int severityRank(String severity) {
        return switch (severity) {
            case "BLOCKER" -> 0;
            case "MAJOR" -> 1;
            default -> 2;
        };
    }

    private String joinTop(List<String> names, int limit) {
        int n = Math.min(limit, names.size());
        String joined = String.join("、", names.subList(0, n));
        return names.size() > n ? joined + " 等" : joined;
    }

    private static String taskLabel(String status) {
        return switch (status) {
            case "NOT_STARTED" -> "未开始";
            case "IN_PROGRESS", "DOING" -> "进行中";
            case "SUSPENDED" -> "已挂起";
            case "DONE" -> "已完成";
            default -> status;
        };
    }

    private static String taskColor(String status) {
        return switch (status) {
            case "DONE" -> "success";
            case "IN_PROGRESS", "DOING" -> "primary";
            case "SUSPENDED" -> "warning";
            default -> "info";
        };
    }

    private static String stageLabel(String status) {
        return switch (status) {
            case "PASSED" -> "准出通过";
            case "BLOCKED" -> "门禁未通过";
            case "NOT_STARTED" -> "未开始";
            default -> status;
        };
    }

    private static String stageColor(String status) {
        return switch (status) {
            case "PASSED" -> "success";
            case "BLOCKED" -> "danger";
            default -> "info";
        };
    }

    private static Double round(double v) {
        return BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private static LocalDate date(Object o) {
        if (o == null) return null;
        if (o instanceof LocalDate d) return d;
        if (o instanceof java.sql.Date d) return d.toLocalDate();
        if (o instanceof java.util.Date d) return new java.sql.Date(d.getTime()).toLocalDate();
        String s = String.valueOf(o);
        return s.length() >= 10 ? LocalDate.parse(s.substring(0, 10)) : null;
    }

    private JSONObject parseJson(Object raw) {
        if (raw == null) return new JSONObject();
        if (raw instanceof JSONObject j) return j;
        try {
            return JSONObject.parseObject(String.valueOf(raw));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static Long longOf(Object o) {
        return o == null ? null : Long.parseLong(String.valueOf(o));
    }
}
