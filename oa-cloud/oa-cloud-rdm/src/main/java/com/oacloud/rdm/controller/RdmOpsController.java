package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmOpsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 运维闭环：故障 / 工单 / 告警。
 *
 * <p>对外只下发算好的结论与可操作判定，前端不做业务判断。</p>
 */
@Tag(name = "研发-运维闭环")
@RestController
@RequestMapping("/api/rdm/ops")
@RequiredArgsConstructor
public class RdmOpsController {

    private final RdmOpsService opsService;
    private final PermissionGuard permissionGuard;

    /* ==================== 故障 ==================== */

    @Operation(summary = "故障列表")
    @GetMapping("/incidents")
    public R<Map<String, Object>> incidents(@RequestParam Map<String, Object> params,
                                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:read");
        return R.ok(opsService.incidentPage(requesterId, params));
    }

    @Operation(summary = "故障详情")
    @GetMapping("/incidents/{id}")
    public R<Map<String, Object>> incidentDetail(@PathVariable Long id,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:read");
        return R.ok(opsService.incidentDetail(requesterId, id));
    }

    @Operation(summary = "登记故障")
    @PostMapping("/incidents")
    public R<Map<String, Object>> createIncident(@RequestBody Map<String, Object> params,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        return R.ok(Map.of("incidentId", opsService.incidentCreate(requesterId, params)));
    }

    @Operation(summary = "编辑故障")
    @PutMapping("/incidents/{id}")
    public R<Void> updateIncident(@PathVariable Long id,
                                  @RequestBody Map<String, Object> params,
                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        opsService.incidentUpdate(requesterId, id, params);
        return R.ok();
    }

    @Operation(summary = "标记故障已缓解")
    @PostMapping("/incidents/{id}/mitigate")
    public R<Void> mitigate(@PathVariable Long id,
                            @RequestBody(required = false) Map<String, Object> params,
                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        opsService.incidentMitigate(requesterId, id, noteOf(params));
        return R.ok();
    }

    @Operation(summary = "标记故障已恢复")
    @PostMapping("/incidents/{id}/recover")
    public R<Void> recover(@PathVariable Long id,
                           @RequestBody(required = false) Map<String, Object> params,
                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        opsService.incidentRecover(requesterId, id, noteOf(params));
        return R.ok();
    }

    @Operation(summary = "故障闭环（必须填根因与解决方案）")
    @PostMapping("/incidents/{id}/close")
    public R<Void> closeIncident(@PathVariable Long id,
                                 @RequestBody Map<String, Object> params,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        opsService.incidentClose(requesterId, id, params);
        return R.ok();
    }

    @Operation(summary = "删除故障（已闭环的不允许删）")
    @DeleteMapping("/incidents/{id}")
    public R<Void> removeIncident(@PathVariable Long id,
                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        opsService.incidentRemove(requesterId, id);
        return R.ok();
    }

    /* ==================== 运维工单 ==================== */

    @Operation(summary = "工单列表")
    @GetMapping("/tickets")
    public R<Map<String, Object>> tickets(@RequestParam Map<String, Object> params,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:read");
        return R.ok(opsService.ticketPage(requesterId, params));
    }

    @Operation(summary = "工单详情")
    @GetMapping("/tickets/{id}")
    public R<Map<String, Object>> ticketDetail(@PathVariable Long id,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:read");
        return R.ok(opsService.ticketDetail(requesterId, id));
    }

    @Operation(summary = "新建工单")
    @PostMapping("/tickets")
    public R<Map<String, Object>> createTicket(@RequestBody Map<String, Object> params,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        return R.ok(Map.of("ticketId", opsService.ticketCreate(requesterId, params)));
    }

    @Operation(summary = "编辑工单")
    @PutMapping("/tickets/{id}")
    public R<Void> updateTicket(@PathVariable Long id,
                                @RequestBody Map<String, Object> params,
                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        opsService.ticketUpdate(requesterId, id, params);
        return R.ok();
    }

    @Operation(summary = "开始处理工单")
    @PostMapping("/tickets/{id}/start")
    public R<Void> startTicket(@PathVariable Long id,
                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        opsService.ticketStart(requesterId, id);
        return R.ok();
    }

    @Operation(summary = "标记工单已解决")
    @PostMapping("/tickets/{id}/resolve")
    public R<Void> resolveTicket(@PathVariable Long id,
                                 @RequestBody(required = false) Map<String, Object> params,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        opsService.ticketResolve(requesterId, id, noteOf(params));
        return R.ok();
    }

    @Operation(summary = "工单闭环")
    @PostMapping("/tickets/{id}/close")
    public R<Void> closeTicket(@PathVariable Long id,
                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        opsService.ticketClose(requesterId, id);
        return R.ok();
    }

    @Operation(summary = "删除工单（已闭环的不允许删）")
    @DeleteMapping("/tickets/{id}")
    public R<Void> removeTicket(@PathVariable Long id,
                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        opsService.ticketRemove(requesterId, id);
        return R.ok();
    }

    @Operation(summary = "告警转工单")
    @PostMapping("/tickets/from-alert/{alertId}")
    public R<Map<String, Object>> ticketFromAlert(@PathVariable Long alertId,
                                                  @RequestBody(required = false) Map<String, Object> params,
                                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        Map<String, Object> p = params == null ? Map.of() : params;
        return R.ok(Map.of("ticketId", opsService.ticketFromAlert(requesterId, alertId, p)));
    }

    /* ==================== 告警 ==================== */

    @Operation(summary = "告警列表")
    @GetMapping("/alerts")
    public R<Map<String, Object>> alerts(@RequestParam Map<String, Object> params,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:read");
        return R.ok(opsService.alertPage(requesterId, params));
    }

    @Operation(summary = "登记告警")
    @PostMapping("/alerts")
    public R<Map<String, Object>> createAlert(@RequestBody Map<String, Object> params,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        return R.ok(Map.of("alertId", opsService.alertCreate(requesterId, params)));
    }

    @Operation(summary = "认领告警")
    @PostMapping("/alerts/{id}/ack")
    public R<Void> ackAlert(@PathVariable Long id,
                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        opsService.alertAck(requesterId, id);
        return R.ok();
    }

    @Operation(summary = "标记告警已恢复")
    @PostMapping("/alerts/{id}/resolve")
    public R<Void> resolveAlert(@PathVariable Long id,
                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        opsService.alertResolve(requesterId, id);
        return R.ok();
    }

    @Operation(summary = "删除告警（还在响的不允许删）")
    @DeleteMapping("/alerts/{id}")
    public R<Void> removeAlert(@PathVariable Long id,
                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:ops:write");
        opsService.alertRemove(requesterId, id);
        return R.ok();
    }

    private String noteOf(Map<String, Object> params) {
        if (params == null) return "";
        Object v = params.get("note");
        return v == null ? "" : String.valueOf(v);
    }
}
