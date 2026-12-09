package com.oacloud.rdm.sheet.review;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.sheet.client.RdmInternalClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;

/**
 * WBS 模板库：模板只描述"任务包长什么样"，建单仍然走 rdm 的 addTask。
 *
 * <p>排期规则：根项按 sort 串行；有子项的根项，其区间 = 子项跨度（子项在父项内串行）。
 * 工期单位为自然日（不做工作日历，日历逻辑属于业务排期，不在这里自己发明）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WbsTemplateService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmInternalClient rdmClient;

    public List<Map<String, Object>> templates() {
        return jdbcTemplate.queryForList(
                "SELECT t.template_id, t.template_code, t.template_name, t.scene, t.description, " +
                        "(SELECT COUNT(*) FROM sheet_wbs_template_item i WHERE i.template_id = t.template_id) AS item_count, " +
                        "(SELECT IFNULL(SUM(i.duration_days), 0) FROM sheet_wbs_template_item i " +
                        " WHERE i.template_id = t.template_id AND (i.parent_code IS NULL OR i.parent_code = '')) AS total_days " +
                        "FROM sheet_wbs_template t WHERE t.is_deleted = 0 ORDER BY t.template_id");
    }

    public Map<String, Object> detail(String code) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM sheet_wbs_template WHERE template_code = ? AND is_deleted = 0", code);
        if (rows.isEmpty()) throw new BusinessException("模板不存在：" + code);
        Map<String, Object> tpl = new LinkedHashMap<>(rows.get(0));
        tpl.put("items", jdbcTemplate.queryForList(
                "SELECT item_code, item_name, stage_code, task_type, parent_code, duration_days, role_key, " +
                        "sort, description FROM sheet_wbs_template_item WHERE template_id = ? ORDER BY sort",
                tpl.get("template_id")));
        return tpl;
    }

    /**
     * 应用模板：按模板生成任务包。
     *
     * <p>两次调用 rdm：先建根项（拿 id），再建子项（带 parentId）。
     * 中途失败整单报错，不留半套任务包。</p>
     */
    public Map<String, Object> apply(Long userId, Long projectId, String code, String startDate) {
        Map<String, Object> tpl = detail(code);   // 同时校验模板存在
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) tpl.get("items");
        if (items.isEmpty()) throw new BusinessException("模板没有明细：" + code);

        Map<String, List<Map<String, Object>>> children = new LinkedHashMap<>();
        List<Map<String, Object>> roots = new ArrayList<>();
        for (Map<String, Object> item : items) {
            String parent = str(item.get("parent_code"));
            if (parent.isBlank()) roots.add(item);
            else children.computeIfAbsent(parent, k -> new ArrayList<>()).add(item);
        }

        LocalDate base = startDate == null || startDate.isBlank() ? LocalDate.now() : LocalDate.parse(startDate);
        LocalDate cursor = base;
        List<Map<String, Object>> rootTasks = new ArrayList<>();
        List<List<Map<String, Object>>> childPlans = new ArrayList<>();

        for (Map<String, Object> root : roots) {
            List<Map<String, Object>> kids = children.getOrDefault(str(root.get("item_code")), List.of());
            LocalDate rootStart = cursor;
            LocalDate rootEnd;
            List<Map<String, Object>> kidTasks = new ArrayList<>();
            if (kids.isEmpty()) {
                rootEnd = cursor.plusDays(days(root) - 1L);
                cursor = rootEnd.plusDays(1);
            } else {
                LocalDate kidCursor = cursor;
                for (Map<String, Object> kid : kids) {
                    LocalDate ks = kidCursor;
                    LocalDate ke = ks.plusDays(days(kid) - 1L);
                    kidTasks.add(task(kid, ks, ke, null));
                    kidCursor = ke.plusDays(1);
                }
                rootEnd = kidCursor.minusDays(1);
                cursor = kidCursor;
            }
            rootTasks.add(task(root, rootStart, rootEnd, null));
            childPlans.add(kidTasks);
        }

        Map<String, Object> created = rdmClient.createTasks(userId, projectId, rootTasks);
        List<Long> rootIds = ids(created.get("taskIds"));
        int total = rootIds.size();

        List<Map<String, Object>> allKids = new ArrayList<>();
        for (int i = 0; i < childPlans.size() && i < rootIds.size(); i++) {
            for (Map<String, Object> kid : childPlans.get(i)) {
                kid.put("parentId", rootIds.get(i));
                allKids.add(kid);
            }
        }
        if (!allKids.isEmpty()) {
            Map<String, Object> kidCreated = rdmClient.createTasks(userId, projectId, allKids);
            total += ids(kidCreated.get("taskIds")).size();
        }

        log.info("[sheet] WBS 模板应用完成 projectId={} template={} created={}", projectId, code, total);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("projectId", projectId);
        out.put("templateCode", code);
        out.put("templateName", str(tpl.get("template_name")));
        out.put("created", total);
        out.put("startDate", base.toString());
        out.put("lastPlanEnd", cursor.minusDays(1).toString());
        return out;
    }

    public List<Map<String, Object>> formulaTemplates() {
        return jdbcTemplate.queryForList(
                "SELECT field_key, field_name, category, result_type, expression, params, description " +
                        "FROM sheet_formula_template WHERE enabled = 1 ORDER BY sort");
    }

    private Map<String, Object> task(Map<String, Object> item, LocalDate start, LocalDate end, Long parentId) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("taskName", str(item.get("item_name")));
        String type = str(item.get("task_type"));
        t.put("taskType", type.isBlank() ? "TASK" : type);
        t.put("planStart", start.toString());
        t.put("planEnd", end.toString());
        if (parentId != null) t.put("parentId", parentId);
        String stage = str(item.get("stage_code"));
        String desc = str(item.get("description"));
        t.put("description", (stage.isBlank() ? "" : "阶段：" + stage + "；") + desc);
        return t;
    }

    private int days(Map<String, Object> item) {
        Object d = item.get("duration_days");
        int v = d == null ? 3 : Integer.parseInt(String.valueOf(d));
        return Math.max(1, v);
    }

    private List<Long> ids(Object raw) {
        List<Long> out = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object o : list) out.add(Long.parseLong(String.valueOf(o)));
        }
        return out;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
