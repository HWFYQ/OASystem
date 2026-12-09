package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmOverdueActionService;
import com.oacloud.rdm.service.RdmOverdueService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 逾期处置：台账、任务改期、预警。
 *
 * <p>台账是给人看的（谁逾期、逾期多久、改过几次期），预警是给流转用的
 * （写进 rdm_alert，可认领、可关闭）。两者口径一致，都排除挂起的任务。</p>
 */
@Tag(name = "研发-逾期处置")
@RestController
@RequestMapping("/api/rdm")
@RequiredArgsConstructor
public class RdmOverdueController {

    private final RdmOverdueService overdueService;
    private final RdmOverdueActionService actionService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "逾期台账：项目层按基线判、任务层按当前计划判")
    @GetMapping("/overdue/ledger")
    public R<Map<String, Object>> ledger(@RequestParam(required = false) Long projectId,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(overdueService.ledger(requesterId, projectId));
    }

    /* ==================== 台账洞察：给顶部那排卡片用 ==================== */

    @Operation(summary = "逾期洞察：趋势 / 档位分布 / 处置覆盖率 / 排行")
    @GetMapping("/overdue/insight")
    public R<Map<String, Object>> insight(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(overdueService.insight(requesterId));
    }

    /* ==================== 分级处置留痕 ==================== */

    /**
     * 登记处置：追赶 / 改期 / 砍范围 / 挂起 / 终止。
     *
     * <p>只催进度不是唯一出路，砍范围往往最划算——所以方案要能选，不能只留一个「已跟进」。</p>
     */
    @Operation(summary = "登记逾期处置方案")
    @PostMapping("/overdue/actions")
    public R<Long> addAction(@RequestBody(required = false) Map<String, Object> params,
                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        Map<String, Object> p = params == null ? Map.of() : params;
        return R.ok(actionService.add(requesterId,
                text(p.get("bizType")),
                p.get("bizId") == null ? null : Long.valueOf(String.valueOf(p.get("bizId"))),
                text(p.get("actionType")),
                text(p.get("plan")),
                text(p.get("expectDate")),
                p.get("ownerId") == null ? null : Long.valueOf(String.valueOf(p.get("ownerId")))));
    }

    @Operation(summary = "处置记录：谁在什么时候用什么方案处置的")
    @GetMapping("/overdue/actions")
    public R<List<Map<String, Object>>> actions(@RequestParam String bizType,
                                                @RequestParam Long bizId,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(actionService.list(requesterId, bizType, bizId));
    }

    @Operation(summary = "关闭处置：问题已解决，或措施无效需重新登记")
    @PostMapping("/overdue/actions/{id}/resolve")
    public R<Void> resolveAction(@PathVariable Long id,
                                 @RequestBody(required = false) Map<String, Object> params,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        Map<String, Object> p = params == null ? Map.of() : params;
        actionService.resolve(requesterId, id, text(p.get("note")));
        return R.ok();
    }

    /** 改期是项目经理的常规调度动作，不走审批，但必须留痕 */
    @Operation(summary = "任务改期：项目经理直接确认，留痕并累计改期次数")
    @PostMapping("/tasks/{id}/reschedule")
    public R<Void> reschedule(@PathVariable Long id,
                              @RequestBody(required = false) Map<String, Object> params,
                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        Map<String, Object> p = params == null ? Map.of() : params;
        overdueService.reschedule(requesterId, id, text(p.get("planEnd")), text(p.get("reason")), text(p.get("cause")));
        return R.ok();
    }

    @Operation(summary = "任务改期留痕：改过几次、每次什么原因")
    @GetMapping("/tasks/{id}/reschedule-log")
    public R<List<Map<String, Object>>> rescheduleLog(@PathVariable Long id,
                                                      @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(overdueService.rescheduleLog(requesterId, id));
    }

    @Operation(summary = "预警扫描：把当前逾期写入 rdm_alert（同一对象只生成一条）")
    @PostMapping("/overdue/scan")
    public R<Map<String, Object>> scan(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        return R.ok(Map.of("affected", overdueService.scan(requesterId)));
    }

    @Operation(summary = "预警列表（可按 status 过滤 FIRING/ACK/RESOLVED）")
    @GetMapping("/overdue/alerts")
    public R<List<Map<String, Object>>> alerts(@RequestParam(required = false) String status,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(overdueService.alerts(requesterId, status));
    }

    /** 认领只是"我看到了"，不等于消除——逾期还在，只是有人在处理 */
    @Operation(summary = "认领预警")
    @PostMapping("/overdue/alerts/{id}/ack")
    public R<Void> ack(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        overdueService.ackAlert(requesterId, id);
        return R.ok();
    }

    private static String text(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
