package com.oacloud.rdm.sheet.controller;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.sheet.review.PlanAiReviewService;
import com.oacloud.rdm.sheet.review.PlanReviewExportService;
import com.oacloud.rdm.sheet.review.PlanReviewService;
import com.oacloud.rdm.sheet.review.ReviewTodoService;
import com.oacloud.rdm.sheet.review.WbsTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

/**
 * 计划体检（规则版）+ WBS 模板库 + 公式模板库 + 仪表盘。
 *
 * <p>{@code POST /api/sheet/ai/plan-review} 与 {@code /plan/review} 是同一个入口：
 * P3a 走规则版（mode=RULE），P3b 接大模型后由 mode 参数切换，接口不变。</p>
 */
@Tag(name = "智能表格计划体检", description = "规则体检 / WBS 模板 / 公式模板 / 仪表盘")
@RestController
@RequestMapping("/api/rdm/sheet")
@RequiredArgsConstructor
public class SheetPlanController {

    private final PlanReviewService reviewService;
    private final PlanAiReviewService planAiService;
    private final PlanReviewExportService exportService;
    private final ReviewTodoService todoService;
    private final WbsTemplateService wbsService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "计划体检（规则版，不消耗 AI 额度）")
    @PostMapping("/plan/review")
    public R<Map<String, Object>> review(@RequestBody(required = false) Map<String, Object> body,
                                         @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:view:read");
        Object pid = body == null ? null : body.get("projectId");
        return R.ok(reviewService.review(userId, pid == null ? null : Long.valueOf(String.valueOf(pid))));
    }

    @Operation(summary = "计划体检 AI 版（规则体检 + AI 诊断；AI 不可用时自动降级为规则版）")
    @PostMapping("/ai/plan-review")
    public R<Map<String, Object>> aiReview(@RequestBody(required = false) Map<String, Object> body,
                                           @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:view:read");
        Object pid = body == null ? null : body.get("projectId");
        // mode=RULE 可强制走规则版（同一个接口，方便前端保留一个按钮）
        boolean useAi = body == null || !"RULE".equalsIgnoreCase(String.valueOf(body.get("mode")));
        return R.ok(planAiService.review(userId,
                pid == null ? null : Long.valueOf(String.valueOf(pid)), useAi));
    }

    @Operation(summary = "可体检项目下拉")
    @GetMapping("/plan/projects")
    public R<List<Map<String, Object>>> projects(@RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:view:read");
        return R.ok(reviewService.projects(userId));
    }

    @Operation(summary = "体检历史")
    @GetMapping("/plan/review/history")
    public R<List<Map<String, Object>>> history(@RequestHeader("X-User-Id") Long userId,
                                                @RequestParam(required = false) Long projectId) {
        permissionGuard.require(userId, "sheet:view:read");
        return R.ok(reviewService.history(userId, projectId));
    }

    @Operation(summary = "体检报告明细")
    @GetMapping("/plan/review/reports/{reportId}")
    public R<Map<String, Object>> report(@PathVariable Long reportId,
                                         @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:view:read");
        return R.ok(reviewService.report(userId, reportId));
    }

    @Operation(summary = "体检分数趋势（按时间升序，供折线图直接使用）")
    @GetMapping("/plan/review/trend")
    public R<List<Map<String, Object>>> trend(@RequestHeader("X-User-Id") Long userId,
                                              @RequestParam(required = false) Long projectId,
                                              @RequestParam(required = false) Integer limit) {
        permissionGuard.require(userId, "sheet:view:read");
        return R.ok(reviewService.trend(userId, projectId, limit));
    }

    @Operation(summary = "导出体检报告（xlsx：体检概览 + 问题清单 + 整改待办）")
    @GetMapping("/plan/review/reports/{reportId}/export")
    public void export(@PathVariable Long reportId, @RequestHeader("X-User-Id") Long userId,
                       HttpServletResponse response) throws IOException {
        permissionGuard.require(userId, "sheet:view:read");
        writeExcel(response, "计划体检报告_#" + reportId + ".xlsx", exportService.export(userId, reportId));
    }

    @Operation(summary = "把报告里的 AI 建议/风险转成研发待办（幂等：同一条建议只生成一个待办）")
    @PostMapping("/ai/plan-review/todo")
    @SuppressWarnings("unchecked")
    public R<Map<String, Object>> toTodo(@RequestBody Map<String, Object> body,
                                         @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:review:todo");
        Object reportId = body.get("reportId");
        if (reportId == null) throw new BusinessException("请指定体检报告 reportId");

        Long assigneeId = body.get("assigneeId") == null ? null
                : Long.valueOf(String.valueOf(body.get("assigneeId")));
        LocalDate dueDate = null;
        Object due = body.get("dueDate");
        if (due != null && !String.valueOf(due).isBlank()) {
            try {
                dueDate = LocalDate.parse(String.valueOf(due));
            } catch (DateTimeParseException e) {
                throw new BusinessException("到期日格式应为 yyyy-MM-dd：" + due);
            }
        }
        List<Map<String, Object>> items = body.get("items") instanceof List<?> list
                ? (List<Map<String, Object>>) list : null;
        String taskType = body.get("taskType") == null ? null : String.valueOf(body.get("taskType"));
        return R.ok(todoService.convert(userId, Long.valueOf(String.valueOf(reportId)),
                items, assigneeId, dueDate, taskType));
    }

    @Operation(summary = "清理已失效的转待办映射（待办被删后，映射会占着幂等键导致无法重转）")
    @PostMapping("/ai/plan-review/todo/cleanup")
    public R<Map<String, Object>> cleanTodo(@RequestBody Map<String, Object> body,
                                            @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:review:todo");
        Object reportId = body.get("reportId");
        if (reportId == null) throw new BusinessException("请指定体检报告 reportId");
        int removed = todoService.cleanupStale(userId, Long.valueOf(String.valueOf(reportId)));
        return R.ok(Map.of("removed", removed));
    }

    @Operation(summary = "项目仪表盘（指标、状态分布、逾期 Top、阶段门禁、人员负载）")
    @GetMapping("/plan/dashboard")
    public R<Map<String, Object>> dashboard(@RequestHeader("X-User-Id") Long userId,
                                            @RequestParam(required = false) Long projectId) {
        permissionGuard.require(userId, "sheet:view:read");
        return R.ok(reviewService.dashboard(userId, projectId));
    }

    @Operation(summary = "WBS 模板列表")
    @GetMapping("/wbs/templates")
    public R<List<Map<String, Object>>> templates(@RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:view:read");
        return R.ok(wbsService.templates());
    }

    @Operation(summary = "WBS 模板明细")
    @GetMapping("/wbs/templates/{code}")
    public R<Map<String, Object>> template(@PathVariable String code,
                                           @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:view:read");
        return R.ok(wbsService.detail(code));
    }

    @Operation(summary = "应用 WBS 模板生成任务包")
    @PostMapping("/wbs/templates/{code}/apply")
    public R<Map<String, Object>> apply(@PathVariable String code,
                                        @RequestBody Map<String, Object> body,
                                        @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:record:write");
        Object pid = body.get("projectId");
        if (pid == null) return R.fail("请先选择项目");
        return R.ok(wbsService.apply(userId, Long.valueOf(String.valueOf(pid)), code,
                body.get("startDate") == null ? null : String.valueOf(body.get("startDate"))));
    }

    @Operation(summary = "公式模板库")
    @GetMapping("/formula-templates")
    public R<List<Map<String, Object>>> formulaTemplates(@RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:view:read");
        return R.ok(wbsService.formulaTemplates());
    }

    /** 文件名用 RFC 5987 编码，否则中文名在部分浏览器会变成乱码 */
    private void writeExcel(HttpServletResponse response, String fileName, byte[] data) throws IOException {
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename*=UTF-8''" + URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20"));
        response.setContentLength(data.length);
        response.getOutputStream().write(data);
        response.getOutputStream().flush();
    }
}
