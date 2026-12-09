package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmCockpitService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 经营驾驶舱。
 *
 * <p>这里全部是只读聚合，不写数据。看板最怕的是"数字对不上"，
 * 所以每个指标都从明细重算，不做任何中间表的增量维护。</p>
 */
@Tag(name = "经营驾驶舱", description = "公司级收入、成本、回款、提成负债与项目健康度")
@RestController
@RequestMapping("/api/rdm/cockpit")
@RequiredArgsConstructor
public class RdmCockpitController {

    private final RdmCockpitService cockpitService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "经营总览")
    @GetMapping("/overview")
    public R<Map<String, Object>> overview(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cockpit:read");
        return R.ok(cockpitService.overview());
    }

    @Operation(summary = "项目健康度（按分数升序，最该管的在前）")
    @GetMapping("/projects")
    public R<List<Map<String, Object>>> projects(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cockpit:read");
        return R.ok(cockpitService.projects());
    }

    @Operation(summary = "近 N 月成本 / 回款 / 新增应收趋势")
    @GetMapping("/trend")
    public R<Map<String, Object>> trend(@RequestParam(defaultValue = "6") Integer months,
                                        @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cockpit:read");
        return R.ok(cockpitService.trend(months));
    }

    @Operation(summary = "质保金到期日历")
    @GetMapping("/retention-calendar")
    public R<Map<String, Object>> retentionCalendar(@RequestParam(defaultValue = "6") Integer months,
                                                    @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cockpit:read");
        return R.ok(cockpitService.retentionCalendar(months));
    }

    @Operation(summary = "人员毛利贡献（执行贡献 + 管理贡献）")
    @GetMapping("/people")
    public R<Map<String, Object>> people(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cockpit:read");
        return R.ok(cockpitService.people());
    }

    @Operation(summary = "今日提醒（最多 5 条）")
    @GetMapping("/alerts")
    public R<List<Map<String, Object>>> alerts(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cockpit:read");
        return R.ok(cockpitService.alerts());
    }
}
