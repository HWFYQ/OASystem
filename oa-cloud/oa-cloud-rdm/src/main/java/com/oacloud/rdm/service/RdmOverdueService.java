package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 逾期处置：台账 / 任务改期 / 预警扫描。
 *
 * <p>两条线分开算，因为它们的性质不同：</p>
 * <ul>
 *   <li><b>项目层按基线判</b>——项目是对外的承诺，改期要留痕，改了也不该把逾期天数洗掉；</li>
 *   <li><b>任务层按当前计划判</b>——改期是项目经理的常规调度动作，代价体现在
 *       <b>改期次数</b>上，而不是把天数一直挂着。</li>
 * </ul>
 *
 * <p>档位阈值两边也不同：任务 1~3 天属正常噪声（卡太死就没人敢接有难度的活），
 * 项目 7 天内可追、超过 30 天必须管理层介入。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class RdmOverdueService {

    private static final int TASK_ORANGE = 3, TASK_RED = 14;
    private static final int PROJ_ORANGE = 7, PROJ_RED = 30;

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;

    /* ==================== 逾期台账 ==================== */

    /**
     * 逾期台账：项目层与任务层一次返回，附各档位汇总。
     *
     * <p>挂起的任务不进台账——项目挂起是管理层决策，不该让执行人继续背逾期。</p>
     */
    public Map<String, Object> ledger(Long userId, Long projectId) {
        Set<Long> ids = scope.visibleProjectIds(userId);
        if (ids.isEmpty()) return Map.of("projects", List.of(), "tasks", List.of(), "summary", Map.of());
        String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        String projFilter = projectId != null && ids.contains(projectId) ? " AND p.project_id = " + projectId : "";
        String taskFilter = projectId != null && ids.contains(projectId) ? " AND t.project_id = " + projectId : "";

        List<Map<String, Object>> projects = jdbcTemplate.queryForList("""
                SELECT p.project_id, p.project_code, p.project_name, p.status,
                       p.manager_user_id, u.user_realname AS manager_name,
                       b.plan_end_date AS baseline_end, p.plan_end_date AS current_end,
                       DATEDIFF(CURDATE(), COALESCE(b.plan_end_date, p.plan_end_date)) AS overdue_days,
                       (b.plan_end_date IS NOT NULL AND b.plan_end_date <> p.plan_end_date) AS plan_changed,
                       (SELECT COUNT(*) FROM rdm_overdue_action a
                         WHERE a.biz_type = 'PROJECT' AND a.biz_id = p.project_id
                           AND a.status = 'OPEN') AS open_action_cnt,
                       (SELECT MAX(a.create_time) FROM rdm_overdue_action a
                         WHERE a.biz_type = 'PROJECT' AND a.biz_id = p.project_id) AS last_action_at
                FROM rdm_project p
                LEFT JOIN rdm_baseline b ON b.project_id = p.project_id AND b.status = 'ACTIVE'
                LEFT JOIN aoa_user u ON u.user_id = p.manager_user_id
                WHERE p.project_id IN (""" + in + ")" + projFilter + """
                  AND COALESCE(b.plan_end_date, p.plan_end_date) < CURDATE()
                  AND p.status NOT IN ('DONE','CLOSED','ARCHIVED','SETTLING','LOST')
                ORDER BY overdue_days DESC
                """);

        List<Map<String, Object>> tasks = jdbcTemplate.queryForList("""
                SELECT t.task_id, t.project_id, p.project_name, t.task_name, t.status, t.progress,
                       t.owner_id, u.user_realname AS owner_name, t.plan_end, t.root_cause,
                       DATEDIFF(CURDATE(), t.plan_end) AS overdue_days,
                       (SELECT COUNT(*) FROM rdm_biz_log l
                         WHERE l.biz_type = 'TASK' AND l.biz_id = t.task_id
                           AND l.log_type = 'RESCHEDULE') AS reschedule_cnt,
                       (SELECT MAX(l.create_time) FROM rdm_biz_log l
                         WHERE l.biz_type = 'TASK' AND l.biz_id = t.task_id
                           AND l.log_type = 'RESCHEDULE') AS last_reschedule_at,
                       (SELECT COUNT(*) FROM rdm_overdue_action a
                         WHERE a.biz_type = 'TASK' AND a.biz_id = t.task_id
                           AND a.status = 'OPEN') AS open_action_cnt,
                       (SELECT MAX(a.create_time) FROM rdm_overdue_action a
                         WHERE a.biz_type = 'TASK' AND a.biz_id = t.task_id) AS last_action_at
                FROM rdm_project_task t
                JOIN rdm_project p ON p.project_id = t.project_id
                LEFT JOIN aoa_user u ON u.user_id = t.owner_id
                WHERE t.project_id IN (""" + in + ")" + taskFilter + """
                  AND t.plan_end < CURDATE()
                  AND t.status NOT IN ('DONE', 'SUSPENDED')
                ORDER BY overdue_days DESC
                """);

        for (Map<String, Object> r : projects) {
            r.put("level", level(r.get("overdue_days"), PROJ_ORANGE, PROJ_RED));
        }
        for (Map<String, Object> r : tasks) {
            r.put("level", level(r.get("overdue_days"), TASK_ORANGE, TASK_RED));
        }
        return Map.of("projects", projects, "tasks", tasks, "summary", summary(projects, tasks));
    }

    /**
     * 台账洞察：顶部那排卡片要的趋势、分布、排行。
     *
     * <p>比率和分档结论一律在这里算完。<b>前端不做二次加工</b>——
     * 一旦两边各算一套，口径早晚会漂，到时候谁也说不清哪个数是对的。</p>
     *
     * <p>三个趋势取的是不同来源：<b>新增逾期</b>看 plan_end 落在哪天（计划到期的节奏），
     * <b>改期次数</b>和<b>处置登记</b>看操作日志的时间（人真的动了没有）。
     * 把「计划节奏」和「人的动作」放在一起看，才知道延期到底是估时问题还是没人管。</p>
     */
    public Map<String, Object> insight(Long userId) {
        Set<Long> ids = scope.visibleProjectIds(userId);
        if (ids.isEmpty()) return Map.of();
        String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));

        /* 近 7 天到期的节奏：连续冒头比总数更能说明问题——
           一次性是调度失误，连续三天就是计划能力出了事 */
        List<Integer> overdueTrend = jdbcTemplate.queryForList("""
                WITH RECURSIVE seq AS (SELECT 6 AS i UNION ALL SELECT i - 1 FROM seq WHERE i > 0)
                SELECT (SELECT COUNT(*) FROM rdm_project_task t
                         WHERE t.project_id IN (""" + in + """
                           ) AND DATE(t.plan_end) = DATE_SUB(CURDATE(), INTERVAL s.i DAY)
                           AND t.status NOT IN ('DONE', 'SUSPENDED')) AS v
                FROM seq s ORDER BY s.i DESC
                """, Integer.class);

        /* 改期留痕：这是「有人在管」的真实证据 */
        List<Integer> rescheduleTrend = jdbcTemplate.queryForList("""
                WITH RECURSIVE seq AS (SELECT 6 AS i UNION ALL SELECT i - 1 FROM seq WHERE i > 0)
                SELECT (SELECT COUNT(*) FROM rdm_biz_log l
                          JOIN rdm_project_task t ON t.task_id = l.biz_id
                         WHERE l.biz_type = 'TASK' AND l.log_type = 'RESCHEDULE'
                           AND t.project_id IN (""" + in + """
                           ) AND DATE(l.create_time) = DATE_SUB(CURDATE(), INTERVAL s.i DAY)) AS v
                FROM seq s ORDER BY s.i DESC
                """, Integer.class);

        List<Integer> actionTrend = jdbcTemplate.queryForList("""
                WITH RECURSIVE seq AS (SELECT 6 AS i UNION ALL SELECT i - 1 FROM seq WHERE i > 0)
                SELECT (SELECT COUNT(*) FROM rdm_overdue_action a
                          JOIN rdm_project_task t ON t.task_id = a.biz_id
                         WHERE a.biz_type = 'TASK' AND t.project_id IN (""" + in + """
                           ) AND DATE(a.create_time) = DATE_SUB(CURDATE(), INTERVAL s.i DAY)) AS v
                FROM seq s ORDER BY s.i DESC
                """, Integer.class);

        /* 档位阈值走参数绑定，不拼进 SQL：拼接出来的空白稍有差池就是语法错，
           而且这类阈值以后大概是要做成可配置的 */
        Map<String, Object> head = jdbcTemplate.queryForMap("""
                SELECT COUNT(*) AS task_cnt,
                       SUM(DATEDIFF(CURDATE(), t.plan_end) > ?) AS red_cnt,
                       SUM(DATEDIFF(CURDATE(), t.plan_end) > ?
                           AND DATEDIFF(CURDATE(), t.plan_end) <= ?) AS orange_cnt,
                       SUM(DATEDIFF(CURDATE(), t.plan_end) <= ?) AS yellow_cnt,
                       ROUND(IFNULL(AVG(DATEDIFF(CURDATE(), t.plan_end)), 0), 1) AS avg_days,
                       IFNULL(MAX(DATEDIFF(CURDATE(), t.plan_end)), 0) AS max_days,
                       SUM((SELECT COUNT(*) FROM rdm_overdue_action a
                             WHERE a.biz_type = 'TASK' AND a.biz_id = t.task_id) > 0) AS handled_cnt
                FROM rdm_project_task t
                WHERE t.project_id IN (""" + in + """
                  ) AND t.plan_end < CURDATE() AND t.status NOT IN ('DONE', 'SUSPENDED')
                """, TASK_RED, TASK_ORANGE, TASK_RED, TASK_ORANGE);

        List<Map<String, Object>> topTasks = jdbcTemplate.queryForList("""
                SELECT t.task_id, t.task_name, p.project_name, u.user_realname AS owner_name,
                       IFNULL(d.dept_name, '未分配') AS dept_name,
                       DATEDIFF(CURDATE(), t.plan_end) AS overdue_days
                FROM rdm_project_task t
                JOIN rdm_project p ON p.project_id = t.project_id
                LEFT JOIN aoa_user u ON u.user_id = t.owner_id
                LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id
                WHERE t.project_id IN (""" + in + """
                  ) AND t.plan_end < CURDATE() AND t.status NOT IN ('DONE', 'SUSPENDED')
                ORDER BY overdue_days DESC LIMIT 5
                """);
        for (Map<String, Object> r : topTasks) {
            r.put("level", level(r.get("overdue_days"), TASK_ORANGE, TASK_RED));
        }

        /* 部门排行按加权天数：红档权重最高，避免一沓黄档盖过一条红档 */
        List<Map<String, Object>> deptRank = jdbcTemplate.queryForList("""
                SELECT IFNULL(d.dept_name, '未分配') AS dept_name, COUNT(*) AS cnt,
                       SUM(DATEDIFF(CURDATE(), t.plan_end) *
                           (CASE WHEN DATEDIFF(CURDATE(), t.plan_end) > ? THEN 3
                                 WHEN DATEDIFF(CURDATE(), t.plan_end) > ? THEN 2
                                 ELSE 1 END)) AS weighted_days
                FROM rdm_project_task t
                LEFT JOIN aoa_user u ON u.user_id = t.owner_id
                LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id
                WHERE t.project_id IN (""" + in + """
                  ) AND t.plan_end < CURDATE() AND t.status NOT IN ('DONE', 'SUSPENDED')
                GROUP BY d.dept_id, d.dept_name
                ORDER BY weighted_days DESC
                """, TASK_RED, TASK_ORANGE);

        /* 近半年每月新增逾期：看的是方向 */
        List<Map<String, Object>> monthly = jdbcTemplate.queryForList("""
                WITH RECURSIVE seq AS (SELECT 5 AS i UNION ALL SELECT i - 1 FROM seq WHERE i > 0)
                SELECT DATE_FORMAT(DATE_SUB(CURDATE(), INTERVAL s.i MONTH), '%Y-%m') AS month,
                       (SELECT COUNT(*) FROM rdm_project_task t
                         WHERE t.project_id IN (""" + in + """
                           ) AND DATE_FORMAT(t.plan_end, '%Y-%m') =
                               DATE_FORMAT(DATE_SUB(CURDATE(), INTERVAL s.i MONTH), '%Y-%m')
                           AND t.status NOT IN ('DONE', 'SUSPENDED')) AS cnt
                FROM seq s ORDER BY month
                """);

        Integer projCnt = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM rdm_project p
                LEFT JOIN rdm_baseline b ON b.project_id = p.project_id AND b.status = 'ACTIVE'
                WHERE p.project_id IN (""" + in + """
                  ) AND COALESCE(b.plan_end_date, p.plan_end_date) < CURDATE()
                  AND p.status NOT IN ('DONE','CLOSED','ARCHIVED','SETTLING','LOST')
                """, Integer.class);

        int taskCnt = intOf(head, "task_cnt");
        int handled = intOf(head, "handled_cnt");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("taskCnt", taskCnt);
        out.put("projCnt", projCnt == null ? 0 : projCnt);
        out.put("redCnt", intOf(head, "red_cnt"));
        out.put("orangeCnt", intOf(head, "orange_cnt"));
        out.put("yellowCnt", intOf(head, "yellow_cnt"));
        out.put("handledCnt", handled);
        out.put("noActionCnt", taskCnt - handled);
        out.put("avgDays", dblOf(head, "avg_days"));
        out.put("maxDays", intOf(head, "max_days"));
        /* 处置覆盖率：逾期不可怕，没人处置才可怕 */
        out.put("actionRate", taskCnt == 0 ? 0 : Math.round(handled * 1000.0 / taskCnt) / 1000.0);
        out.put("overdueTrend", overdueTrend);
        out.put("rescheduleTrend", rescheduleTrend);
        out.put("actionTrend", actionTrend);
        out.put("topTasks", topTasks);
        out.put("deptRank", deptRank);
        out.put("monthly", monthly);
        return out;
    }

    private int intOf(Map<String, Object> row, String key) {
        Object v = row.get(key);
        return v == null ? 0 : ((Number) v).intValue();
    }

    private double dblOf(Map<String, Object> row, String key) {
        Object v = row.get(key);
        return v == null ? 0 : ((Number) v).doubleValue();
    }

    private String level(Object days, int orange, int red) {
        int d = days == null ? 0 : ((Number) days).intValue();
        if (d <= orange) return "黄";
        if (d <= red) return "橙";
        return "红";
    }

    private Map<String, Object> summary(List<Map<String, Object>> projects,
                                        List<Map<String, Object>> tasks) {
        return Map.of(
                "projectCount", projects.size(),
                "taskCount", tasks.size(),
                "taskRed", tasks.stream().filter(r -> "红".equals(r.get("level"))).count(),
                "taskOrange", tasks.stream().filter(r -> "橙".equals(r.get("level"))).count(),
                "taskYellow", tasks.stream().filter(r -> "黄".equals(r.get("level"))).count(),
                /* 改期 3 次以上单独拎出来：反复改期说明估时有问题，比逾期本身更值得复盘 */
                "rescheduledOver3", tasks.stream()
                        .filter(r -> r.get("reschedule_cnt") != null
                                && ((Number) r.get("reschedule_cnt")).intValue() >= 3).count(),
                /* 逾期却没有任何处置记录：这是管理者欠的动作，比逾期本身更该被看见 */
                "taskNoAction", tasks.stream()
                        .filter(r -> r.get("open_action_cnt") == null
                                || ((Number) r.get("open_action_cnt")).intValue() == 0).count(),
                "projectNoAction", projects.stream()
                        .filter(r -> r.get("open_action_cnt") == null
                                || ((Number) r.get("open_action_cnt")).intValue() == 0).count());
    }

    /* ==================== 任务改期 ==================== */

    /**
     * 任务改期：项目经理直接确认，不走审批（逐条审批会把人逼疯）。
     *
     * <p>但必须留痕并累计次数——改期次数才是考该看的东西：一次改期是调度，
     * 三次改期就是估时能力问题。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void reschedule(Long userId, Long taskId, String planEnd, String reason, String cause) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT task_id, project_id, task_name, status, plan_end FROM rdm_project_task WHERE task_id = ?", taskId);
        if (rows.isEmpty()) throw new BusinessException("任务不存在：" + taskId);
        Map<String, Object> t = rows.get(0);
        Long projectId = ((Number) t.get("project_id")).longValue();
        requireVisible(userId, projectId);

        if (planEnd == null || planEnd.isBlank()) throw new BusinessException("请填写新的计划完成日期");
        if (reason == null || reason.isBlank()) throw new BusinessException("请填写改期原因");
        if ("DONE".equals(String.valueOf(t.get("status")))) {
            throw new BusinessException("已完成的任务不能再改期");
        }

        String old = t.get("plan_end") == null ? "未设置" : String.valueOf(t.get("plan_end"));
        if (old.equals(planEnd)) throw new BusinessException("计划完成日期没有变化");

        jdbcTemplate.update("UPDATE rdm_project_task SET plan_end = ? WHERE task_id = ?", planEnd, taskId);
        /* 改期原因直接作为根因认定的初始依据：改期的当下原因说得最清楚，
           没必要让人事后在考核台账里凭记忆再填一遍。已有认定说明的不覆盖。 */
        if (cause != null && !cause.isBlank()) {
            if (!RdmPerfService.CAUSES.contains(cause)) {
                throw new BusinessException("根因取值不合法：" + cause);
            }
            jdbcTemplate.update("""
                    UPDATE rdm_project_task
                    SET root_cause = ?, root_cause_note = IFNULL(root_cause_note, ?),
                        root_cause_by = ?, root_cause_at = NOW()
                    WHERE task_id = ?
                    """, cause, reason, userId, taskId);
        }
        jdbcTemplate.update("""
                INSERT INTO rdm_biz_log (biz_type, biz_id, project_id, log_type, action, content, operator_id)
                VALUES ('TASK',?,?,'RESCHEDULE','RESCHEDULE',?,?)
                """, taskId, projectId,
                "计划完成日 " + old + " → " + planEnd + "：" + reason, userId);
    }

    /** 改期留痕：供前端展示"这个任务改过几次、每次什么原因" */
    public List<Map<String, Object>> rescheduleLog(Long userId, Long taskId) {
        return jdbcTemplate.queryForList("""
                SELECT log_id, content, operator_id, u.user_realname AS operator_name, create_time
                FROM rdm_biz_log l
                LEFT JOIN aoa_user u ON u.user_id = l.operator_id
                WHERE l.biz_type = 'TASK' AND l.biz_id = ? AND l.log_type = 'RESCHEDULE'
                ORDER BY l.log_id DESC
                """, taskId);
    }

    /* ==================== 预警 ==================== */

    /**
     * 预警扫描：把当前逾期写进 rdm_alert。
     *
     * <p>同一对象只生成一条（alert_key 唯一），已存在且仍是 FIRING 的会刷新等级与描述——
     * 逾期天数每天都在变，预警里的数字不该停在第一次触发那天。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public int scan(Long userId) {
        Set<Long> ids = scope.visibleProjectIds(userId);
        if (ids.isEmpty()) return 0;
        return doScan(ids.stream().map(String::valueOf).collect(Collectors.joining(",")));
    }

    /**
     * 全量扫描：给定时任务用，不看用户可见范围。
     *
     * <p>预警是系统行为，不能因为没人登录就不生成——否则周一早上打开系统，
     * 看到的还是上周五下班时的状态，周末两天的逾期全漏了。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public int scanAll() {
        return doScan("SELECT project_id FROM rdm_project"
                + " WHERE status NOT IN ('DONE','CLOSED','ARCHIVED','SETTLING','LOST')");
    }

    /**
     * 每天自动扫一次：新增逾期、刷新等级、关闭已恢复的。
     *
     * <p>定时任务抛异常没人看得见，所以这里吃掉只记录——下一次扫描会自己补上，
     * 不会漏数据。cron 默认每天 8:15，比上班时间早一点，打开系统就能看到。</p>
     */
    @Scheduled(cron = "${rdm.overdue.scan-cron:0 15 8 * * *}")
    public void scanDaily() {
        try {
            log.info("[rdm] 逾期预警自动扫描完成，受影响 {} 条", scanAll());
        } catch (Exception e) {
            log.error("[rdm] 逾期预警自动扫描失败，下次扫描会自动补上", e);
        }
    }

    private int doScan(String in) {
        int n = 0;
        n += jdbcTemplate.update("""
                INSERT IGNORE INTO rdm_alert
                       (project_id, alert_no, source, alert_key, level, title, content, status, fire_at)
                SELECT t.project_id, CONCAT('ALT-T-', t.task_id), 'OVERDUE',
                       CONCAT('TASK_OVERDUE-', t.task_id), 'MAJOR',
                       CONCAT('任务逾期：', t.task_name),
                       CONCAT('计划 ', t.plan_end, ' 完成，已逾期 ', DATEDIFF(CURDATE(), t.plan_end), ' 天'),
                       'FIRING', NOW()
                FROM rdm_project_task t
                WHERE t.project_id IN (""" + in + """
                  ) AND t.plan_end < CURDATE() AND t.status NOT IN ('DONE','SUSPENDED')
                """);
        /* 提前 7 天预警。没有这一步，「提前预警减免」就没有依据——
           系统只在逾期后响，等于逼所有人到期当天才说做不完。 */
        n += jdbcTemplate.update("""
                INSERT IGNORE INTO rdm_alert
                       (project_id, alert_no, source, alert_key, level, title, content, status, fire_at)
                SELECT t.project_id, CONCAT('ALT-R-', t.task_id), 'RISK',
                       CONCAT('TASK_RISK-', t.task_id), 'MINOR',
                       CONCAT('即将到期：', t.task_name),
                       CONCAT('计划 ', t.plan_end, ' 完成，还剩 ', DATEDIFF(t.plan_end, CURDATE()), ' 天'),
                       'FIRING', NOW()
                FROM rdm_project_task t
                WHERE t.project_id IN (""" + in + """
                  ) AND t.status NOT IN ('DONE','SUSPENDED')
                  AND t.plan_end >= CURDATE()
                  AND t.plan_end <= DATE_ADD(CURDATE(), INTERVAL 7 DAY)
                """);
        n += jdbcTemplate.update("""
                UPDATE rdm_alert a
                JOIN rdm_project_task t ON a.alert_key = CONCAT('TASK_OVERDUE-', t.task_id)
                SET a.level = CASE WHEN DATEDIFF(CURDATE(), t.plan_end) <= ? THEN 'MINOR'
                                   WHEN DATEDIFF(CURDATE(), t.plan_end) <= ? THEN 'MAJOR'
                                   ELSE 'CRITICAL' END,
                    a.content = CONCAT('计划 ', t.plan_end, ' 完成，已逾期 ', DATEDIFF(CURDATE(), t.plan_end), ' 天')
                WHERE a.status = 'FIRING' AND t.plan_end < CURDATE()
                  AND t.status NOT IN ('DONE','SUSPENDED')
                """, TASK_ORANGE, TASK_RED);

        n += jdbcTemplate.update("""
                INSERT IGNORE INTO rdm_alert
                       (project_id, alert_no, source, alert_key, level, title, content, status, fire_at)
                SELECT p.project_id, CONCAT('ALT-P-', p.project_id), 'OVERDUE',
                       CONCAT('PROJ_OVERDUE-', p.project_id), 'MAJOR',
                       CONCAT('项目逾期：', p.project_name),
                       CONCAT('基线承诺 ', COALESCE(b.plan_end_date, p.plan_end_date), '，已逾期 ',
                              DATEDIFF(CURDATE(), COALESCE(b.plan_end_date, p.plan_end_date)), ' 天'),
                       'FIRING', NOW()
                FROM rdm_project p
                LEFT JOIN rdm_baseline b ON b.project_id = p.project_id AND b.status = 'ACTIVE'
                WHERE p.project_id IN (""" + in + """
                  ) AND COALESCE(b.plan_end_date, p.plan_end_date) < CURDATE()
                  AND p.status NOT IN ('DONE','CLOSED','ARCHIVED','SETTLING','LOST')
                """);
        n += jdbcTemplate.update("""
                UPDATE rdm_alert a
                JOIN rdm_project p ON a.alert_key = CONCAT('PROJ_OVERDUE-', p.project_id)
                LEFT JOIN rdm_baseline b ON b.project_id = p.project_id AND b.status = 'ACTIVE'
                SET a.level = CASE WHEN DATEDIFF(CURDATE(), COALESCE(b.plan_end_date, p.plan_end_date)) <= ? THEN 'MINOR'
                                   WHEN DATEDIFF(CURDATE(), COALESCE(b.plan_end_date, p.plan_end_date)) <= ? THEN 'MAJOR'
                                   ELSE 'CRITICAL' END,
                    a.content = CONCAT('基线承诺 ', COALESCE(b.plan_end_date, p.plan_end_date), '，已逾期 ',
                                       DATEDIFF(CURDATE(), COALESCE(b.plan_end_date, p.plan_end_date)), ' 天')
                WHERE a.status = 'FIRING'
                  AND COALESCE(b.plan_end_date, p.plan_end_date) < CURDATE()
                  AND p.status NOT IN ('DONE','CLOSED','ARCHIVED','SETTLING','LOST')
                """, PROJ_ORANGE, PROJ_RED);

        /* 已经不逾期了就自动关闭：否则预警列表里会攒下一堆永远 FIRING 的僵尸条目，
           真出事的时候没人会再看它第二眼。任务删除/项目归档也算恢复。 */
        n += jdbcTemplate.update("""
                UPDATE rdm_alert a
                LEFT JOIN rdm_project_task t ON a.alert_key = CONCAT('TASK_OVERDUE-', t.task_id)
                SET a.status = 'RESOLVED', a.resolve_at = NOW()
                WHERE a.alert_key LIKE 'TASK_OVERDUE-%' AND a.status IN ('FIRING','ACK')
                  AND (t.task_id IS NULL OR t.status IN ('DONE','SUSPENDED') OR t.plan_end >= CURDATE())
                """);
        n += jdbcTemplate.update("""
                UPDATE rdm_alert a
                LEFT JOIN rdm_project p ON a.alert_key = CONCAT('PROJ_OVERDUE-', p.project_id)
                LEFT JOIN rdm_baseline b ON b.project_id = p.project_id AND b.status = 'ACTIVE'
                SET a.status = 'RESOLVED', a.resolve_at = NOW()
                WHERE a.alert_key LIKE 'PROJ_OVERDUE-%' AND a.status IN ('FIRING','ACK')
                  AND (p.project_id IS NULL
                       OR p.status IN ('DONE','CLOSED','ARCHIVED','SETTLING','LOST')
                       OR COALESCE(b.plan_end_date, p.plan_end_date) >= CURDATE())
                """);

        return n;
    }

    public List<Map<String, Object>> alerts(Long userId, String status) {
        Set<Long> ids = scope.visibleProjectIds(userId);
        if (ids.isEmpty()) return List.of();
        String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        StringBuilder sql = new StringBuilder("""
                SELECT a.alert_id, a.project_id, p.project_name, a.alert_key, a.level, a.title, a.content,
                       a.status, a.fire_at, a.ack_at, a.resolve_at,
                       u.user_realname AS ack_name
                FROM rdm_alert a
                LEFT JOIN rdm_project p ON p.project_id = a.project_id
                LEFT JOIN aoa_user u ON u.user_id = a.ack_by
                WHERE a.project_id IN (""" + in + ")");
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) {
            sql.append(" AND a.status = ?");
            args.add(status);
        }
        sql.append(" ORDER BY FIELD(a.level,'CRITICAL','MAJOR','MINOR'), a.fire_at DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    /** 认领预警：表示"我看到了，正在处理"，不等于消除 */
    @Transactional(rollbackFor = Exception.class)
    public void ackAlert(Long userId, Long alertId) {
        int n = jdbcTemplate.update(
                "UPDATE rdm_alert SET status = 'ACK', ack_at = NOW(), ack_by = ? WHERE alert_id = ? AND status = 'FIRING'",
                userId, alertId);
        if (n == 0) throw new BusinessException("预警不存在或已处理");
    }

    private void requireVisible(Long userId, Long projectId) {
        if (!scope.visibleProjectIds(userId).contains(projectId)) {
            throw new BusinessException("无权操作该项目：" + projectId);
        }
    }
}
