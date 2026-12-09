package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmCodeMetricsService;
import com.oacloud.rdm.service.RdmMetricsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 迭代效能度量：燃尽图、迭代速率、每日快照
 */
@Tag(name = "效能度量", description = "迭代燃尽图、速率对比、快照补录")
@RestController
@RequiredArgsConstructor
public class RdmMetricsController {

    private final RdmMetricsService metricsService;
    private final RdmCodeMetricsService codeMetricsService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "迭代燃尽图（含理想线、燃尽速率、预测完成日）")
    @GetMapping("/api/rdm/metrics/burndown")
    public R<Map<String, Object>> burndown(@RequestParam Long iterationId,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:read");
        return R.ok(metricsService.burndown(iterationId));
    }

    @Operation(summary = "迭代速率（每个迭代交付条目数与周均速率）")
    @GetMapping("/api/rdm/metrics/velocity")
    public R<List<Map<String, Object>>> velocity(@RequestParam(required = false) Long projectId,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:read");
        return R.ok(metricsService.velocity(projectId));
    }

    @Operation(summary = "缺陷收敛曲线（累计新增/关闭、未关闭存量、预测收敛日）")
    @GetMapping("/api/rdm/metrics/convergence")
    public R<Map<String, Object>> convergence(@RequestParam(required = false) Long projectId,
                                              @RequestParam(defaultValue = "30") Integer days,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:read");
        return R.ok(metricsService.convergence(projectId, days == null ? 30 : days));
    }

    @Operation(summary = "需求交付周期：各阶段平均耗时与瓶颈环节")
    @GetMapping("/api/rdm/metrics/cycle")
    public R<Map<String, Object>> cycle(@RequestParam(required = false) Long projectId,
                                        @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:read");
        return R.ok(metricsService.cycle(projectId));
    }

    /* ==================== 代码度量 ==================== */

    @Operation(summary = "代码度量总览：提交数、作者数、增删行数、改动文件数")
    @GetMapping("/api/rdm/metrics/code/overview")
    public R<Map<String, Object>> codeOverview(@RequestParam(required = false) Long projectId,
                                               @RequestParam(defaultValue = "30") Integer days,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:read");
        return R.ok(codeMetricsService.overview(projectId, days == null ? 30 : days));
    }

    @Operation(summary = "作者贡献排行：提交数、增删行数")
    @GetMapping("/api/rdm/metrics/code/authors")
    public R<List<Map<String, Object>>> codeAuthors(@RequestParam(required = false) Long projectId,
                                                    @RequestParam(defaultValue = "30") Integer days,
                                                    @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:read");
        return R.ok(codeMetricsService.authorStats(projectId, days == null ? 30 : days));
    }

    @Operation(summary = "模块改动热点 TOP10")
    @GetMapping("/api/rdm/metrics/code/hotspot")
    public R<List<Map<String, Object>>> codeHotspot(@RequestParam(required = false) Long projectId,
                                                    @RequestParam(defaultValue = "30") Integer days,
                                                    @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:read");
        return R.ok(codeMetricsService.hotspot(projectId, days == null ? 30 : days));
    }

    @Operation(summary = "提交活跃度：每日提交数与改动量")
    @GetMapping("/api/rdm/metrics/code/activity")
    public R<List<Map<String, Object>>> codeActivity(@RequestParam(required = false) Long projectId,
                                                     @RequestParam(defaultValue = "30") Integer days,
                                                     @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:read");
        return R.ok(codeMetricsService.activity(projectId, days == null ? 30 : days));
    }

    @Operation(summary = "提交类型分布：按提交信息前缀归类（feat/fix/refactor...）")
    @GetMapping("/api/rdm/metrics/code/types")
    public R<List<Map<String, Object>>> codeTypes(@RequestParam(required = false) Long projectId,
                                                  @RequestParam(defaultValue = "30") Integer days,
                                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:read");
        return R.ok(codeMetricsService.typeStats(projectId, days == null ? 30 : days));
    }

    @Operation(summary = "补齐提交改动明细（调 Git 详情接口，定时任务每天凌晨执行，这里手动触发）")
    @PostMapping("/api/rdm/metrics/code/enrich")
    public R<Map<String, Object>> enrich(@RequestHeader("X-User-Id") Long requesterId) {
        // 只是补采数据，只读角色也能触发
        permissionGuard.require(requesterId, "rdm:iteration:read");
        return R.ok(Map.of("enriched", codeMetricsService.enrichCommitDetails()));
    }

    @Operation(summary = "补录当日快照（定时任务每天 00:10 自动执行，这里用于手动触发）")
    @PostMapping("/api/rdm/metrics/snapshot")
    public R<Map<String, Object>> snapshot(@RequestHeader("X-User-Id") Long requesterId) {
        // 重算当日快照，与定时任务等价，只读角色也能触发
        permissionGuard.require(requesterId, "rdm:iteration:read");
        int n = metricsService.snapshotAll(LocalDate.now());
        return R.ok(Map.of("iterations", n, "date", LocalDate.now().toString()));
    }
}
