package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 考核台账（三期）：把逾期数据按人、按部门聚合出来，供管理层人工评议。
 *
 * <p><b>这里不做自动评分。</b>系统没有考核模块，硬做一个"自动算分并挂钩薪酬"的功能，
 * 第一后果一定是大家一起改数据——0 期那批「DONE + 0%」已经证明数据有多容易失真。
 * 先让管理层拿台账人工评议，跑半年校准规则，再谈自动化。</p>
 *
 * <p>台账要解决的核心问题是"哪些逾期该算、哪些不该算"：</p>
 * <ul>
 *   <li><b>根因豁免</b>——需求变更、外部依赖、不可抗力、被抽调，不是执行人能控制的；</li>
 *   <li><b>月度黄档豁免</b>——每人每月前 {@value #MONTHLY_EXEMPT} 次黄档不进考核。
 *       任务粒度必须留噪声容忍，否则没人敢接有难度的活，或者人人给自己留 buffer。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class RdmPerfService {

    /** 每人每月的黄档豁免次数 */
    public static final int MONTHLY_EXEMPT = 3;

    /** 根因枚举：前两条是自己的问题，后四条是环境问题 */
    public static final Set<String> CAUSES = Set.of(
            "ESTIMATE", "PLAN", "RESOURCE", "REQUIREMENT", "DEPENDENCY", "FORCE_MAJEURE");

    /** 这些根因不是执行人能控制的，不计入考核 */
    private static final Set<String> EXEMPT_CAUSES = Set.of(
            "RESOURCE", "REQUIREMENT", "DEPENDENCY", "FORCE_MAJEURE");

    private static final String EXEMPT_SQL = String.join(",",
            EXEMPT_CAUSES.stream().map(c -> "'" + c + "'").collect(Collectors.toList()));

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;

    /* ==================== 台账 ==================== */

    /**
     * 考核洞察：顶部那排卡片要的趋势、比率、排行。
     *
     * <p>认定率、豁免率、提前预警率是<b>给管理层看的三个健康指标</b>，不是给人打分的依据：
     * 认定率低说明认定工作没做（责任在管理者），豁免率高说明环境问题（责任不在执行人）。
     * 三个比率都不指向执行人努不努力，这也是台账不自动算分的原因。</p>
     */
    public Map<String, Object> insight(Long userId) {
        Set<Long> ids = scope.visibleProjectIds(userId);
        if (ids.isEmpty()) return Map.of();
        String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));

        Map<String, Object> head = jdbcTemplate.queryForMap("""
                SELECT COUNT(DISTINCT owner_id) AS owner_cnt,
                       COUNT(DISTINCT dept_id) AS dept_cnt,
                       COUNT(*) AS overdue_cnt,
                       SUM(exempt) AS exempt_cnt,
                       COUNT(*) - SUM(exempt) AS counted_cnt,
                       SUM(CASE WHEN root_cause IS NULL THEN 0 ELSE 1 END) AS caused_cnt,
                       SUM(CASE WHEN disclosure = 'EARLY' THEN 1 ELSE 0 END) AS early_cnt,
                       SUM(CASE WHEN level = '红' THEN 1 ELSE 0 END) AS red_cnt,
                       ROUND(IFNULL(SUM(overdue_days * (CASE level WHEN '黄' THEN 1 WHEN '橙' THEN 2 ELSE 3 END)
                           * (CASE disclosure WHEN 'EARLY' THEN 0.5 WHEN 'LATE' THEN 1.5 ELSE 1 END)), 0), 1) AS weighted_total
                FROM (""" + baseQuery(in) + """
                     ) y
                """, MONTHLY_EXEMPT, MONTHLY_EXEMPT);

        /* 近半年每月新增逾期与加权天数：看得趋势方向，也用作校准规则的依据 */
        List<Map<String, Object>> monthly = jdbcTemplate.queryForList("""
                WITH RECURSIVE seq AS (SELECT 5 AS i UNION ALL SELECT i - 1 FROM seq WHERE i > 0)
                SELECT DATE_FORMAT(DATE_SUB(CURDATE(), INTERVAL s.i MONTH), '%Y-%m') AS month,
                       IFNULL((SELECT COUNT(*) FROM rdm_project_task t
                                WHERE t.project_id IN (""" + in + """
                                  ) AND DATE_FORMAT(t.plan_end, '%Y-%m') =
                                      DATE_FORMAT(DATE_SUB(CURDATE(), INTERVAL s.i MONTH), '%Y-%m')
                                    AND t.status NOT IN ('DONE', 'SUSPENDED')), 0) AS cnt,
                       IFNULL((SELECT ROUND(SUM(DATEDIFF(CURDATE(), t.plan_end) *
                                    (CASE WHEN DATEDIFF(CURDATE(), t.plan_end) > 14 THEN 3
                                          WHEN DATEDIFF(CURDATE(), t.plan_end) > 3 THEN 2 ELSE 1 END)), 1)
                                FROM rdm_project_task t
                                WHERE t.project_id IN (""" + in + """
                                  ) AND DATE_FORMAT(t.plan_end, '%Y-%m') =
                                      DATE_FORMAT(DATE_SUB(CURDATE(), INTERVAL s.i MONTH), '%Y-%m')
                                    AND t.status NOT IN ('DONE', 'SUSPENDED')), 0) AS weighted
                FROM seq s ORDER BY month
                """);

        int overdue = intOf(head, "overdue_cnt");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ownerCnt", intOf(head, "owner_cnt"));
        out.put("deptCnt", intOf(head, "dept_cnt"));
        out.put("overdueCnt", overdue);
        out.put("countedCnt", intOf(head, "counted_cnt"));
        out.put("exemptCnt", intOf(head, "exempt_cnt"));
        out.put("uncausedCnt", overdue - intOf(head, "caused_cnt"));
        out.put("redCnt", intOf(head, "red_cnt"));
        out.put("weightedTotal", dblOf(head, "weighted_total"));
        /* 认定率低 = 管理者欠的动作，与执行人无关 */
        out.put("causeRate", rate(head, "caused_cnt", overdue));
        out.put("exemptRate", rate(head, "exempt_cnt", overdue));
        out.put("earlyRate", rate(head, "early_cnt", overdue));
        out.put("monthly", monthly);
        out.put("deptRank", byDept(userId).stream().limit(5).collect(Collectors.toList()));
        out.put("ownerTop", byOwner(userId).stream().limit(5).collect(Collectors.toList()));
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

    /** 比率保留三位小数：够画图，也不会让人误以为这是精确评分 */
    private double rate(Map<String, Object> row, String key, int base) {
        return base == 0 ? 0 : Math.round(intOf(row, key) * 1000.0 / base) / 1000.0;
    }

    /** 个人台账：按执行人聚合，含豁免后的计入数 */
    public List<Map<String, Object>> byOwner(Long userId) {
        Set<Long> ids = scope.visibleProjectIds(userId);
        if (ids.isEmpty()) return List.of();
        String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        return jdbcTemplate.queryForList("""
                SELECT owner_id, owner_name, dept_name,
                       COUNT(*) AS overdue_cnt,
                       SUM(CASE WHEN level = '黄' THEN 1 ELSE 0 END) AS yellow_cnt,
                       SUM(CASE WHEN level = '橙' THEN 1 ELSE 0 END) AS orange_cnt,
                       SUM(CASE WHEN level = '红' THEN 1 ELSE 0 END) AS red_cnt,
                       SUM(overdue_days) AS total_days,
                       /* 提前预警减半、到期才说加重：隐瞒风险比能力不足更糟 */
                       SUM(overdue_days * (CASE level WHEN '黄' THEN 1 WHEN '橙' THEN 2 ELSE 3 END)
                           * (CASE disclosure WHEN 'EARLY' THEN 0.5 WHEN 'LATE' THEN 1.5 ELSE 1 END)) AS weighted_days,
                       SUM(reschedule_cnt) AS reschedule_cnt,
                       SUM(exempt) AS exempt_cnt,
                       COUNT(*) - SUM(exempt) AS counted_cnt,
                       /* 没填根因的一律计入，所以这个数要显眼：它意味着认定工作没做 */
                       SUM(CASE WHEN root_cause IS NULL THEN 1 ELSE 0 END) AS uncaused_cnt
                FROM (""" + baseQuery(in) + """
                     ) y
                GROUP BY owner_id, owner_name, dept_name
                ORDER BY counted_cnt DESC, weighted_days DESC
                """, MONTHLY_EXEMPT, MONTHLY_EXEMPT);
    }

    /** 部门台账：同一套口径按部门聚合 */
    public List<Map<String, Object>> byDept(Long userId) {
        Set<Long> ids = scope.visibleProjectIds(userId);
        if (ids.isEmpty()) return List.of();
        String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        return jdbcTemplate.queryForList("""
                SELECT dept_id, dept_name,
                       COUNT(DISTINCT owner_id) AS owner_cnt,
                       COUNT(*) AS overdue_cnt,
                       SUM(CASE WHEN level = '红' THEN 1 ELSE 0 END) AS red_cnt,
                       /* 提前预警减半、到期才说加重：隐瞒风险比能力不足更糟 */
                       SUM(overdue_days * (CASE level WHEN '黄' THEN 1 WHEN '橙' THEN 2 ELSE 3 END)
                           * (CASE disclosure WHEN 'EARLY' THEN 0.5 WHEN 'LATE' THEN 1.5 ELSE 1 END)) AS weighted_days,
                       SUM(reschedule_cnt) AS reschedule_cnt,
                       SUM(exempt) AS exempt_cnt,
                       COUNT(*) - SUM(exempt) AS counted_cnt
                FROM (""" + baseQuery(in) + """
                     ) y
                GROUP BY dept_id, dept_name
                ORDER BY counted_cnt DESC, weighted_days DESC
                """, MONTHLY_EXEMPT, MONTHLY_EXEMPT);
    }

    /** 某个人的逾期明细：逐条列出豁免与否、为什么豁免 */
    public List<Map<String, Object>> detail(Long userId, Long ownerId) {
        Set<Long> ids = scope.visibleProjectIds(userId);
        if (ids.isEmpty()) return List.of();
        String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        return jdbcTemplate.queryForList("""
                SELECT * FROM (""" + baseQuery(in) + """
                     ) y WHERE y.owner_id = ?
                ORDER BY y.overdue_days DESC
                """, MONTHLY_EXEMPT, MONTHLY_EXEMPT, ownerId);
    }

    /**
     * 逾期明细的基础查询：算出档位、改期次数、当月序号，以及是否豁免。
     *
     * <p>当月序号用窗口函数按人 + 计划月份分区，前 {@value #MONTHLY_EXEMPT} 条黄档豁免。
     * 按 plan_end 排序而不是逾期天数，是为了让"这个月最早该做的几件事"先占额度，
     * 避免月底扎堆的小任务把额度挤掉。</p>
     */
    private String baseQuery(String in) {
        return """
                SELECT x.task_id, x.project_id, x.project_name, x.task_name, x.owner_id, x.owner_name,
                       x.dept_id, x.dept_name, x.plan_end, x.overdue_days, x.level, x.root_cause,
                       x.reschedule_cnt, x.seq_in_month, x.disclosure,
                       CASE WHEN x.root_cause IN (""" + EXEMPT_SQL + """
                            ) THEN 1
                            WHEN x.level = '黄' AND x.seq_in_month <= ? THEN 1
                            ELSE 0 END AS exempt,
                       CASE WHEN x.root_cause IN (""" + EXEMPT_SQL + """
                            ) THEN '根因豁免'
                            WHEN x.level = '黄' AND x.seq_in_month <= ? THEN '月度黄档豁免'
                            ELSE '计入考核' END AS exempt_reason
                FROM (
                  SELECT t.task_id, t.project_id, p.project_name, t.task_name, t.owner_id,
                         u.user_realname AS owner_name, u.dept_id, d.dept_name,
                         t.plan_end, DATEDIFF(CURDATE(), t.plan_end) AS overdue_days,
                         CASE WHEN DATEDIFF(CURDATE(), t.plan_end) <= 3 THEN '黄'
                              WHEN DATEDIFF(CURDATE(), t.plan_end) <= 14 THEN '橙'
                              ELSE '红' END AS level,
                         t.root_cause,
                         (SELECT COUNT(*) FROM rdm_biz_log l
                           WHERE l.biz_type = 'TASK' AND l.biz_id = t.task_id
                             AND l.log_type = 'RESCHEDULE') AS reschedule_cnt,
                         /* 有没有提前预警：到期才说做不完，比做不完本身更值得记一笔 */
                         CASE WHEN EXISTS (SELECT 1 FROM rdm_alert ra
                                            WHERE ra.alert_key = CONCAT('TASK_RISK-', t.task_id))
                              THEN 'EARLY' ELSE 'LATE' END AS disclosure,
                         ROW_NUMBER() OVER (PARTITION BY t.owner_id, DATE_FORMAT(t.plan_end, '%Y-%m')
                                            ORDER BY t.plan_end, t.task_id) AS seq_in_month
                  FROM rdm_project_task t
                  JOIN rdm_project p ON p.project_id = t.project_id
                  LEFT JOIN aoa_user u ON u.user_id = t.owner_id
                  LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id
                  WHERE t.project_id IN (""" + in + """
                    ) AND t.plan_end < CURDATE()
                    AND t.status NOT IN ('DONE', 'SUSPENDED')
                ) x
                """;
    }

    /* ==================== 根因认定 ==================== */

    /**
     * 认定逾期根因：这是豁免的唯一依据，所以必须留认定人和时间。
     *
     * <p>不填根因就一律计入考核——认定是有成本的，但这个成本不该由被考核人承担，
     * 所以台账里会把"未认定"单独列出来，提醒管理者补。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void setRootCause(Long userId, Long taskId, String cause, String note) {
        if (cause == null || !CAUSES.contains(cause)) {
            throw new BusinessException("根因取值不合法：" + cause);
        }
        jdbcTemplate.update("""
                UPDATE rdm_project_task
                SET root_cause = ?, root_cause_note = ?, root_cause_by = ?, root_cause_at = NOW()
                WHERE task_id = ?
                """, cause, note, userId, taskId);
    }
}
