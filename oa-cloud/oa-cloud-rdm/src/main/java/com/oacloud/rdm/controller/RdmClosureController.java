package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmClosureService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 结项归档：结项报告 + 结项评审 + 产出物归档。
 *
 * <p>归档是受控动作：结项评审没过，接口这里直接挡回去。</p>
 */
@Tag(name = "研发-结项归档")
@RestController
@RequestMapping("/api/rdm/closure")
@RequiredArgsConstructor
public class RdmClosureController {

    private final RdmClosureService closureService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "项目结项视图（报告 + 评审 + 产出物归档情况）")
    @GetMapping
    public R<Map<String, Object>> detail(@RequestParam Long projectId,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:closure:read");
        return R.ok(closureService.detail(requesterId, projectId));
    }

    @Operation(summary = "保存结项报告")
    @PostMapping
    public R<Map<String, Object>> save(@RequestBody Map<String, Object> params,
                                       @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:closure:write");
        return R.ok(Map.of("closureId", closureService.save(requesterId, params)));
    }

    @Operation(summary = "发起结项评审（走统一评审引擎）")
    @PostMapping("/review")
    public R<Map<String, Object>> startReview(@RequestBody Map<String, Object> params,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:closure:write");
        Long projectId = Long.valueOf(String.valueOf(params.get("projectId")));
        return R.ok(Map.of("reviewId", closureService.startReview(requesterId, projectId, params)));
    }

    @Operation(summary = "结项归档（结项评审未通过会拒绝）")
    @PostMapping("/archive")
    public R<Void> archive(@RequestBody Map<String, Object> params,
                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:closure:write");
        closureService.archive(requesterId, Long.valueOf(String.valueOf(params.get("projectId"))));
        return R.ok();
    }
}
