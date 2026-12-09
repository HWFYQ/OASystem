package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 需求基线。
 *
 * <p>基线是"某个时点我们答应做哪些需求"的冻结记录。没有它，迭代结束时
 * 说不清是"计划内完成"还是"临时塞进来"——验收与复盘只能凭印象吵。
 * 有它就能回答：这条需求是基线内的、还是中途插队的、计划完成时间被推了几天。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmRequirementBaselineService {

    /** 参与对比的字段：不比描述，描述天天改，比了全是噪音 */
    private static final Map<String, String> COMPARE_FIELDS = Map.ofEntries(
            Map.entry("title", "标题"),
            Map.entry("req_type", "类型"),
            Map.entry("priority", "优先级"),
            Map.entry("status", "状态"),
            Map.entry("plan_finish", "计划完成"),
            Map.entry("criteria", "验收标准"),
            Map.entry("owner_id", "负责人"));

    private final JdbcTemplate jdbcTemplate;
    private final RdmCode code;

    public List<Map<String, Object>> list(Long projectId) {
        StringBuilder sql = new StringBuilder("""
                SELECT b.*, u.user_realname AS create_name,
                       (SELECT COUNT(*) FROM rdm_requirement_baseline_item i WHERE i.baseline_id = b.baseline_id) AS item_count
                FROM rdm_requirement_baseline b
                LEFT JOIN aoa_user u ON u.user_id = b.create_by
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) { sql.append(" AND b.project_id = ?"); args.add(projectId); }
        sql.append(" ORDER BY b.baseline_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    /**
     * 冻结当前需求范围。必填项目；传了迭代就只冻这个迭代的。
     * 一条需求都没有时不建空基线——那玩意只会污染列表。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(Map<String, Object> p, Long userId) {
        Long projectId = lng(p.get("projectId"));
        if (projectId == null) throw new BusinessException("请选择项目");
        String name = p.get("name") == null ? null : String.valueOf(p.get("name")).trim();
        if (name == null || name.isBlank()) throw new BusinessException("请填写基线名称");
        Long iterationId = lng(p.get("iterationId"));

        List<Map<String, Object>> rows = scopeRows(projectId, iterationId);
        if (rows.isEmpty()) throw new BusinessException("当前范围下没有需求，无需建立基线");

        String baselineCode = code.next("rdm_requirement_baseline", "baseline_code", "BL", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_requirement_baseline (baseline_code, project_id, iteration_id, name, remark, req_count, create_by)
                VALUES (?,?,?,?,?,?,?)
                """, baselineCode, projectId, iterationId, name,
                p.get("remark") == null ? null : String.valueOf(p.get("remark")), rows.size(), userId);
        Long baselineId = jdbcTemplate.queryForObject(
                "SELECT baseline_id FROM rdm_requirement_baseline WHERE baseline_code = ?", Long.class, baselineCode);

        for (Map<String, Object> r : rows) {
            jdbcTemplate.update("""
                    INSERT INTO rdm_requirement_baseline_item (baseline_id, requirement_id, req_code, title, req_type,
                            priority, status, owner_id, plan_finish, criteria)
                    VALUES (?,?,?,?,?,?,?,?,?,?)
                    """,
                    baselineId, lng(r.get("requirement_id")), str(r.get("req_code")), str(r.get("title")),
                    str(r.get("req_type")), str(r.get("priority")), str(r.get("status")),
                    lng(r.get("owner_id")), r.get("plan_finish"), str(r.get("criteria")));
        }
        return Map.of("baselineId", baselineId, "baselineCode", baselineCode, "reqCount", rows.size());
    }

    public Map<String, Object> detail(Long baselineId) {
        Map<String, Object> res = new LinkedHashMap<>();
        List<Map<String, Object>> heads = jdbcTemplate.queryForList(
                "SELECT * FROM rdm_requirement_baseline WHERE baseline_id = ?", baselineId);
        if (heads.isEmpty()) throw new BusinessException("基线不存在");
        res.put("baseline", heads.get(0));
        res.put("items", jdbcTemplate.queryForList("""
                SELECT i.*, u.user_realname AS owner_name
                FROM rdm_requirement_baseline_item i
                LEFT JOIN aoa_user u ON u.user_id = i.owner_id
                WHERE i.baseline_id = ? ORDER BY i.item_id
                """, baselineId));
        return res;
    }

    /**
     * 基线 vs 当前。
     * 只列真的变了的东西：新增的（范围膨胀）、删掉的（不做/挪走了）、改过的（逐字段列出前后值）。
     */
    public Map<String, Object> compare(Long baselineId) {
        List<Map<String, Object>> heads = jdbcTemplate.queryForList(
                "SELECT * FROM rdm_requirement_baseline WHERE baseline_id = ?", baselineId);
        if (heads.isEmpty()) throw new BusinessException("基线不存在");
        Map<String, Object> head = heads.get(0);
        Long projectId = lng(head.get("project_id"));
        Long iterationId = lng(head.get("iteration_id"));

        List<Map<String, Object>> items = jdbcTemplate.queryForList(
                "SELECT * FROM rdm_requirement_baseline_item WHERE baseline_id = ?", baselineId);
        List<Map<String, Object>> currents = scopeRows(projectId, iterationId);
        Map<Long, Map<String, Object>> currentMap = new LinkedHashMap<>();
        for (Map<String, Object> c : currents) {
            currentMap.put(lng(c.get("requirement_id")), c);
        }

        List<Map<String, Object>> added = new ArrayList<>();
        List<Map<String, Object>> removed = new ArrayList<>();
        List<Map<String, Object>> modified = new ArrayList<>();
        int unchanged = 0;
        for (Map<String, Object> item : items) {
            Long requirementId = lng(item.get("requirement_id"));
            Map<String, Object> cur = currentMap.remove(requirementId);
            if (cur == null) {
                // 需求删了，或者移出了这个迭代——对基线来说都算"承诺消失"
                removed.add(item);
                continue;
            }
            List<Map<String, String>> diffs = new ArrayList<>();
            for (String field : COMPARE_FIELDS.keySet()) {
                String oldVal = text(item.get(field));
                String newVal = text(cur.get(field));
                if (!oldVal.equals(newVal)) {
                    diffs.add(Map.of("field", field, "label", COMPARE_FIELDS.get(field),
                            "oldValue", oldVal, "newValue", newVal));
                }
            }
            if (diffs.isEmpty()) {
                unchanged++;
            } else {
                Map<String, Object> row = new LinkedHashMap<>(item);
                row.put("diffs", diffs);
                modified.add(row);
            }
        }
        // 剩下的都是基线里没有的：中途加进来的需求
        for (Map<String, Object> c : currentMap.values()) added.add(c);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("baseline", head);
        res.put("added", added);
        res.put("removed", removed);
        res.put("modified", modified);
        res.put("unchanged", unchanged);
        res.put("summary", Map.of(
                "baselineCount", items.size(),
                "currentCount", currents.size(),
                "added", added.size(),
                "removed", removed.size(),
                "modified", modified.size(),
                "unchanged", unchanged));
        return res;
    }

    /** 基线覆盖的需求范围：不传迭代就是整个项目 */
    private List<Map<String, Object>> scopeRows(Long projectId, Long iterationId) {
        List<Object> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                SELECT requirement_id, req_code, title, req_type, priority, status, owner_id, plan_finish, criteria
                FROM rdm_requirement WHERE project_id = ?
                """);
        args.add(projectId);
        if (iterationId != null) { sql.append(" AND iteration_id = ?"); args.add(iterationId); }
        sql.append(" ORDER BY requirement_id");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    private String text(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private Long lng(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.longValue();
        try {
            return Long.valueOf(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
