package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmBusinessService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 经营开发：线索跟踪与投标管理（含保证金台账）
 */
@Tag(name = "经营开发", description = "线索跟踪、投标登记、保证金台账")
@RestController
@RequestMapping("/api/rdm/business")
@RequiredArgsConstructor
public class RdmBusinessController {

    private final RdmBusinessService businessService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "线索列表")
    @GetMapping("/leads")
    public R<List<Map<String, Object>>> leads(@RequestParam(required = false) String status,
                                              @RequestParam(required = false) String keyword,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:lead:read");
        return R.ok(businessService.leads(requesterId, status, keyword));
    }

    @Operation(summary = "线索漏斗统计")
    @GetMapping("/leads/stats")
    public R<Map<String, Object>> leadStats(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:lead:read");
        return R.ok(businessService.leadStats(requesterId));
    }

    @Operation(summary = "线索详情（含跟进时间线与关联投标）")
    @GetMapping("/leads/{leadId}")
    public R<Map<String, Object>> leadDetail(@PathVariable Long leadId,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:lead:read");
        return R.ok(businessService.leadDetail(requesterId, leadId));
    }

    @Operation(summary = "追加跟进记录")
    @PostMapping("/leads/{leadId}/follow")
    public R<Void> addFollow(@PathVariable Long leadId,
                             @RequestBody Map<String, Object> params,
                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:lead:write");
        businessService.addFollow(requesterId, leadId, params);
        return R.ok();
    }

    @Operation(summary = "登记线索")
    @PostMapping("/leads")
    public R<Map<String, Object>> createLead(@RequestBody Map<String, Object> params,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:lead:write");
        return R.ok(Map.of("leadId", businessService.createLead(requesterId, params)));
    }

    @Operation(summary = "更新线索（跟进/放弃）")
    @PutMapping("/leads")
    public R<Void> updateLead(@RequestBody Map<String, Object> params,
                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:lead:write");
        businessService.updateLead(params);
        return R.ok();
    }

    @Operation(summary = "线索转投标")
    @PostMapping("/leads/{leadId}/to-bid")
    public R<Map<String, Object>> convert(@PathVariable Long leadId,
                                          @RequestBody(required = false) Map<String, Object> params,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:bid:write");
        return R.ok(Map.of("bidId", businessService.convertToBid(leadId, params == null ? Map.of() : params)));
    }

    @Operation(summary = "投标台账")
    @GetMapping("/bids")
    public R<List<Map<String, Object>>> bids(@RequestParam(required = false) String result,
                                             @RequestParam(required = false) String keyword,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:bid:read");
        return R.ok(businessService.bids(requesterId, result, keyword));
    }

    @Operation(summary = "登记投标")
    @PostMapping("/bids")
    public R<Map<String, Object>> createBid(@RequestBody Map<String, Object> params,
                                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:bid:write");
        return R.ok(Map.of("bidId", businessService.createBid(requesterId, params)));
    }

    @Operation(summary = "更新投标（中标结果/保证金退回）")
    @PutMapping("/bids")
    public R<Void> updateBid(@RequestBody Map<String, Object> params,
                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:bid:write");
        businessService.updateBid(params);
        return R.ok();
    }

    @Operation(summary = "保证金汇总（已付/已退/临期）")
    @GetMapping("/bond-summary")
    public R<Map<String, Object>> bondSummary(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:bid:read");
        return R.ok(businessService.bondSummary(requesterId));
    }
}
