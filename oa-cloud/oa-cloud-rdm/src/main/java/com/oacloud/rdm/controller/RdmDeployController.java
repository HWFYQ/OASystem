package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmDeployService;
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

import java.util.List;
import java.util.Map;

/**
 * 部署运维：环境 + 部署记录 + 外部事件。
 *
 * <p>部署必须绑定环境，上线必须回报结果——不做"发完就不管"。</p>
 */
@Tag(name = "研发-部署运维")
@RestController
@RequestMapping("/api/rdm/deploy")
@RequiredArgsConstructor
public class RdmDeployController {

    private final RdmDeployService deployService;
    private final PermissionGuard permissionGuard;

    /* ==================== 环境 ==================== */

    @Operation(summary = "项目的环境清单")
    @GetMapping("/env")
    public R<List<Map<String, Object>>> envList(@RequestParam Long projectId,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deploy:read");
        return R.ok(deployService.envList(requesterId, projectId));
    }

    @Operation(summary = "登记环境")
    @PostMapping("/env")
    public R<Map<String, Object>> envCreate(@RequestBody Map<String, Object> params,
                                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deploy:write");
        return R.ok(Map.of("envId", deployService.envCreate(requesterId, params)));
    }

    @Operation(summary = "修改环境")
    @PutMapping("/env/{id}")
    public R<Void> envUpdate(@PathVariable Long id,
                             @RequestBody Map<String, Object> params,
                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deploy:write");
        deployService.envUpdate(requesterId, id, params);
        return R.ok();
    }

    @Operation(summary = "删除环境（有部署记录的不允许删）")
    @DeleteMapping("/env/{id}")
    public R<Void> envRemove(@PathVariable Long id,
                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deploy:write");
        deployService.envRemove(requesterId, id);
        return R.ok();
    }

    /* ==================== 部署记录 ==================== */

    @Operation(summary = "部署记录列表")
    @GetMapping
    public R<Map<String, Object>> list(@RequestParam Map<String, Object> params,
                                       @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deploy:read");
        return R.ok(deployService.deployPage(requesterId, params));
    }

    @Operation(summary = "登记一次上线（进入进行中）")
    @PostMapping
    public R<Map<String, Object>> create(@RequestBody Map<String, Object> params,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deploy:write");
        return R.ok(Map.of("deployId", deployService.deployCreate(requesterId, params)));
    }

    @Operation(summary = "回报部署结果（SUCCESS / FAILED）")
    @PostMapping("/{id}/finish")
    public R<Void> finish(@PathVariable Long id,
                          @RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deploy:write");
        deployService.deployFinish(requesterId, id,
                String.valueOf(params.get("result") == null ? "" : params.get("result")),
                params.get("logText") == null ? "" : String.valueOf(params.get("logText")));
        return R.ok();
    }

    @Operation(summary = "回滚一次上线")
    @PostMapping("/{id}/rollback")
    public R<Void> rollback(@PathVariable Long id,
                            @RequestBody(required = false) Map<String, Object> params,
                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deploy:write");
        Map<String, Object> p = params == null ? Map.of() : params;
        deployService.deployRollback(requesterId, id,
                p.get("reason") == null ? "" : String.valueOf(p.get("reason")));
        return R.ok();
    }

    @Operation(summary = "删除部署记录")
    @DeleteMapping("/{id}")
    public R<Void> remove(@PathVariable Long id,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deploy:write");
        deployService.deployRemove(requesterId, id);
        return R.ok();
    }

    /* ==================== 外部事件 ==================== */

    @Operation(summary = "外部事件留痕（Git 平台 / CI 推送）")
    @GetMapping("/events")
    public R<Map<String, Object>> events(@RequestParam Map<String, Object> params,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deploy:read");
        return R.ok(deployService.eventPage(requesterId, params));
    }
}
