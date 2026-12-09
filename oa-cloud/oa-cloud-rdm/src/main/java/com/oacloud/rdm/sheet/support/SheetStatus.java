package com.oacloud.rdm.sheet.support;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 表格状态语义映射（唯一来源）。
 *
 * <p>沿用既有判定：状态中文与语义色只在后端映射，前端直接渲染 colorToken，
 * 新增状态值只改这里，前端不动。colorToken 取值限定在
 * primary / success / warning / danger / info / default，前端映射成 CSS 变量。</p>
 */
public final class SheetStatus {

    private SheetStatus() {
    }

    private static final Map<String, String> LABEL = new LinkedHashMap<>();
    private static final Map<String, String> COLOR = new LinkedHashMap<>();

    static {
        // 任务状态（rdm_project_task.status）
        // 注意：库里同时存在 IN_PROGRESS 与 DOING 两种"进行中"取值（历史口径未统一），
        // 两个都收录，避免未配置的取值在界面上直接露出英文。
        put("NOT_STARTED", "未开始", "info");
        put("IN_PROGRESS", "进行中", "primary");
        put("DOING", "进行中", "primary");
        put("SUSPENDED", "已挂起", "warning");
        put("DONE", "已完成", "success");

        // 任务类型（rdm_project_task.task_type）
        put("STAGE", "阶段", "primary");
        put("TASK", "任务", "info");
        put("MILESTONE", "里程碑", "warning");

        // 逾期（表达式字段，值为 0/1）
        put("OVERDUE_0", "正常", "success");
        put("OVERDUE_1", "已逾期", "danger");
    }

    private static void put(String key, String label, String color) {
        LABEL.put(key, label);
        COLOR.put(key, color);
    }

    public static String label(String key) {
        return LABEL.getOrDefault(key, key);
    }

    public static String colorToken(String key) {
        return COLOR.getOrDefault(key, "default");
    }

    /** 表达式型布尔字段（逾期）的语义：值 + 前缀 → 展示结构 */
    public static Map<String, Object> booleanCell(String prefix, Object raw) {
        String v = raw == null ? "" : String.valueOf(raw);
        String key = prefix + "_" + v;
        Map<String, Object> cell = new LinkedHashMap<>();
        cell.put("value", v);
        cell.put("label", label(key));
        cell.put("colorToken", colorToken(key));
        return cell;
    }
}
