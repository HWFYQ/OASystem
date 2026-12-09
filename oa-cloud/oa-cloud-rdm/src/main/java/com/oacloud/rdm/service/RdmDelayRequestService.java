package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * 项目延期申请：改基线必须留审批痕迹。
 *
 * <p>逾期天数按基线算，堵住了「改一下计划就不逾期」的一半；但基线本身还能被直接改，
 * 那一半还是漏的。所以延期要走申请——申请本身不生效，审批通过才改计划并冻结新基线。</p>
 *
 * <p>任务层刻意不走这套：18 条任务逐条审批会把人逼疯，任务改期由项目经理直接确认并留痕即可。</p>
 */
@Service
@RequiredArgsConstructor
public class RdmDelayRequestService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final RdmBaselineService baseline;

    /** 提交延期申请：新日期必须晚于基线承诺，否则改计划就行，不用申请 */
    @Transactional(rollbackFor = Exception.class)
    public Long apply(Long userId, Long projectId, String newEnd, String reason, String impact) {
        // 改基线等同于改项目承诺，只能由项目负责人发起（研发部经理全量放行）
        scope.requireOperable(userId, projectId);
        if (newEnd == null || newEnd.isBlank()) throw new BusinessException("延期后的计划完成日期不能为空");
        if (reason == null || reason.isBlank()) throw new BusinessException("延期原因不能为空");

        Map<String, Object> p = jdbcTemplate.queryForMap("""
                SELECT p.status,
                       COALESCE((SELECT b.plan_end_date FROM rdm_baseline b
                                  WHERE b.project_id = p.project_id AND b.status = 'ACTIVE' LIMIT 1),
                                p.plan_end_date) AS baseline_end
                FROM rdm_project p WHERE p.project_id = ?
                """, projectId);
        if (!"ACTIVE".equals(String.valueOf(p.get("status")))) {
            throw new BusinessException("只有在建项目可以申请延期");
        }
        String oldEnd = String.valueOf(p.get("baseline_end"));
        if (newEnd.compareTo(oldEnd) <= 0) {
            throw new BusinessException("延期后的日期必须晚于基线承诺（" + oldEnd + "）；提前或不变直接改计划即可");
        }
        Integer pending = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_delay_request WHERE project_id = ? AND status = 'PENDING'",
                Integer.class, projectId);
        if (pending != null && pending > 0) {
            throw new BusinessException("该项目已有待审批的延期申请，请等待处理");
        }

        int days = (int) ChronoUnit.DAYS.between(LocalDate.parse(oldEnd), LocalDate.parse(newEnd));
        jdbcTemplate.update("""
                INSERT INTO rdm_delay_request (project_id, old_end, new_end, delay_days, reason, impact,
                                               status, apply_by, apply_at)
                VALUES (?,?,?,?,?,?,'PENDING',?,NOW())
                """, projectId, oldEnd, newEnd, days, reason, impact, userId);
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    /** 延期申请记录：改过几次、谁批的、批的什么意见 */
    public List<Map<String, Object>> list(Long userId, Long projectId) {
        scope.requireProject(userId, projectId);
        return jdbcTemplate.queryForList("""
                SELECT r.req_id, r.project_id, r.old_end, r.new_end, r.delay_days, r.reason, r.impact,
                       r.status, r.apply_at, r.approve_at, r.approve_note,
                       a.user_realname AS apply_name, ap.user_realname AS approve_name
                FROM rdm_delay_request r
                LEFT JOIN aoa_user a ON a.user_id = r.apply_by
                LEFT JOIN aoa_user ap ON ap.user_id = r.approve_by
                WHERE r.project_id = ?
                ORDER BY r.req_id DESC
                """, projectId);
    }

    /** 审批通过：改计划日期 + 冻结新基线，旧基线留档 */
    @Transactional(rollbackFor = Exception.class)
    public void approve(Long userId, Long reqId, String note) {
        Map<String, Object> r = requirePending(reqId);
        Long projectId = ((Number) r.get("project_id")).longValue();
        scope.requireProject(userId, projectId);
        /* 不能自己批自己：延期是向客户/管理层要的让步，总得有第二个人担这个决定 */
        if (r.get("apply_by") != null && ((Number) r.get("apply_by")).longValue() == userId.longValue()) {
            throw new BusinessException("不能审批自己提交的延期申请");
        }
        String newEnd = String.valueOf(r.get("new_end"));
        jdbcTemplate.update("UPDATE rdm_project SET plan_end_date = ? WHERE project_id = ?", newEnd, projectId);
        jdbcTemplate.update("""
                UPDATE rdm_delay_request SET status = 'APPROVED', approve_by = ?, approve_at = NOW(), approve_note = ?
                WHERE req_id = ?
                """, userId, note, reqId);
        baseline.freeze(projectId, userId, "CHANGE",
                "延期申请通过（#" + reqId + "）：" + r.get("old_end") + " → " + newEnd);
    }

    /** 驳回：计划不动，但驳回理由要留下 */
    @Transactional(rollbackFor = Exception.class)
    public void reject(Long userId, Long reqId, String note) {
        Map<String, Object> r = requirePending(reqId);
        scope.requireProject(userId, ((Number) r.get("project_id")).longValue());
        if (note == null || note.isBlank()) throw new BusinessException("驳回必须说明理由");
        jdbcTemplate.update("""
                UPDATE rdm_delay_request SET status = 'REJECTED', approve_by = ?, approve_at = NOW(), approve_note = ?
                WHERE req_id = ?
                """, userId, note, reqId);
    }

    private Map<String, Object> requirePending(Long reqId) {
        Map<String, Object> r = jdbcTemplate.queryForMap(
                "SELECT * FROM rdm_delay_request WHERE req_id = ?", reqId);
        if (!"PENDING".equals(String.valueOf(r.get("status")))) {
            throw new BusinessException("该申请已处理过");
        }
        return r;
    }
}
