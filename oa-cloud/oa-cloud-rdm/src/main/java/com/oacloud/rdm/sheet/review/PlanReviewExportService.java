package com.oacloud.rdm.sheet.review;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * 体检报告导出（xlsx）。
 *
 * <p>导出三张表，对应人拿到报告后真正会做的三件事：
 * <ol>
 *   <li><b>体检概览</b>：这份报告是什么时候、对哪个项目、什么结论——开会时贴在纪要里；</li>
 *   <li><b>问题清单</b>：规则查出来的确定性问题逐条列出，带严重度和建议——派活时照着念；</li>
 *   <li><b>整改待办</b>：已转的待办和它们的真实状态（含"完成时间未知"）——复盘时看落地情况。</li>
 * </ol>
 *
 * <p>口径与页面完全一致：直接复用 {@link PlanReviewService#report} 的返回，
 * 不另写一套查询。两处各查一次，早晚会出现"页面 72 分、导出 68 分"这种事。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PlanReviewExportService {

    private static final String[] ISSUE_HEAD = {"#", "严重度", "检查项", "对象类型", "对象名称", "问题描述", "建议"};
    private static final int[] ISSUE_WIDTH = {1600, 2400, 3600, 3200, 6400, 16000, 16000};
    private static final String[] TODO_HEAD =
            {"#", "来源", "建议/风险", "待办ID", "负责人的待办", "负责人", "截止日", "状态", "完成时间", "完成时效"};
    private static final int[] TODO_WIDTH = {1600, 2600, 12000, 2600, 12000, 3000, 3600, 3000, 5200, 3600};

    private final PlanReviewService reviewService;
    private final JdbcTemplate jdbcTemplate;

    public byte[] export(Long userId, Long reportId) {
        // report() 内部做项目可见性校验，越权报告在这里被拦住
        Map<String, Object> report = reviewService.report(userId, reportId);
        JSONObject metrics = report.get("metrics") instanceof JSONObject m ? m : new JSONObject();
        JSONObject ai = metrics.getJSONObject("ai");
        Long projectId = report.get("projectId") instanceof Number n ? n.longValue() : null;
        String projectName = projectName(projectId);

        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            overview(wb, report, projectName, metrics, ai);
            issues(wb, report);
            todos(wb, report);
            wb.write(out);
            log.info("[sheet] 导出体检报告 reportId={} 项目={}", reportId, projectName);
            return out.toByteArray();
        } catch (IOException e) {
            throw new BusinessException("体检报告导出失败：" + e.getMessage());
        }
    }

    /* ==================== 一、体检概览 ==================== */

    private void overview(Workbook wb, Map<String, Object> r, String projectName,
                          JSONObject m, JSONObject ai) {
        Sheet s = wb.createSheet("体检概览");
        s.setColumnWidth(0, 5200);
        s.setColumnWidth(1, 18000);
        CellStyle key = boldStyle(wb);
        CellStyle wrap = wrapStyle(wb);
        int row = 0;

        row = kv(s, row, key, wrap, "项目", projectName);
        row = kv(s, row, key, wrap, "报告编号", "#" + str(r.get("reportId")));
        row = kv(s, row, key, wrap, "体检时间", str(r.get("createTime")));
        row = kv(s, row, key, wrap, "版本", "AI".equals(str(r.get("mode"))) ? "AI 版（规则评分 + AI 诊断）" : "规则版");
        row = kv(s, row, key, wrap, "体检分数", str(r.get("score")) + " 分（" + str(r.get("grade")) + " 级）");
        row = kv(s, row, key, wrap, "问题统计", "共 " + str(r.get("issueCount")) + " 项：阻塞 "
                + str(r.get("blockerCount")) + " / 严重 " + str(r.get("majorCount"))
                + " / 提示 " + str(r.get("minorCount")));
        row = kv(s, row, key, wrap, "结论摘要", str(r.get("summary")));

        row = kv(s, row, key, wrap, "时间进度", pct(m.get("timeProgress")));
        row = kv(s, row, key, wrap, "完成进度", pct(m.get("doneProgress")));
        row = kv(s, row, key, wrap, "进度缺口", m.get("gap") == null ? "项目缺计划起止日，无法计算"
                : str(m.get("gap")) + " 个百分点");
        row = kv(s, row, key, wrap, "任务情况", "共 " + str(m.get("taskTotal")) + " 个，未完成 "
                + str(m.get("taskOpen")) + " 个，逾期 " + str(m.get("overdue")) + " 个");
        row = kv(s, row, key, wrap, "门禁未通过", str(m.get("gateBlocked")) + " 个阶段（共 "
                + str(m.get("stageTotal")) + " 个阶段）");
        row = kv(s, row, key, wrap, "资源冲突", str(m.get("conflictUsers")) + " 人");
        row = kv(s, row, key, wrap, "计划缺失", str(m.get("planMissing")) + " 项");

        Map<String, Object> p = r.get("todoProgress") instanceof Map<?, ?> pm
                ? (Map<String, Object>) pm : Map.of();
        row = kv(s, row, key, wrap, "整改完成率", rateLine(p));
        row = kv(s, row, key, wrap, "整改按期率", onTimeLine(p));

        if (ai != null) {
            row = kv(s, row, key, wrap, "AI 总体判断", str(ai.getString("summary")));
            row = kv(s, row, key, wrap, "AI 根因", listLine(ai.getJSONArray("rootCauses"), "title", "evidence", "severity"));
            row = kv(s, row, key, wrap, "AI 建议动作", listLine(ai.getJSONArray("actions"), "action", "target", "priority"));
            row = kv(s, row, key, wrap, "AI 隐藏风险", listLine(ai.getJSONArray("hiddenRisks"), "title", "detail", "severity"));
            if (Boolean.TRUE.equals(ai.getBoolean("taskTruncated"))) {
                row = kv(s, row, key, wrap, "注意",
                        "计划规模超出 AI 输入上限，模型只看到前 40 条未完成任务；未提及的部分不代表没问题");
            }
        } else {
            row = kv(s, row, key, wrap, "无 AI 结论的原因",
                    str(r.get("aiReason")).isBlank() ? "本次为规则版报告" : str(r.get("aiReason")));
        }

        row++;
        row = kv(s, row, key, wrap, "说明",
                "分数只由确定性规则计算（逾期、门禁、燃尽、资源、计划缺失），同一份计划任何时候体检结果相同；"
                        + "AI 只提供根因与建议，不参与评分。导出时间：" + java.time.LocalDateTime.now()
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
    }

    /* ==================== 二、问题清单 ==================== */

    private void issues(Workbook wb, Map<String, Object> r) {
        Sheet s = wb.createSheet("问题清单");
        header(s, wb, ISSUE_HEAD, ISSUE_WIDTH);
        CellStyle wrap = wrapStyle(wb);
        int row = 1;
        int seq = 0;
        Object checks = r.get("checks");
        if (checks instanceof List<?> groups) {
            for (Object g : groups) {
                if (!(g instanceof Map<?, ?> group)) continue;
                String label = str(group.get("label"));
                Object items = group.get("items");
                if (!(items instanceof List<?> list)) continue;
                for (Object it : list) {
                    if (!(it instanceof Map<?, ?> item)) continue;
                    Row xr = s.createRow(row++);
                    cell(xr, 0, String.valueOf(++seq));
                    cell(xr, 1, severityCn(str(item.get("severity"))));
                    cell(xr, 2, label);
                    cell(xr, 3, objectCn(str(item.get("objectType"))));
                    cell(xr, 4, str(item.get("objectName")), wrap);
                    cell(xr, 5, str(item.get("detail")), wrap);
                    cell(xr, 6, str(item.get("suggestion")), wrap);
                }
            }
        }
        if (row == 1) {
            Row xr = s.createRow(1);
            cell(xr, 0, "—");
            cell(xr, 1, "本次体检未发现问题");
        }
    }

    /* ==================== 三、整改待办 ==================== */

    private void todos(Workbook wb, Map<String, Object> r) {
        Sheet s = wb.createSheet("整改待办");
        header(s, wb, TODO_HEAD, TODO_WIDTH);
        CellStyle wrap = wrapStyle(wb);
        Object raw = r.get("todos");
        List<Map<String, Object>> rows = raw instanceof List<?> list
                ? (List<Map<String, Object>>) list : List.of();

        int row = 1;
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> t = rows.get(i);
            Row xr = s.createRow(row++);
            cell(xr, 0, String.valueOf(i + 1));
            cell(xr, 1, "ACTION".equals(str(t.get("itemType"))) ? "AI 建议动作" : "AI 隐藏风险");
            cell(xr, 2, str(t.get("suggestTitle")), wrap);
            cell(xr, 3, str(t.get("taskId")));
            cell(xr, 4, str(t.get("taskTitle")), wrap);
            cell(xr, 5, str(t.get("assigneeName")).isBlank() ? "未指派" : str(t.get("assigneeName")));
            cell(xr, 6, str(t.get("dueDate")));
            cell(xr, 7, stateCn(t));
            cell(xr, 8, str(t.get("taskFinishTime")).isBlank() ? "未知" : str(t.get("taskFinishTime")));
            cell(xr, 9, timingCn(str(t.get("finishTiming"))));
        }
        if (rows.isEmpty()) {
            Row xr = s.createRow(1);
            cell(xr, 0, "—");
            cell(xr, 1, "这份报告还没有转出待办");
        }

        // 汇总行：只写"能算的数"，算不了的说明为什么
        Map<String, Object> p = r.get("todoProgress") instanceof Map<?, ?> pm
                ? (Map<String, Object>) pm : Map.of();
        int sumRow = row + 1;
        Row xr = s.createRow(sumRow);
        cell(xr, 0, "合计");
        cell(xr, 2, rateLine(p) + "；" + onTimeLine(p), wrap);
    }

    /* ==================== 通用 ==================== */

    private int kv(Sheet s, int row, CellStyle keyStyle, CellStyle valueStyle, String k, String v) {
        Row r = s.createRow(row);
        Cell kc = r.createCell(0);
        kc.setCellValue(k);
        kc.setCellStyle(keyStyle);
        Cell vc = r.createCell(1);
        vc.setCellValue(v == null ? "" : v);
        vc.setCellStyle(valueStyle);
        return row + 1;
    }

    private void header(Sheet s, Workbook wb, String[] head, int[] widths) {
        CellStyle style = boldStyle(wb);
        Row row = s.createRow(0);
        for (int i = 0; i < head.length; i++) {
            Cell c = row.createCell(i);
            c.setCellValue(head[i]);
            c.setCellStyle(style);
            s.setColumnWidth(i, widths[i]);
        }
    }

    private void cell(Row row, int index, String value) {
        row.createCell(index).setCellValue(value == null ? "" : value);
    }

    private void cell(Row row, int index, String value, CellStyle style) {
        Cell c = row.createCell(index);
        c.setCellValue(value == null ? "" : value);
        c.setCellStyle(style);
    }

    private CellStyle boldStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        style.setFont(font);
        style.setWrapText(false);
        return style;
    }

    private CellStyle wrapStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        style.setWrapText(true);
        style.setVerticalAlignment(org.apache.poi.ss.usermodel.VerticalAlignment.TOP);
        return style;
    }

    /** 完成率：null 不是 0%——"还没开始落地"和"转了全没做"是两件事 */
    private String rateLine(Map<String, Object> p) {
        Object rate = p.get("rate");
        int turned = intOf(p.get("turned"));
        if (turned == 0) return "未转待办";
        String line = "已转 " + turned + " 条，完成 " + intOf(p.get("done")) + " 条，完成率 "
                + (rate == null ? "无法计算" : rate + "%");
        int cancelled = intOf(p.get("cancelled"));
        int missing = intOf(p.get("missing"));
        if (cancelled > 0 || missing > 0) {
            line += "（分母已剔除取消 " + cancelled + " 条、待办已删 " + missing + " 条）";
        }
        return line;
    }

    /** 按期率：分母只含有完成时间的已完成待办 */
    private String onTimeLine(Map<String, Object> p) {
        int onTime = intOf(p.get("onTime"));
        int late = intOf(p.get("late"));
        int unknown = intOf(p.get("unknownTime"));
        int noDue = intOf(p.get("noDue"));
        if (onTime + late + unknown + noDue == 0) return "暂无已完成待办";
        Object rate = p.get("onTimeRate");
        String line = "按期 " + onTime + " 条，逾期 " + late + " 条，按期率 "
                + (rate == null ? "无法计算" : rate + "%");
        if (unknown > 0) line += "；" + unknown + " 条完成时间未知（不计入）";
        if (noDue > 0) line += "；" + noDue + " 条无截止日（不计入）";
        return line;
    }

    private String listLine(JSONArray array, String titleKey, String detailKey, String tagKey) {
        if (array == null || array.isEmpty()) return "（无）";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < array.size(); i++) {
            JSONObject o = array.getJSONObject(i);
            if (o == null) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(i + 1).append(". ");
            String tag = str(o.getString(tagKey));
            if (!tag.isBlank()) sb.append('[').append(tag).append("] ");
            sb.append(str(o.getString(titleKey)));
            String detail = str(o.getString(detailKey));
            if (!detail.isBlank()) sb.append(" —— ").append(detail);
        }
        return sb.length() == 0 ? "（无）" : sb.toString();
    }

    private String projectName(Long projectId) {
        if (projectId == null) return "未知项目";
        List<String> names = jdbcTemplate.queryForList(
                "SELECT project_name FROM rdm_project WHERE project_id = ?", String.class, projectId);
        return names.isEmpty() ? ("项目#" + projectId) : names.get(0);
    }

    private static String pct(Object v) {
        return v == null ? "—" : v + "%";
    }

    private static String severityCn(String severity) {
        return switch (severity) {
            case "BLOCKER" -> "阻塞";
            case "MAJOR" -> "严重";
            default -> "提示";
        };
    }

    private static String objectCn(String type) {
        return switch (type) {
            case "TASK" -> "任务";
            case "STAGE" -> "阶段";
            case "PROJECT" -> "项目";
            default -> type;
        };
    }

    private static String timingCn(String timing) {
        return switch (timing) {
            case "ON_TIME" -> "按期完成";
            case "LATE" -> "逾期完成";
            case "NO_DUE" -> "无截止日";
            default -> "完成时间未知";
        };
    }

    /** 状态优先用字典中文；待办被删时字典查不到，单独说清楚 */
    private static String stateCn(Map<String, Object> todo) {
        if ("MISSING".equals(str(todo.get("state")))) return "待办已删除";
        String label = str(todo.get("statusLabel"));
        return label.isBlank() ? str(todo.get("state")) : label;
    }

    private static int intOf(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
