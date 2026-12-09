package com.oacloud.rdm.sheet.review;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把计划体检 AI 给出的建议/风险，一键转成研发待办（aoa_task）。
 *
 * <p>三件事必须做对，否则这东西会变成"点一次多五条待办"的垃圾制造机：
 * <ol>
 *   <li><b>幂等</b>。唯一键 {@code (report_id, item_type, item_index)} 就是幂等键，
 *       先 {@code INSERT IGNORE} 占位、占到了才建待办。同一条建议点多少次都只生成一个待办，
 *       重复的点会原样返回已有 task_id。</li>
 *   <li><b>只转 AI 报告</b>。规则版报告没有建议动作（那本来就是确定性问题清单，不是待办来源），
 *       强行转会得到空列表或莫名其妙的内容，所以直接拒绝并说明。</li>
 *   <li><b>可追溯</b>。待办描述里带项目、报告号、报告分数、优先级/严重度、建议时限，
 *       三个月后有人问"这条待办哪来的"，看描述就能答上来。</li>
 * </ol>
 *
 * <p>不自动指派给 AI 猜的人：AI 的 {@code target} 是自由文本（"需求分析阶段"、"张三"），
 * 无法可靠映射到 user_id。负责人由发起人显式指定，默认就是发起人自己。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewTodoService {

    private static final String TYPE_ACTION = "ACTION";
    private static final String TYPE_RISK = "RISK";
    private static final int DEFAULT_DUE_DAYS = 7;
    /** aoa_dict：task_type 305 = 临时任务（默认），task_status 30 = 未开始 */
    private static final String DEFAULT_TASK_TYPE = "305";
    private static final String TASK_STATUS_TODO = "30";

    private final JdbcTemplate jdbcTemplate;
    private final PlanReviewService reviewService;
    private final ReviewTodoRepository todoRepository;

    /**
     * @param items      指定要转的条目；为空表示"全部未转的"
     * @param assigneeId 负责人；为空取发起人
     * @param dueDate    到期日；为空取 +7 天
     * @param taskType   待办类型（aoa_dict task_type）；为空取 305 临时任务
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> convert(Long userId, Long reportId, List<Map<String, Object>> items,
                                       Long assigneeId, LocalDate dueDate, String taskType) {
        // report() 内部会按项目可见范围校验，越权报告在这里就被拦住
        Map<String, Object> report = reviewService.report(userId, reportId);
        JSONObject metrics = report.get("metrics") instanceof JSONObject m ? m : new JSONObject();
        JSONObject ai = metrics.getJSONObject("ai");
        if (ai == null) {
            throw new BusinessException("这份报告没有 AI 建议（规则版报告只产出问题清单，不产出可执行建议），"
                    + "请先用「AI 版」跑一次体检");
        }

        JSONArray actions = nullToEmpty(ai.getJSONArray("actions"));
        JSONArray risks = nullToEmpty(ai.getJSONArray("hiddenRisks"));
        if (actions.isEmpty() && risks.isEmpty()) {
            throw new BusinessException("这次 AI 没有给出建议动作或风险项，没有可转的内容");
        }

        List<Item> plan = plan(items, actions, risks);
        Long owner = assigneeId == null ? userId : assigneeId;
        ensureUser(owner);
        LocalDate due = dueDate == null ? LocalDate.now().plusDays(DEFAULT_DUE_DAYS) : dueDate;
        String typeKey = resolveTaskType(taskType);

        Long projectId = toLong(report.get("projectId"));
        String projectName = projectName(projectId);
        String summary = ai.getString("summary");

        List<Map<String, Object>> created = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();

        for (Item item : plan) {
            String title = titleOf(item);
            // 先占位：唯一键冲突说明这条已经转过了，直接跳过
            Long todoId = occupy(reportId, item, title, owner, due, userId);
            if (todoId == null) {
                Long existTask = existingTask(reportId, item.type(), item.index());
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("itemType", item.type());
                row.put("itemIndex", item.index());
                row.put("title", title);
                row.put("taskId", existTask);
                row.put("skipped", true);
                skipped.add(row);
                continue;
            }

            Long taskId = insertTask(title, describe(item, report, projectName, reportId, summary),
                    owner, due, typeKey);
            jdbcTemplate.update("UPDATE sheet_review_todo SET task_id = ? WHERE todo_id = ?", taskId, todoId);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("itemType", item.type());
            row.put("itemIndex", item.index());
            row.put("title", title);
            row.put("taskId", taskId);
            row.put("skipped", false);
            created.add(row);
        }

        // 回填真实状态：新建的是"未开始"，之前转过的可能已经完成或被取消
        Map<String, Map<String, Object>> states = new HashMap<>();
        for (Map<String, Object> row : todoRepository.list(reportId)) {
            states.put(row.get("itemType") + ":" + row.get("itemIndex"), row);
        }
        for (Map<String, Object> row : created) fillState(row, states);
        for (Map<String, Object> row : skipped) fillState(row, states);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reportId", reportId);
        out.put("created", created);
        out.put("skipped", skipped);
        out.put("createdCount", created.size());
        out.put("skippedCount", skipped.size());
        out.put("assigneeId", owner);
        out.put("dueDate", due.toString());
        out.put("taskType", typeKey);
        log.info("[sheet] 体检建议转待办 reportId={} 新建={} 已存在={} 负责人={}",
                reportId, created.size(), skipped.size(), owner);
        return out;
    }



    /**
     * 清理"待办已被物理删除"的失效映射（前端看到的 state=MISSING）。
     *
     * <p>不清理有两个后果：报告上永远挂着一个"待办已删"的标记；
     * 更麻烦的是这些失效映射**占着幂等键**，导致同一条建议再也没法重新转待办——
     * 用户会发现"点了没反应，说已转过，但待办列表里根本没有"。</p>
     *
     * @return 清理条数
     */
    @Transactional(rollbackFor = Exception.class)
    public int cleanupStale(Long userId, Long reportId) {
        // 借 report() 做项目可见性校验，越权报告在这里被拦住
        reviewService.report(userId, reportId);
        int removed = jdbcTemplate.update(
                "DELETE rt FROM sheet_review_todo rt LEFT JOIN aoa_task t ON t.task_id = rt.task_id " +
                        "WHERE rt.report_id = ? AND t.task_id IS NULL", reportId);
        if (removed > 0) log.info("[sheet] 清理失效待办映射 reportId={} 条数={}", reportId, removed);
        return removed;
    }

    /** 把状态字段补进转换结果（字段名与 ReviewTodoRepository.list 对齐） */
    private static void fillState(Map<String, Object> row, Map<String, Map<String, Object>> states) {
        Map<String, Object> hit = states.get(row.get("itemType") + ":" + row.get("itemIndex"));
        if (hit == null) return;
        row.put("state", hit.get("state"));
        row.put("statusLabel", hit.get("statusLabel"));
        row.put("taskTitle", hit.get("taskTitle"));
        row.put("assigneeName", hit.get("assigneeName"));
    }

    /* ==================== 待转清单 ==================== */

    private record Item(String type, int index, JSONObject data) {
    }

    private List<Item> plan(List<Map<String, Object>> items, JSONArray actions, JSONArray risks) {
        List<Item> plan = new ArrayList<>();
        if (items == null || items.isEmpty()) {
            for (int i = 0; i < actions.size(); i++) plan.add(new Item(TYPE_ACTION, i, actions.getJSONObject(i)));
            for (int i = 0; i < risks.size(); i++) plan.add(new Item(TYPE_RISK, i, risks.getJSONObject(i)));
            return plan;
        }
        for (Map<String, Object> raw : items) {
            String type = str(raw.get("itemType")).toUpperCase();
            int index = intOf(raw.get("itemIndex"), -1);
            JSONArray source;
            if (TYPE_ACTION.equals(type)) source = actions;
            else if (TYPE_RISK.equals(type)) source = risks;
            else throw new BusinessException("未知的建议类型：" + type + "（只能是 ACTION / RISK）");
            if (index < 0 || index >= source.size()) {
                throw new BusinessException("建议不存在：" + type + "#" + index);
            }
            plan.add(new Item(type, index, source.getJSONObject(index)));
        }
        return plan;
    }

    private String titleOf(Item item) {
        String title = TYPE_ACTION.equals(item.type())
                ? item.data().getString("action") : item.data().getString("title");
        return truncate(title, 255);
    }

    /* ==================== 落库 ==================== */

    /** 占位成功返回 todo_id，已转过返回 null */
    private Long occupy(Long reportId, Item item, String title, Long owner, LocalDate due, Long userId) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        int affected = jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT IGNORE INTO sheet_review_todo(report_id, item_type, item_index, task_id, title, " +
                            "assignee_id, due_date, create_by) VALUES(?,?,?,0,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, reportId);
            ps.setString(2, item.type());
            ps.setInt(3, item.index());
            ps.setString(4, title);
            ps.setLong(5, owner);
            ps.setObject(6, due);
            ps.setLong(7, userId);
            return ps;
        }, keyHolder);
        if (affected == 0 || keyHolder.getKey() == null) return null;
        return keyHolder.getKey().longValue();
    }

    private Long insertTask(String title, String describe, Long owner, LocalDate due, String typeKey) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO aoa_task(task_title, task_describe, task_user_id, type_key, status_key, " +
                            "task_publish_time, task_end_time, task_is_cancel, tick) " +
                            "VALUES(?,?,?,?,?,NOW(),?,0,0)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, title);
            ps.setString(2, describe);
            ps.setLong(3, owner);
            ps.setString(4, typeKey);
            ps.setString(5, TASK_STATUS_TODO);
            // 到期日只到"天"，落库取当天 23:59:59：
            // 否则存成 00:00:00，当天上午做完也会被"完成时间 <= 截止时间"判成逾期
            ps.setObject(6, due.atTime(23, 59, 59));
            return ps;
        }, keyHolder);
        if (keyHolder.getKey() == null) throw new BusinessException("待办创建失败");
        return keyHolder.getKey().longValue();
    }

    private Long existingTask(Long reportId, String type, int index) {
        List<Long> ids = jdbcTemplate.queryForList(
                "SELECT task_id FROM sheet_review_todo WHERE report_id = ? AND item_type = ? AND item_index = ?",
                Long.class, reportId, type, index);
        return ids.isEmpty() ? null : ids.get(0);
    }

    /** 待办类型必须是 aoa_dict 里真实存在的 task_type，不接受随便传个值 */
    private String resolveTaskType(String taskType) {
        if (taskType == null || taskType.isBlank()) return DEFAULT_TASK_TYPE;
        String key = taskType.trim();
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_dict WHERE dict_model = 'task_type' AND dict_key = ?",
                Integer.class, key);
        if (count == null || count == 0) throw new BusinessException("待办类型不存在：" + key);
        return key;
    }

    private void ensureUser(Long userId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_user WHERE user_id = ?", Integer.class, userId);
        if (count == null || count == 0) throw new BusinessException("负责人不存在：" + userId);
    }

    private String projectName(Long projectId) {
        if (projectId == null) return "未知项目";
        List<String> names = jdbcTemplate.queryForList(
                "SELECT project_name FROM rdm_project WHERE project_id = ?", String.class, projectId);
        return names.isEmpty() ? ("项目#" + projectId) : names.get(0);
    }

    /* ==================== 描述 ==================== */

    private String describe(Item item, Map<String, Object> report, String projectName,
                            Long reportId, String summary) {
        JSONObject d = item.data();
        StringBuilder sb = new StringBuilder();
        sb.append("【计划体检 · AI ").append(TYPE_ACTION.equals(item.type()) ? "建议动作" : "隐藏风险").append("】\n");
        sb.append("项目：").append(projectName).append('\n');
        sb.append("来源：体检 #").append(reportId)
                .append("（").append(str(report.get("createTime")))
                .append(" · ").append(str(report.get("score"))).append(" 分 ")
                .append(str(report.get("grade"))).append("）\n");
        if (TYPE_ACTION.equals(item.type())) {
            appendIf(sb, "优先级：", d.getString("priority"));
            appendIf(sb, "针对：", d.getString("target"));
            appendIf(sb, "建议时限：", d.getString("dueHint"));
            appendIf(sb, "动作：", d.getString("action"));
        } else {
            appendIf(sb, "严重度：", d.getString("severity"));
            appendIf(sb, "风险：", d.getString("detail"));
            appendIf(sb, "建议做法：", d.getString("suggestion"));
        }
        if (summary != null && !summary.isBlank()) sb.append("\nAI 总体判断：").append(summary).append('\n');
        sb.append("\n说明：本条由「智能表格 · 计划体检 AI 版」自动生成，"
                + "AI 判断仅供参考，执行前请人工确认；同一份报告的同一条建议不会重复生成待办。");
        return sb.toString();
    }

    private static void appendIf(StringBuilder sb, String label, String value) {
        if (value != null && !value.isBlank()) sb.append(label).append(value).append('\n');
    }

    /* ==================== 小工具 ==================== */

    private static JSONArray nullToEmpty(JSONArray array) {
        return array == null ? new JSONArray() : array;
    }

    private static String truncate(String text, int limit) {
        String s = text == null ? "" : text.trim();
        return s.length() > limit ? s.substring(0, limit) : s;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static int intOf(Object o, int fallback) {
        try {
            return o == null ? fallback : Integer.parseInt(String.valueOf(o));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static Long toLong(Object o) {
        return o == null ? null : Long.parseLong(String.valueOf(o));
    }
}
