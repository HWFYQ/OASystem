package com.oacloud.rdm.service;

import com.oacloud.rdm.support.RdmStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 研发待办中心：把 SDLC 里所有"等人动手"的事汇总到一处。
 *
 * <p>门禁只管卡，不管催。评审发起了没人看、故障登记了没人跟、告警响了没人认领，
 * 流程照样是死的。这里把散在各阶段的待办实时查出来——不落库，
 * 业务表的状态就是唯一事实，待办只是换个视角看它。</p>
 *
 * <p>每组给出的是能直接点进去处理的链接：待办的终点必须是"能动手"，
 * 而不是让人看完再自己去翻菜单。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmTodoService {

    private final JdbcTemplate jdbcTemplate;

    public Map<String, Object> myWork(Long userId) {
        List<Map<String, Object>> groups = new ArrayList<>();

        // 评审对象类型 → 详情页，评审本身没有独立页面，落到它审的那个东西上
        String targetLink = """
                CASE r.target_type
                  WHEN 'DESIGN' THEN CONCAT('/rdm/design-detail?id=', r.target_id)
                  WHEN 'MR' THEN CONCAT('/rdm/mr-detail?id=', r.target_id)
                  WHEN 'RELEASE' THEN CONCAT('/rdm/release-detail?id=', r.target_id)
                  WHEN 'CLOSURE' THEN CONCAT('/rdm/closure?projectId=', r.project_id)
                  ELSE CONCAT('/rdm/project-detail?id=', r.project_id) END
                """;

        groups.add(group("review", "待我评审", null, "没有等你评审的东西", """
                SELECT r.review_id AS id, r.title AS name, r.status, r.project_id,
                       CONCAT(IFNULL(p.project_name, '项目已删除'), ' · 第 ', r.round, ' 轮') AS meta,
                       %s AS link
                FROM rdm_review r LEFT JOIN rdm_project p ON p.project_id = r.project_id
                WHERE r.status = 'OPEN' AND FIND_IN_SET(?, IFNULL(r.reviewer_ids, ''))
                ORDER BY r.create_time DESC
                """.formatted(targetLink), userId));

        groups.add(group("issue", "待我处理的问题项", null, "评审问题项都已处理完", """
                SELECT i.item_id AS id, i.content AS name, i.status, r.project_id,
                       CONCAT(IFNULL(r.title, '评审'),
                              IF(i.due_date IS NULL, '',
                                 CONCAT(' · 限期 ', MONTH(i.due_date), ' 月 ', DAY(i.due_date), ' 日'))) AS meta,
                       %s AS link
                FROM rdm_review_item i JOIN rdm_review r ON r.review_id = i.review_id
                WHERE i.handler_id = ? AND i.status IN ('OPEN', 'RESOLVED')
                ORDER BY (i.due_date IS NULL), i.due_date, i.item_id DESC
                """.formatted(targetLink), userId));

        groups.add(group("deliverable", "我负责的产出物", "/rdm/project-detail?id={projectId}",
                "没有待你提交或催办审批的产出物", """
                SELECT d.deliverable_id AS id, d.name, d.status, d.project_id,
                       CONCAT(IFNULL(p.project_name, '项目已删除'), ' · ',
                              IFNULL(s.stage_name, '跨阶段')) AS meta
                FROM rdm_deliverable d LEFT JOIN rdm_project p ON p.project_id = d.project_id
                LEFT JOIN rdm_stage s ON s.stage_id = d.stage_id
                WHERE d.owner_id = ? AND d.status IN ('DRAFT', 'SUBMITTED')
                ORDER BY d.deliverable_id DESC
                """, userId));

        groups.add(group("incident", "我负责的故障", "/rdm/ops", "故障都已闭环", """
                SELECT i.incident_id AS id, i.title AS name, i.status, i.project_id,
                       CONCAT(IFNULL(p.project_name, '项目已删除'), ' · 等级 ', i.level) AS meta
                FROM rdm_incident i LEFT JOIN rdm_project p ON p.project_id = i.project_id
                WHERE i.owner_id = ? AND i.status <> 'CLOSED'
                ORDER BY i.level, i.incident_id DESC
                """, userId));

        groups.add(group("ticket", "我负责的工单", "/rdm/ops", "工单都已闭环", """
                SELECT t.ticket_id AS id, t.title AS name, t.status, t.project_id,
                       CONCAT(IFNULL(p.project_name, '项目已删除'), ' · 优先级 ', t.priority) AS meta
                FROM rdm_ops_ticket t LEFT JOIN rdm_project p ON p.project_id = t.project_id
                WHERE t.handler_id = ? AND t.status <> 'CLOSED'
                ORDER BY t.priority, t.ticket_id DESC
                """, userId));

        groups.add(group("alert", "没人认领的告警", "/rdm/ops", "没有挂着没人管的告警", """
                SELECT a.alert_id AS id, a.title AS name, a.status, a.project_id,
                       CONCAT(IFNULL(p.project_name, '项目已删除'), ' · 级别 ', a.level) AS meta
                FROM rdm_alert a LEFT JOIN rdm_project p ON p.project_id = a.project_id
                WHERE a.status = 'FIRING'
                ORDER BY a.level, a.alert_id DESC
                """));

        groups.add(group("deploy", "待回报的部署", "/rdm/deploy", "没有进行中未回报的部署", """
                SELECT d.deploy_id AS id, CONCAT(d.deploy_no, ' ', IFNULL(d.title, '')) AS name,
                       d.status, d.project_id,
                       CONCAT(IFNULL(p.project_name, '项目已删除'), ' · ',
                              IFNULL(e.env_name, '未指定环境')) AS meta
                FROM rdm_deploy d LEFT JOIN rdm_project p ON p.project_id = d.project_id
                LEFT JOIN rdm_env e ON e.env_id = d.env_id
                WHERE d.status = 'RUNNING'
                ORDER BY d.deploy_id DESC
                """));

        groups.add(group("mr", "我的合并请求", "/rdm/mr-detail?id={id}", "没有待处理的合并请求", """
                SELECT m.mr_id AS id, m.title AS name, m.status, m.project_id,
                       CONCAT(IFNULL(p.project_name, '项目已删除'), ' · ',
                              m.source_branch, ' → ', m.target_branch) AS meta
                FROM rdm_merge_request m LEFT JOIN rdm_project p ON p.project_id = m.project_id
                WHERE m.author_id = ? AND m.status = 'OPEN'
                ORDER BY m.mr_id DESC
                """, userId));

        int total = groups.stream().mapToInt(g -> (int) g.get("count")).sum();
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("total", total);
        view.put("groups", groups);
        return view;
    }

    private Map<String, Object> group(String key, String title, String link, String empty,
                                       String sql, Object... args) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, args);
        for (Map<String, Object> r : rows) {
            String s = str(r.get("status"));
            r.put("statusText", RdmStatus.text(s));
            r.put("statusKey", RdmStatus.key(s));
            if (link != null && !link.isBlank()) {
                r.put("link", link.replace("{id}", str(r.get("id")))
                        .replace("{projectId}", str(r.get("project_id"))));
            }
        }
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("key", key);
        g.put("title", title);
        g.put("link", link);
        g.put("empty", empty);
        g.put("count", rows.size());
        g.put("rows", rows);
        return g;
    }

    private String str(Object v) {
        return v == null ? "" : String.valueOf(v);
    }
}
