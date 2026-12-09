package com.oacloud.rdm.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 计划基线：冻结与版本管理。
 *
 * <p>单独成类的原因：项目计划变更（RdmProjectService）和阶段计划调整（RdmStageService）
 * 都要冻结新版本，放任何一个里都会让另一个反向依赖过去。</p>
 *
 * <p>基线存在的意义就一条——<b>逾期天数按基线算，不按当前计划算</b>。
 * 否则把计划日期往后一改，逾期就凭空消失了。</p>
 */
@Service
@RequiredArgsConstructor
public class RdmBaselineService {

    private final JdbcTemplate jdbcTemplate;

    /**
     * 冻结一版基线：旧版本置 VOID，新版本 ACTIVE。
     *
     * <p>阶段计划一起快照进 JSON，任何时候都能查到当初承诺的每一阶段是哪天。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void freeze(Long projectId, Long userId, String source, String reason) {
        Integer ver = jdbcTemplate.queryForObject(
                "SELECT IFNULL(MAX(version), 0) + 1 FROM rdm_baseline WHERE project_id = ?", Integer.class, projectId);
        if (ver == null) ver = 1;
        jdbcTemplate.update("UPDATE rdm_baseline SET status = 'VOID' WHERE project_id = ? AND status = 'ACTIVE'", projectId);
        jdbcTemplate.update("""
                INSERT INTO rdm_baseline (project_id, version, plan_start_date, plan_end_date, stages,
                                          source, reason, status, create_by)
                SELECT p.project_id, ?, p.plan_start_date, p.plan_end_date,
                       (SELECT JSON_ARRAYAGG(JSON_OBJECT('stage_id', s.stage_id, 'stage_name', s.stage_name,
                                'plan_start', DATE_FORMAT(s.plan_start, '%Y-%m-%d'),
                                'plan_end', DATE_FORMAT(s.plan_end, '%Y-%m-%d')))
                        FROM (SELECT stage_id, stage_name, plan_start, plan_end
                              FROM rdm_stage WHERE project_id = p.project_id ORDER BY seq) s),
                       ?, ?, 'ACTIVE', ?
                FROM rdm_project p WHERE p.project_id = ?
                """, ver, source, reason, userId, projectId);
        jdbcTemplate.update("""
                INSERT INTO rdm_biz_log (biz_type, biz_id, project_id, log_type, action, content, operator_id)
                VALUES ('PROJECT',?,?,'BASELINE','FREEZE',?,?)
                """, projectId, projectId, "冻结计划基线 V" + ver + "（" + reason + "）", userId);
    }

    /** 某个项目的基线版本列表，倒序 */
    public java.util.List<java.util.Map<String, Object>> versions(Long projectId) {
        return jdbcTemplate.queryForList("""
                SELECT baseline_id, version, plan_start_date, plan_end_date, source, reason, status,
                       create_by, u.user_realname AS create_name, create_time
                FROM rdm_baseline b
                LEFT JOIN aoa_user u ON u.user_id = b.create_by
                WHERE b.project_id = ? ORDER BY b.version DESC
                """, projectId);
    }
}
