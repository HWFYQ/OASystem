package com.oacloud.rdm.sheet.adapter;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.sheet.client.RdmInternalClient;
import com.oacloud.rdm.sheet.workflow.SheetFieldChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 项目任务（rdm_project_task）写入适配器。
 *
 * <p>只开放白名单字段；状态/进度变更后按既有口径重算父任务进度
 * （父进度 = 子任务平均，见 RdmTaskBoardService）。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RdmTaskAdapter implements SheetWriteAdapter {

    /** field_key -> 真实列名（只允许纯列名，禁止表达式，避免写入歧义） */
    private static final Map<String, String> WRITABLE = Map.of(
            "task_name", "task_name",
            "task_type", "task_type",
            "status", "status",
            "progress", "progress",
            "plan_start", "plan_start",
            "plan_end", "plan_end",
            "owner_id", "owner_id",
            "assigner_id", "assigner_id",
            "estimated_hours", "estimated_hours"
    );

    /** 历史数据里同时存在 IN_PROGRESS 与 DOING，写入时统一收敛成 IN_PROGRESS */
    private static final Set<String> STATUS = Set.of("NOT_STARTED", "IN_PROGRESS", "DOING", "SUSPENDED", "DONE");
    private static final Set<String> TASK_TYPE = Set.of("STAGE", "TASK", "MILESTONE");
    private static final BigDecimal FULL = BigDecimal.valueOf(100);

    private final JdbcTemplate jdbcTemplate;
    private final PermissionGuard permissionGuard;
    private final RdmInternalClient rdmClient;
    private final ApplicationEventPublisher publisher;

    @Override
    public String tableCode() {
        return "TASK";
    }

    @Override
    public Map<String, Object> update(Long userId, Long recordId, String fieldKey, Object value) {
        permissionGuard.require(userId, "sheet:record:write");
        String column = WRITABLE.get(fieldKey);
        if (column == null) throw new BusinessException("该字段不允许在表格中编辑：" + fieldKey);
        if (recordId == null) throw new BusinessException("记录ID不能为空");

        Map<String, Object> row = loadRow(recordId);
        List<Long> visible = rdmClient.visibleProjectIds(userId);
        Long projectId = row.get("project_id") == null ? null
                : Long.valueOf(String.valueOf(row.get("project_id")));
        if (projectId == null || !visible.contains(projectId)) {
            throw new BusinessException("无权修改该任务：" + recordId);
        }

        Object normalized = normalize(fieldKey, value);
        if ("status".equals(fieldKey) || "progress".equals(fieldKey)) {
            guardCompletion(fieldKey, normalized, recordId);
        }
        int updated = jdbcTemplate.update(
                "UPDATE rdm_project_task SET " + column + " = ? WHERE task_id = ?", normalized, recordId);
        if (updated == 0) throw new BusinessException("更新失败，记录不存在：" + recordId);

        if ("progress".equals(fieldKey) || "status".equals(fieldKey)) {
            rollupParent(recordId);
        }
        log.info("[sheet] 任务更新 userId={} taskId={} {} = {}", userId, recordId, column, normalized);
        // 触发 FIELD_CHANGE 自动化（引擎内部写操作不会再回调，避免递归点火）
        publisher.publishEvent(new SheetFieldChangedEvent(tableCode(), recordId, fieldKey, normalized));
        return Map.of("updated", updated, "taskId", recordId, "field", fieldKey, "value", normalized);
    }

    private Map<String, Object> loadRow(Long taskId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT task_id, project_id, parent_id FROM rdm_project_task WHERE task_id = ?", taskId);
        if (rows.isEmpty()) throw new BusinessException("任务不存在：" + taskId);
        return rows.get(0);
    }

    /** 值域校验：状态/类型白名单、进度 0-100、数值转 BigDecimal、空串转 null */
    private Object normalize(String fieldKey, Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            if ("progress".equals(fieldKey) || "estimated_hours".equals(fieldKey)) return null;
            return null;
        }
        String text = String.valueOf(value).trim();
        return switch (fieldKey) {
            case "status" -> {
                if (!STATUS.contains(text)) throw new BusinessException("非法的任务状态：" + text);
                yield "DOING".equals(text) ? "IN_PROGRESS" : text;
            }
            case "task_type" -> {
                if (!TASK_TYPE.contains(text)) throw new BusinessException("非法的任务类型：" + text);
                yield text;
            }
            case "progress" -> {
                double p = Double.parseDouble(text);
                if (p < 0 || p > 100) throw new BusinessException("进度必须在 0~100 之间");
                yield new BigDecimal(text);
            }
            case "estimated_hours" -> new BigDecimal(text);
            case "owner_id", "assigner_id" -> Long.valueOf(text);
            default -> text;
        };
    }

    /**
     * 完成一致性：表格里能单独改状态、也能单独改进度，两列互不相干就会造出
     * 「已完成但进度 0%」的假完成——它不算逾期，等于把逾期天数直接洗白。
     *
     * <p>与 RdmTaskBoardService 的口径保持一致：进度到 100 即视为完成，
     * 撤销完成则连完成时间一起清掉，否则逾期判定还会拿旧日期当"按期完成"。</p>
     */
    private void guardCompletion(String fieldKey, Object normalized, Long taskId) {
        Map<String, Object> cur = jdbcTemplate.queryForMap(
                "SELECT status, progress FROM rdm_project_task WHERE task_id = ?", taskId);
        String status = "status".equals(fieldKey) ? String.valueOf(normalized) : String.valueOf(cur.get("status"));
        BigDecimal progress = "progress".equals(fieldKey) && normalized != null
                ? new BigDecimal(String.valueOf(normalized))
                : (cur.get("progress") == null ? null : new BigDecimal(String.valueOf(cur.get("progress"))));

        boolean full = progress != null && progress.compareTo(FULL) >= 0;
        if ("DONE".equals(status) || ("progress".equals(fieldKey) && full)) {
            if (!full) {
                throw new BusinessException("进度未到 100% 不能标记为已完成（当前 "
                        + (progress == null ? 0 : progress) + "%）");
            }
            jdbcTemplate.update(
                    "UPDATE rdm_project_task SET status = 'DONE', actual_end = IFNULL(actual_end, CURDATE()) WHERE task_id = ?", taskId);
        } else if ("status".equals(fieldKey)) {
            jdbcTemplate.update("UPDATE rdm_project_task SET actual_end = NULL WHERE task_id = ?", taskId);
        }
    }

    /**
     * 父任务进度 = 子任务平均（沿用 RdmTaskBoardService 口径）。
     * 分两步执行：MySQL 不允许在同一条 UPDATE 里对目标表做子查询。
     */
    private void rollupParent(Long taskId) {
        Long parentId = jdbcTemplate.query(
                "SELECT parent_id FROM rdm_project_task WHERE task_id = ?",
                rs -> rs.next() ? rs.getObject(1, Long.class) : null, taskId);
        if (parentId == null) return;
        BigDecimal avg = jdbcTemplate.queryForObject(
                "SELECT IFNULL(AVG(progress), 0) FROM rdm_project_task WHERE parent_id = ?",
                BigDecimal.class, parentId);
        jdbcTemplate.update("UPDATE rdm_project_task SET progress = ? WHERE task_id = ?", avg, parentId);
    }
}
