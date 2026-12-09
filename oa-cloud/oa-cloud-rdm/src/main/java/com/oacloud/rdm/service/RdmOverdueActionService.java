package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 逾期处置留痕。
 *
 * <p>分级（黄/橙/红）只是「该谁管」的约定，真正要留下来的是「谁在什么时候、
 * 用什么方案处置了」。没有这层记录，考核只看得到结果（逾期几天），
 * 看不到过程（有没有采取措施），评议时第一个问题就答不上来。</p>
 *
 * <p>五种处置方案对应真实选项：追赶、改期、砍范围、挂起、终止。
 * 只催进度不是唯一出路——砍范围往往是最划算的那一招，却最容易被忽略。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class RdmOverdueActionService {

    public static final Set<String> TYPES = Set.of("PROCESS", "WAIVE", "CUT_SCOPE", "SUSPEND", "TERMINATE");

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;

    /**
     * 登记处置：同时快照当时的档位和逾期天数。
     *
     * <p>快照很重要——三个月后回头看，只写「已处置」根本不知道当时严重到什么程度，
     * 也就无法判断措施与严重性是否匹配。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public Long add(Long userId, String bizType, Long bizId, String actionType,
                    String plan, String expectDate, Long ownerId) {
        if (!Set.of("TASK", "PROJECT").contains(bizType)) {
            throw new BusinessException("处置对象类型不合法：" + bizType);
        }
        if (!TYPES.contains(actionType)) {
            throw new BusinessException("处置方案不合法：" + actionType);
        }
        if (plan == null || plan.isBlank()) {
            throw new BusinessException("处置方案说明不能为空");
        }
        Map<String, Object> target = loadTarget(bizType, bizId);
        Long projectId = ((Number) target.get("project_id")).longValue();
        scope.requireProject(userId, projectId);

        int days = target.get("overdue_days") == null ? 0 : ((Number) target.get("overdue_days")).intValue();
        jdbcTemplate.update("""
                INSERT INTO rdm_overdue_action (biz_type, biz_id, project_id, level, overdue_days,
                                                action_type, plan, expect_date, owner_id, status, create_by)
                VALUES (?,?,?,?,?,?,?,?,?,'OPEN',?)
                """, bizType, bizId, projectId, level(bizType, days), days,
                actionType, plan, expectDate, ownerId == null ? userId : ownerId, userId);
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    /** 处置记录：谁在什么时候用什么方案处置的 */
    public List<Map<String, Object>> list(Long userId, String bizType, Long bizId) {
        Map<String, Object> target = loadTarget(bizType, bizId);
        scope.requireProject(userId, ((Number) target.get("project_id")).longValue());
        return jdbcTemplate.queryForList("""
                SELECT a.action_id, a.level, a.overdue_days, a.action_type, a.plan, a.expect_date,
                       a.status, a.resolve_note, a.resolve_at, a.create_time,
                       a.owner_id, u.user_realname AS owner_name,
                       a.create_by, c.user_realname AS create_by_name
                FROM rdm_overdue_action a
                LEFT JOIN aoa_user u ON u.user_id = a.owner_id
                LEFT JOIN aoa_user c ON c.user_id = a.create_by
                WHERE a.biz_type = ? AND a.biz_id = ?
                ORDER BY a.action_id DESC
                """, bizType, bizId);
    }

    /** 关闭处置：问题解决了，或者发现措施无效、需要重新登记一条 */
    @Transactional(rollbackFor = Exception.class)
    public void resolve(Long userId, Long actionId, String note) {
        Map<String, Object> act = jdbcTemplate.queryForMap(
                "SELECT biz_type, biz_id, status FROM rdm_overdue_action WHERE action_id = ?", actionId);
        if (!"OPEN".equals(String.valueOf(act.get("status")))) {
            throw new BusinessException("该处置记录已关闭");
        }
        String bizType = String.valueOf(act.get("biz_type"));
        Map<String, Object> target = loadTarget(bizType, ((Number) act.get("biz_id")).longValue());
        scope.requireProject(userId, ((Number) target.get("project_id")).longValue());
        jdbcTemplate.update("""
                UPDATE rdm_overdue_action SET status = 'DONE', resolve_note = ?, resolve_at = NOW()
                WHERE action_id = ?
                """, note, actionId);
    }

    /** 取处置对象，顺便算出逾期天数 */
    private Map<String, Object> loadTarget(String bizType, Long bizId) {
        if ("TASK".equals(bizType)) {
            return jdbcTemplate.queryForMap("""
                    SELECT t.project_id, t.plan_end, t.status,
                           DATEDIFF(CURDATE(), t.plan_end) AS overdue_days
                    FROM rdm_project_task t WHERE t.task_id = ?
                    """, bizId);
        }
        return jdbcTemplate.queryForMap("""
                SELECT p.project_id,
                       COALESCE(b.plan_end_date, p.plan_end_date) AS plan_end, p.status,
                       DATEDIFF(CURDATE(), COALESCE(b.plan_end_date, p.plan_end_date)) AS overdue_days
                FROM rdm_project p
                LEFT JOIN rdm_baseline b ON b.project_id = p.project_id AND b.status = 'ACTIVE'
                WHERE p.project_id = ?
                """, bizId);
    }

    /**
     * 档位口径与台账保持一致：任务 3/14 天，项目 7/30 天。
     * 两层容忍度不同——任务按月看太粗，项目按周看太细。
     */
    private String level(String bizType, int days) {
        int orange = "TASK".equals(bizType) ? 3 : 7;
        int red = "TASK".equals(bizType) ? 14 : 30;
        if (days <= orange) return "黄";
        if (days <= red) return "橙";
        return "红";
    }
}
